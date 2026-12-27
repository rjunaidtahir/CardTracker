package com.uaefinancial.tracker.data

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.uaefinancial.tracker.core.IngestOutcome
import com.uaefinancial.tracker.core.Spending
import com.uaefinancial.tracker.parser.SmsParser
import com.uaefinancial.tracker.parser.TxnType
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.time.LocalDateTime
import java.time.ZoneOffset

/**
 * 2.9.1 re-read guard on a real Room database (items 2, 3, 4, 6, 12): a re-read that only adds information is applied and
 * verified; a known card turning blank stays held; an unknown bank becoming known moves your card; two forms of one account
 * merge with an alias; a not-named Tabby key splits into the product key, and a split that would change totals without a
 * gate-passed rule is rolled back and held. Invented wordings and values only; the "new reading" is simulated by changing the
 * stored text (or sender), as in KeyChangeDbTest.
 */
@RunWith(AndroidJUnit4::class)
class KeyGuard291DbTest {
    private lateinit var db: AppDatabase
    private lateinit var repo: Repository
    private val reports = mutableListOf<Pair<String, Map<String, String?>>>()

    @Before fun setUp() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(ctx, AppDatabase::class.java).allowMainThreadQueries().build()
        repo = Repository(db)
        repo.onGuardReport = { _, _, _, kind, extra -> reports += kind to extra.toMap() }
        SmsParser.setHomeCurrency("AED")
        SmsParser.setMonthFirstDates(false)
    }

    @After fun tearDown() { Pack28.reset(); SmsParser.setCustomSenders(emptyMap()); db.close() }

    private fun at(d: Int, h: Int = 12): Long = LocalDateTime.of(2026, 11, d, h, 0).toInstant(ZoneOffset.UTC).toEpochMilli()
    private fun ingest(sender: String, body: String, t: Long) = runBlocking { repo.ingestSms(sender, body, t, t, "SMS") }
    private fun txns() = runBlocking { db.dao().txnsListBetween(0L, Long.MAX_VALUE) }.sortedBy { it.id }
    private fun cards() = runBlocking { db.dao().allCards() }
    private fun held() = runBlocking { db.dao().heldReadingsNow() }
    private fun sms() = runBlocking { db.dao().allSms() }.sortedBy { it.id }
    private fun setBody(id: Long, body: String) = db.openHelper.writableDatabase.execSQL("UPDATE sms SET body = ? WHERE id = ?", arrayOf(body, id))
    private fun setSender(id: Long, sender: String) = db.openHelper.writableDatabase.execSQL("UPDATE sms SET sender = ? WHERE id = ?", arrayOf(sender, id))
    private fun reread() = runBlocking { repo.reparseAll() }
    private fun money() = txns().map { listOf(it.amountMinor, it.currency, it.type, it.timestamp) }.sortedBy { it.toString() }
    /** The Home spending total, worked out exactly as the app does. */
    private fun homeTotal(): Long {
        val excluded = cards().filterNot { it.countInSpending }.map { it.cardKey }.toSet()
        return Spending.totalAedMinor(txns().map { Spending.Item(TxnType.valueOf(it.type), it.amountAedMinor, it.cardKey) }, excluded)
    }

    private val noCard = Pack28.rule("CBD", "g-nocard", """Card purchase of {CUR} {AMOUNT} at {MERCHANT}\. Thank you""", "PURCHASE", "CREDIT")
    private val withCard = Pack28.rule("CBD", "g-card", """Card {CARD} used for {CUR} {AMOUNT} at {MERCHANT}\.""", "PURCHASE", "CREDIT")
    private val noCardBody = "Card purchase of AED 250.00 at SOME SHOP. Thank you"
    private val withCardBody = "Card XXXX4321 used for AED 250.00 at SOME SHOP."

    @Test fun a_blank_card_becoming_a_card_is_applied_and_verified() {
        Pack28.apply(emptyList(), listOf(noCard, withCard))
        assertEquals(IngestOutcome.TRANSACTION, ingest("CBD", noCardBody, at(10)))
        assertNull(txns().single().cardKey)
        val before = money(); val home = homeTotal()
        setBody(sms().single().id, withCardBody)
        reread()
        assertTrue("nothing held", held().isEmpty())
        assertEquals("CBD ·4321", txns().single().cardKey)
        assertEquals("money and date unchanged", before, money())
        assertEquals("Home total unchanged", home, homeTotal())
        assertEquals("cleared:verified", reports.single().first)
        assertEquals("info-added", reports.single().second["by"])
    }

    @Test fun a_known_card_turning_blank_stays_held() {
        Pack28.apply(emptyList(), listOf(noCard, withCard))
        ingest("CBD", withCardBody, at(10))
        val before = txns().map { it.copy(id = 0) }
        setBody(sms().single().id, noCardBody)
        reread()
        assertEquals(before, txns().map { it.copy(id = 0) })
        assertEquals(1, held().size)
        assertEquals("held:key-removed", reports.single().first)
    }

    @Test fun an_unknown_bank_becoming_known_with_the_same_digits_moves_your_card() {
        Pack28.apply(emptyList(), listOf(noCard, withCard))
        runBlocking { repo.addSender("SHOPX", "My Card Co") }
        assertEquals(IngestOutcome.TRANSACTION, ingest("SHOPX", withCardBody, at(10)))
        assertEquals("My Card Co ·4321", txns().single().cardKey)
        runBlocking { db.dao().updateCardProfile("My Card Co ·4321", "Weekend card", 500_000L, 1, 20, true) }
        val before = money(); val home = homeTotal()
        setSender(sms().single().id, "CBD")   // the rules file now names the bank of this sender
        reread()
        assertTrue(held().isEmpty())
        assertEquals("CBD ·4321", txns().single().cardKey)
        assertEquals(before, money()); assertEquals(home, homeTotal())
        assertEquals("your name for the card moved", "Weekend card", cards().single { it.cardKey == "CBD ·4321" }.nickname)
        assertTrue("no orphan card", cards().none { it.cardKey == "My Card Co ·4321" })
        assertTrue("no alias: another unknown sender with these digits is never filed under this bank", runBlocking { db.dao().cardAliases() }.isEmpty())
    }

    private val acct = Pack28.rule("CBD", "g-acct", """{CUR} {AMOUNT} debited from A/c {ACCT} for {MERCHANT}\.""", "PURCHASE", "ACCOUNT")
    private fun acctBody(form: String, amount: String) = "AED $amount debited from A/c $form for RENT CO."

    @Test fun two_forms_of_one_account_are_merged_with_an_alias() {
        Pack28.apply(listOf("acctToken"), listOf(acct))
        ingest("CBD", acctBody("XXX789", "99.00"), at(10))
        ingest("CBD", acctBody("XXX789", "15.00"), at(11))
        assertEquals(setOf("CBD ·789"), txns().map { it.cardKey }.toSet())
        runBlocking { db.dao().updateCardProfile("CBD ·789", "Rent account", null, null, null, true) }
        val before = money(); val home = homeTotal()
        setBody(sms().first().id, acctBody("6XXX789", "99.00"))
        reread()
        assertTrue(held().isEmpty())
        assertEquals("both on the full form", setOf("CBD ·6XXX789"), txns().map { it.cardKey }.toSet())
        assertEquals(before, money()); assertEquals(home, homeTotal())
        assertEquals("Rent account", cards().single { it.cardKey == "CBD ·6XXX789" }.nickname)
        assertTrue(cards().none { it.cardKey == "CBD ·789" })
        // A later message in the short form lands on the same account.
        ingest("CBD", acctBody("XXX789", "1.00"), at(12))
        assertEquals(3, txns().count { it.cardKey == "CBD ·6XXX789" })
        assertTrue(reports.any { it.first == "cleared:verified" && it.second["mg"]?.startsWith("alias") == true })
    }

    @Test fun an_alias_with_two_candidate_accounts_is_held() {
        Pack28.apply(listOf("acctToken"), listOf(acct))
        // Two accounts of the same bank ending the same way, so (3.0) the short form cannot be placed on either as it arrives.
        ingest("CBD", acctBody("1XXX789", "15.00"), at(10))
        ingest("CBD", acctBody("5XXX789", "25.00"), at(11))
        ingest("CBD", acctBody("XXX789", "99.00"), at(12))
        setBody(sms().last().id, acctBody("6XXX789", "99.00"))
        reread()
        assertEquals(1, held().size)
        assertEquals(setOf("CBD ·789", "CBD ·1XXX789", "CBD ·5XXX789"), txns().map { it.cardKey }.toSet())
        assertTrue(reports.any { it.first == "held:alias-ambiguous" })
    }

    // ---- item 12: Tabby Card and Tabby Cash never share a key
    private val cash = Pack28.rule("Tabby", "g-tabby-cash", """Cash of {CUR} {AMOUNT} added to your Tabby Cash""", "TRANSFER_IN", "ACCOUNT",
        ",\"accountNotNamed\":true,\"fixedMerchant\":\"Tabby Cash top-up\"")
    private fun spend(extra: String) = Pack28.rule("Tabby", "g-tabby-spend", """You spent {CUR} {AMOUNT} at {MERCHANT}\. Your Tabby Card limit""", "PURCHASE", "CREDIT",
        ",\"accountNotNamed\":true$extra")
    private val cashBody = "Cash of AED 50.00 added to your Tabby Cash"
    private val spendBody = "You spent AED 30.00 at NOON. Your Tabby Card limit is now AED 970.00"

    private fun tabbyOnOneKey() {
        // These tests are about the re-read guard on rows already filed under the shared not-named key (the state before the
        // "Which account?" question existed), so the question is switched off while that state is built.
        repo.whichAccountPrompt = false
        Pack28.apply(emptyList(), listOf(cash, spend("")))
        ingest("Tabby", cashBody, at(10))
        ingest("Tabby", spendBody, at(11))
        assertEquals("2.9: both on the shared key", setOf("Tabby ·????"), txns().map { it.cardKey }.toSet())
    }

    @Test fun a_verified_product_rule_splits_the_shared_tabby_key() {
        tabbyOnOneKey()
        Pack28.apply(emptyList(), listOf(cash, spend(",\"productName\":\"Tabby Card\",\"verifiedCorrection\":true")))
        val before = money()
        reread()
        assertTrue(held().isEmpty())
        val t = txns()
        assertEquals("Tabby ·????", t.single { it.type == "TRANSFER_IN" }.cardKey)
        assertEquals("Tabby ·Tabby Card", t.single { it.type == "PURCHASE" }.cardKey)
        val card = cards().single { it.cardKey == "Tabby ·Tabby Card" }
        assertEquals(CardTypes.CREDIT, card.cardType); assertTrue(card.countInSpending); assertEquals("Tabby Card", card.nickname)
        assertEquals(before, money())
        assertEquals("card spend now counts", 3_000L, homeTotal())
        // A new spend goes straight to the product card; a new cash top-up stays on the wallet.
        ingest("Tabby", spendBody.replace("30.00", "12.00"), at(12))
        ingest("Tabby", cashBody.replace("50.00", "5.00"), at(13))
        assertEquals(2, txns().count { it.cardKey == "Tabby ·Tabby Card" }); assertEquals(2, txns().count { it.cardKey == "Tabby ·????" })
    }

    @Test fun a_split_that_would_change_totals_without_a_verified_rule_is_rolled_back_and_held() {
        tabbyOnOneKey()
        Pack28.apply(emptyList(), listOf(cash, spend(",\"productName\":\"Tabby Card\"")))
        val before = txns().map { it.copy(id = 0) }.sortedBy { it.smsId }; val home = homeTotal()
        reread()
        assertEquals(1, held().size)
        assertEquals(before, txns().map { it.copy(id = 0) }.sortedBy { it.smsId })
        assertEquals(home, homeTotal())
        assertFalse("no orphan product card left", cards().any { it.cardKey == "Tabby ·Tabby Card" })
        assertTrue(reports.any { it.first == "held:verify-totals" })
    }

    @Test fun reports_carry_no_digits_or_amounts() {
        Pack28.apply(listOf("acctToken"), listOf(acct))
        ingest("CBD", acctBody("XXX789", "99.00"), at(10))
        setBody(sms().single().id, acctBody("6XXX789", "99.00"))
        reread()
        assertFalse(reports.isEmpty())
        for ((_, extra) in reports) for ((k, v) in extra) if (k != "nr") assertFalse("$k=$v", v.orEmpty().any { it.isDigit() })
    }
}
