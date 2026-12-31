package com.uaefinancial.tracker.data

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.uaefinancial.tracker.core.CardKeys
import com.uaefinancial.tracker.core.IngestOutcome
import com.uaefinancial.tracker.parser.CardType
import com.uaefinancial.tracker.parser.SmsParser
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.time.LocalDateTime
import java.time.ZoneOffset

/**
 * 2.9.1 items 5 and 9 on a real Room database. Item 5: money whose message names no account or card is never filed under an
 * unnamed or guessed account; pairing is tried first; otherwise it asks "Which account?" / "Which card?" and is in no total until
 * you answer; the answer is your own fix and survives re-reads. Item 9: a wallet text is secondary: it joins the bank's row when
 * exactly one fits (either arrival order), never counts on its own, never opens an account. Invented wordings and values only.
 */
@RunWith(AndroidJUnit4::class)
class Pairing291DbTest {
    private lateinit var db: AppDatabase
    private lateinit var repo: Repository
    private lateinit var prefs: Prefs

    @Before fun setUp() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(ctx, AppDatabase::class.java).allowMainThreadQueries().build()
        prefs = Prefs(ctx)
        prefs.whichDefaults = emptySet()
        repo = Repository(db, prefs)
        SmsParser.setHomeCurrency("AED")
        SmsParser.setMonthFirstDates(false)
        rules()
    }

    @After fun tearDown() { prefs.whichDefaults = emptySet(); Pack28.reset(); db.close() }

    private fun at(h: Int, min: Int = 0): Long = LocalDateTime.of(2026, 11, 20, h, min).toInstant(ZoneOffset.UTC).toEpochMilli()
    private fun sms(body: String, t: Long, sender: String = "CBD") = runBlocking { repo.ingestSms(sender, body, t, null, SmsSource.LIVE) }
    private fun app(body: String, t: Long) = runBlocking { repo.ingestSms("CBD", body, t, null, SmsSource.NOTIF) }
    private fun wallet(body: String, t: Long) = runBlocking { repo.ingestSms("WALLET", body, t, null, SmsSource.NOTIF) }
    private fun txns() = runBlocking { db.dao().txnsListBetween(0L, Long.MAX_VALUE) }.sortedBy { it.id }
    private fun cards() = runBlocking { db.dao().allCards() }
    private fun allSms() = runBlocking { db.dao().allSms() }.sortedBy { it.id }
    private fun waiting() = allSms().filter { it.status == SmsStatus.WAITING }
    private fun asked() = allSms().filter { it.status == SmsStatus.FAILED && it.note?.startsWith(Repository.WHICH_PREFIX) == true }
    private fun reread() = runBlocking { repo.reparseAll() }
    private fun total() = txns().sumOf { it.amountMinor }
    private fun setBody(id: Long, body: String) = db.openHelper.writableDatabase.execSQL("UPDATE sms SET body = ? WHERE id = ?", arrayOf(body, id))

    // ---- invented rules
    private val cc = Pack28.rule("CBD", "p-cc", """Purchase of {CUR} {AMOUNT} on credit card {CARD} at {MERCHANT}\. Avl limit {ANYCUR} {AVAIL}""", "PURCHASE", "CREDIT")
    private val ccApp = Pack28.rule("CBD", "p-cc-app", """^\s*Card {CARD} spent {CUR} {AMOUNT} at {MERCHANT}\s*$""", "PURCHASE", "CREDIT")
    private val refund = Pack28.rule("CBD", "p-refund", """Refund of {CUR} {AMOUNT} on credit card {CARD} from {MERCHANT}\.""", "REFUND", "CREDIT")
    private val acctNamed = Pack28.rule("CBD", "p-acct-n", """^\s*Zed debit of {CUR} {AMOUNT} at {MERCHANT}\. Account {CARD}\s*$""", "PURCHASE", "ACCOUNT")
    private val acctUnnamed = Pack28.rule("CBD", "p-acct-u", """^\s*Zed debit of {CUR} {AMOUNT} at {MERCHANT}\.\s*$""", "PURCHASE", "ACCOUNT", ",\"accountNotNamed\":true")
    private val acctOther = Pack28.rule("CBD", "p-acct-o", """^\s*Quad debit of {CUR} {AMOUNT} at {MERCHANT}\.\s*$""", "PURCHASE", "ACCOUNT", ",\"accountNotNamed\":true")
    private val acctApp = Pack28.rule("CBD", "p-acct-app", """^\s*Account {CARD} debited {CUR} {AMOUNT} at {MERCHANT}\s*$""", "PURCHASE", "ACCOUNT")
    private val payUnnamed = Pack28.rule("CBD", "p-pay", """^\s*Card payment of {CUR} {AMOUNT} received\.\s*$""", "PAYMENT", "CREDIT")
    private val walletVisa = Pack28.rule("Wallet", "p-w-visa", """^\s*{MERCHANT}\.\s*{CUR}\s*{AMOUNT}\s+with\s+Visa\s+Signature\s+{CARD}\s*$""", "PURCHASE", "CREDIT")
    private val walletName = Pack28.rule("Wallet", "p-w-name", """^\s*[^.]{2,40}\.\s*{MERCHANT}\s+{CUR}\s*{AMOUNT}\s*$""", "PURCHASE", "DEBIT", ",\"accountNotNamed\":true")
    private val tabby = Pack28.rule("Tabby", "p-tabby", """^\s*You spent {CUR} {AMOUNT} at {MERCHANT}\.\s*$""", "PURCHASE", "CREDIT",
        ",\"accountNotNamed\":true,\"productName\":\"Tabby Card\"")

    private fun rules(extra: List<String> = emptyList(), levers: List<String> = listOf("crossSourceMerge", "notificationBanks")) =
        Pack28.apply(
            levers, listOf(cc, ccApp, refund, acctNamed, acctUnnamed, acctOther, acctApp, payUnnamed, walletVisa, walletName, tabby) + extra,
            listOf(Pack28.bank("Wallet", "WALLET")),
            "\"notificationBanks\":[{\"titlePattern\":\"^Wallet\",\"bank\":\"Wallet\",\"isAggregator\":true}]",
        )

    private val bankBody = "Purchase of AED 45.00 on credit card XXXX1234 at SOME CAFE DUBAI. Avl limit AED 955.00"
    private val appBody = "Card XXXX1234 spent AED 45.00 at SOME CAFE"
    private val walletBody = "SOME CAFE. AED 45.00 with Visa Signature 1234"
    private val walletNoDigits = "Debit Mastercard. SOME CAFE AED 45.00"

    private fun assertOneBankRow(card: String = "1234") {
        val t = txns().single()
        assertEquals(4_500L, t.amountMinor); assertEquals("AED", t.currency); assertEquals("PURCHASE", t.type)
        assertEquals("CBD", t.bank); assertEquals(card, t.cardLast4)
        assertFalse("a wallet never has an account of its own", cards().any { it.bank == "Wallet" })
    }

    // ================================================================ item 9: wallet texts are secondary

    @Test fun wallet_first_then_sms_is_one_row_and_the_wallet_never_counted_alone() {
        assertEquals(IngestOutcome.IGNORED, wallet(walletBody, at(10)))
        assertTrue("waiting, not counted", txns().isEmpty())
        assertEquals(1, waiting().size)
        assertTrue("no question, no Needs review", asked().isEmpty() && allSms().none { it.status == SmsStatus.FAILED })
        assertEquals(IngestOutcome.TRANSACTION, sms(bankBody, at(10, 1)))
        assertOneBankRow()
        assertEquals("merchant from the wallet text", "SOME CAFE", txns().single().merchant)
        assertTrue(waiting().isEmpty())
    }

    @Test fun sms_first_then_wallet_is_one_row() {
        sms(bankBody, at(10))
        assertEquals(IngestOutcome.MERGED, wallet(walletBody, at(10, 2)))
        assertOneBankRow()
        assertTrue(waiting().isEmpty())
    }

    @Test fun a_wallet_text_with_no_card_digits_waits_uncounted_then_joins_the_sms() {
        assertEquals(IngestOutcome.IGNORED, wallet(walletNoDigits, at(10)))
        assertTrue(txns().isEmpty()); assertEquals(1, waiting().size); assertTrue(cards().isEmpty())
        sms(bankBody, at(10, 1))
        assertOneBankRow()
        assertTrue(waiting().isEmpty())
    }

    @Test fun a_wallet_text_that_never_finds_a_bank_message_stays_in_wallet_only_and_is_never_counted() {
        wallet(walletNoDigits, at(10))
        reread()
        assertTrue(txns().isEmpty()); assertEquals(1, waiting().size); assertTrue(cards().isEmpty())
        assertTrue("nothing in Needs review", allSms().none { it.status == SmsStatus.FAILED })
        assertEquals(1, runBlocking { repo.pairingCounts() }.waiting)
    }

    @Test fun app_notification_then_sms_then_wallet_is_one_row() {
        app(appBody, at(10))
        sms(bankBody, at(10, 1))
        assertEquals("the bank's two messages are one row", 1, txns().size)
        assertEquals(IngestOutcome.MERGED, wallet(walletBody, at(10, 2)))
        assertOneBankRow()
    }

    @Test fun wallet_then_app_notification_then_sms_is_one_row() {
        wallet(walletBody, at(10))
        app(appBody, at(10, 1))
        assertEquals(1, txns().size)
        assertEquals(IngestOutcome.MERGED, sms(bankBody, at(10, 2)))
        assertOneBankRow()
        assertTrue(waiting().isEmpty())
    }

    @Test fun two_same_amount_purchases_in_the_window_are_never_merged_by_guess() {
        sms(bankBody, at(10))
        sms(bankBody.replace("955.00", "910.00"), at(10, 3))
        wallet(walletBody, at(10, 4))
        assertEquals("both bank rows stay, no duplicate from the wallet", 2, txns().size)
        assertEquals(9_000L, total())
        assertEquals(1, waiting().size)
        assertEquals(Repository.WAIT_AMBIGUOUS_NOTE, waiting().single().note)
        reread()
        assertEquals(2, txns().size); assertEquals(9_000L, total()); assertEquals(1, waiting().size)
        assertEquals(1, runBlocking { repo.pairingCounts() }.ambiguous)
    }

    @Test fun two_waiting_wallet_texts_and_one_bank_message_join_nothing() {
        wallet(walletBody, at(10)); wallet(walletBody.replace("SOME CAFE", "SOME CAFE TWO"), at(10, 3))
        sms(bankBody, at(10, 4))
        assertEquals(1, txns().size); assertEquals(4_500L, total())
        assertEquals(2, waiting().size)
        assertTrue(waiting().all { it.note == Repository.WAIT_AMBIGUOUS_NOTE })
    }

    @Test fun a_refund_is_never_merged_with_a_purchase() {
        wallet(walletBody, at(10))
        sms("Refund of AED 45.00 on credit card XXXX1234 from SOME CAFE.", at(10, 1))
        assertEquals(listOf("REFUND"), txns().map { it.type })
        assertEquals("the wallet purchase keeps waiting", 1, waiting().size)
    }

    @Test fun a_re_read_after_a_rules_update_gives_no_second_row() {
        wallet(walletBody, at(10)); sms(bankBody, at(10, 1))
        reread()
        assertOneBankRow()
        rules(levers = listOf("crossSourceMerge", "notificationBanks"))
        reread()
        assertOneBankRow()
        assertTrue(waiting().isEmpty())
        // The other order too.
        val t = txns().single()
        assertEquals(4_500L, t.amountMinor)
    }

    @Test fun a_wallet_text_alone_never_counts_even_on_a_certain_card() {
        // 3.0: one known card ending 1234, but no bank message for this purchase: the wallet text waits under "Wallet only".
        sms(bankBody.replace("45.00", "10.00"), at(9))
        assertEquals(IngestOutcome.IGNORED, wallet(walletBody, at(11)))
        assertEquals(1, txns().size); assertEquals(1, waiting().size)
        assertTrue(cards().none { it.bank == "Wallet" })
        // Digits that match no card of yours: it waits.
        assertEquals(IngestOutcome.IGNORED, wallet(walletBody.replace("1234", "9876").replace("45.00", "12.00"), at(13)))
        assertEquals(1, txns().size); assertEquals(2, waiting().size)
    }

    @Test fun the_2_7_behaviour_stays_with_the_merge_lever_off() {
        rules(levers = emptyList())
        wallet(walletBody, at(10))
        sms(bankBody, at(10, 1))
        assertEquals("2.7: both counted, as before", 2, txns().size)
        assertTrue(waiting().isEmpty())
    }

    // ================================================================ item 5: Which account? / Which card?

    private val unnamedBody = "Zed debit of AED 75.00 at SOME SHOP."
    private val namedBody = "Zed debit of AED 20.00 at OTHER SHOP. Account XXXX4455"

    @Test fun money_that_names_no_account_is_not_filed_anywhere_and_asks() {
        assertEquals(IngestOutcome.FAILED, sms(unnamedBody, at(10)))
        assertTrue(txns().isEmpty())
        assertTrue("no Bank ·???? account", cards().none { CardKeys.formOf(it.cardKey) == CardKeys.Form.NOT_NAMED })
        assertTrue(cards().isEmpty())
        assertEquals(Repository.WHICH_ACCOUNT, asked().single().note)
        assertEquals(1, runBlocking { repo.pairingCounts() }.which)
        reread()
        assertTrue(txns().isEmpty()); assertTrue(cards().isEmpty()); assertEquals(1, asked().size)
    }

    @Test fun the_only_account_at_the_bank_is_preselected_never_used_silently() {
        sms(namedBody, at(9))
        val before = total()
        sms(unnamedBody, at(10))
        assertEquals("not filed on the only account", 1, txns().size)
        assertEquals(before, total())
        val info = runBlocking { repo.whichInfo(asked().single()) }
        assertNotNull(info)
        assertEquals("CBD ·4455", info!!.suggestedKey)
        assertEquals(7_500L, info.amountMinor); assertEquals("AED", info.currency); assertFalse(info.moneyIn)
        assertFalse(info.isCard)
    }

    @Test fun totals_do_not_change_until_you_answer_then_the_answer_survives_a_re_read() {
        sms(namedBody, at(9))
        val before = total()
        sms(unnamedBody, at(10))
        assertEquals(before, total())
        val id = asked().single().id
        assertTrue(runBlocking { repo.answerWhich(id, "CBD ·4455", null, false) })
        assertEquals(2, txns().size)
        assertEquals(before + 7_500L, total())
        val row = txns().first { it.amountMinor == 7_500L }
        assertEquals("CBD ·4455", row.cardKey); assertEquals("PURCHASE", row.type)
        assertTrue("it is your own fix", runBlocking { db.dao().allFixes() }.any { it.cardLast4 == "4455" && it.lockedFields == "CARD" })
        assertTrue(asked().isEmpty())
        reread()
        assertEquals(2, txns().size); assertEquals(before + 7_500L, total())
        assertEquals("CBD ·4455", txns().first { it.amountMinor == 7_500L }.cardKey)
        assertTrue(asked().isEmpty())
    }

    @Test fun adding_an_account_makes_it_and_files_there() {
        sms(unnamedBody, at(10))
        assertTrue(runBlocking { repo.answerWhich(asked().single().id, null, "7788", false) })
        assertEquals("CBD ·7788", txns().single().cardKey)
        assertEquals(CardTypes.ACCOUNT, cards().single().cardType)
        reread()
        assertEquals("CBD ·7788", txns().single().cardKey)
    }

    @Test fun not_mine_hides_it_and_it_stays_hidden() {
        sms(unnamedBody, at(10))
        runBlocking { repo.saveFix(asked().single().id, null, 0, "AED", "", null, CardType.CREDIT, at(10)) }
        assertTrue(txns().isEmpty()); assertTrue(asked().isEmpty())
        reread()
        assertTrue(txns().isEmpty()); assertTrue(asked().isEmpty())
        assertEquals(SmsStatus.IGNORED, allSms().single().status)
    }

    @Test fun a_re_read_after_a_rules_fix_that_names_the_account_clears_the_question() {
        sms(unnamedBody, at(10))
        assertEquals(1, asked().size)
        // The rules file now reads the account (simulated: the message text and the rules both carry it).
        setBody(allSms().single().id, "Zed debit of AED 75.00 at SOME SHOP. Account XXXX4455")
        reread()
        assertTrue(asked().isEmpty())
        assertEquals("CBD ·4455", txns().single().cardKey)
        assertEquals(SmsStatus.TRANSACTION, allSms().single().status)
    }

    @Test fun use_for_similar_messages_applies_only_to_the_same_rule_and_is_off_by_default() {
        sms(unnamedBody, at(9)); sms(unnamedBody.replace("75.00", "76.00"), at(10)); sms("Quad debit of AED 77.00 at SOME SHOP.", at(11))
        assertEquals(3, asked().size)
        // Off: only the one you answer moves.
        val first = asked().first()
        assertTrue(runBlocking { repo.answerWhich(first.id, null, "4455", false) })
        assertEquals(1, txns().size); assertEquals(2, asked().size)
        assertTrue(prefs.whichDefaults.isEmpty())
        // On: the other message of the same rule joins, a later one too; the other rule still asks.
        val second = asked().first { it.body.contains("76.00") }
        assertTrue(runBlocking { repo.answerWhich(second.id, "CBD ·4455", null, true) })
        assertEquals(2, txns().size)
        assertEquals(1, asked().size)
        assertTrue(asked().single().ruleId.orEmpty().endsWith("p-acct-o"))
        assertEquals(CardKeysOf4455, txns().map { it.cardKey }.distinct().single())
        sms("Zed debit of AED 78.00 at SOME SHOP.", at(12))
        assertEquals(3, txns().size)
        assertEquals("CBD ·4455", txns().last().cardKey)
        assertEquals("the other rule is not affected", 1, asked().size)
    }

    private val CardKeysOf4455 = "CBD ·4455"

    // ---- a re-read never loses the account an entry already has (beta feedback 28 Dec: 60 messages on hold for this)

    private fun assertKeptOn4455(what: String) {
        assertTrue("$what: nothing on hold: " + runBlocking { db.dao().heldReadingsNow() }.map { it.newSummary }, runBlocking { db.dao().heldReadingsNow() }.isEmpty())
        assertEquals(what, listOf("CBD ·4455"), txns().filter { it.amountMinor in 7_500L..7_800L }.map { it.cardKey }.distinct())
        assertTrue("$what: nothing asked again", asked().isEmpty())
        assertTrue("$what: no unnamed account", cards().none { CardKeys.formOf(it.cardKey) == CardKeys.Form.NOT_NAMED })
    }

    @Test fun a_second_account_does_not_take_the_account_off_older_entries() {
        // Filed when 4455 was the only account at the bank (as 2.8 did); a second account appears later.
        repo.whichAccountPrompt = false
        sms(namedBody, at(9)); sms(unnamedBody, at(10))
        repo.whichAccountPrompt = true
        assertEquals("CBD ·4455", txns().last().cardKey)
        sms(namedBody.replace("4455", "6677").replace("20.00", "21.00"), at(11))
        val before = total()
        reread(); assertKeptOn4455("first re-read")
        reread(); assertKeptOn4455("second re-read")
        assertEquals(3, txns().size); assertEquals(before, total())
        assertEquals("the other account keeps only its own", 1, txns().count { it.cardKey == "CBD ·6677" })
    }

    @Test fun a_card_an_older_build_left_on_hold_for_a_lost_account_clears_at_the_next_re_read() {
        repo.whichAccountPrompt = false
        sms(namedBody, at(9)); sms(unnamedBody, at(10))
        repo.whichAccountPrompt = true
        sms(namedBody.replace("4455", "6677").replace("20.00", "21.00"), at(11))
        val held = txns().first { it.amountMinor == 7_500L }
        // As the older build saved it: the new reading has no account.
        runBlocking {
            db.dao().insertReading(SmsReadingEntity(
                smsId = held.smsId!!, engineVersion = 10, createdAt = at(12),
                keptSummary = "purchase AED 75.00 · SOME SHOP · CBD 4455",
                newSummary = "purchase AED 75.00 · SOME SHOP (changes: card or account, card digits)",
            ))
        }
        val before = total()
        reread(); assertKeptOn4455("re-read after the update")
        assertEquals(3, txns().size); assertEquals(before, total())
    }

    @Test fun your_answer_for_similar_messages_survives_a_re_read_with_two_accounts() {
        sms(namedBody, at(8)); sms(namedBody.replace("4455", "6677").replace("20.00", "21.00"), at(9))
        sms(unnamedBody, at(10)); sms(unnamedBody.replace("75.00", "76.00"), at(11))
        assertTrue(runBlocking { repo.answerWhich(asked().first().id, "CBD ·4455", null, true) })
        sms("Zed debit of AED 78.00 at SOME SHOP.", at(12))
        assertEquals(5, txns().size)
        val before = total()
        reread(); assertKeptOn4455("re-read")
        assertEquals(5, txns().size); assertEquals(before, total())
    }

    @Test fun a_message_that_now_names_another_account_is_still_held() {
        repo.whichAccountPrompt = false
        sms(namedBody, at(9)); sms(unnamedBody, at(10))
        repo.whichAccountPrompt = true
        sms(namedBody.replace("4455", "6677").replace("20.00", "21.00"), at(11))
        setBody(allSms().first { it.body.contains("75.00") }.id, "Zed debit of AED 75.00 at SOME SHOP. Account XXXX6677")
        reread()
        assertEquals("a different account is your decision", 1, runBlocking { db.dao().heldReadingsNow() }.size)
        assertEquals("CBD ·4455", txns().first { it.amountMinor == 7_500L }.cardKey)
    }

    @Test fun an_unnamed_message_pairs_with_an_app_notification_that_names_the_account_either_order() {
        // Notification first.
        app("Account XXXX4455 debited AED 75.00 at SOME SHOP", at(10))
        sms(unnamedBody, at(10, 1))
        assertEquals("one row on the named account", 1, txns().size)
        assertEquals("CBD ·4455", txns().single().cardKey)
        assertTrue(asked().isEmpty())
        // SMS first (asks), then the notification that names the account clears the question.
        sms("Zed debit of AED 33.00 at LATER SHOP.", at(14))
        assertEquals(1, asked().size)
        app("Account XXXX4455 debited AED 33.00 at LATER SHOP", at(14, 2))
        assertTrue(asked().isEmpty())
        assertEquals(2, txns().size)
        assertEquals(setOf("CBD ·4455"), txns().map { it.cardKey }.toSet())
        assertEquals(10_800L, total())
    }

    @Test fun a_card_payment_receipt_that_names_no_card_asks_which_card() {
        sms(bankBody.replace("45.00", "5.00"), at(9))
        assertEquals(IngestOutcome.FAILED, sms("Card payment of AED 200.00 received.", at(10)))
        val m = asked().single()
        assertEquals(Repository.WHICH_CARD, m.note)
        val info = runBlocking { repo.whichInfo(m) }!!
        assertTrue(info.isCard)
        assertEquals("CBD ·1234", info.suggestedKey)
        assertEquals(1, txns().size)
        assertTrue(runBlocking { repo.answerWhich(m.id, "CBD ·1234", null, false) })
        assertEquals(2, txns().size)
        assertEquals("PAYMENT", txns().last().type)
        assertEquals("CBD ·1234", txns().last().cardKey)
    }

    @Test fun a_product_named_in_the_message_counts_as_named() {
        assertEquals(IngestOutcome.TRANSACTION, sms("You spent AED 30.00 at NOON.", at(10), sender = "Tabby"))
        assertEquals("Tabby ·Tabby Card", txns().single().cardKey)
        assertTrue(asked().isEmpty())
    }

    @Test fun a_wallet_text_never_asks() {
        wallet(walletNoDigits, at(10))
        assertTrue(asked().isEmpty())
        assertTrue(allSms().none { it.status == SmsStatus.FAILED })
    }

    @Test fun reports_carry_counts_only() {
        sms(unnamedBody, at(10)); wallet(walletNoDigits, at(11))
        val c = runBlocking { repo.pairingCounts() }
        assertEquals(1, c.which); assertEquals(1, c.waiting); assertEquals(0, c.merged); assertEquals(0, c.ambiguous)
        val h = runBlocking { repo.healthCounts(0L) { _, _ -> null } }
        assertEquals(1, h.which); assertEquals(1, h.walletWaiting)
    }

    @Test fun a_row_a_re_read_already_has_is_left_alone() {
        // The state before the question existed: an unnamed row on the shared key. A re-read never removes it to ask.
        repo.whichAccountPrompt = false
        sms(unnamedBody, at(10))
        assertEquals(1, txns().size)
        repo.whichAccountPrompt = true
        reread()
        assertEquals(1, txns().size); assertEquals(7_500L, total()); assertTrue(asked().isEmpty())
        assertNull(txns().single().cardLast4)
    }
}
