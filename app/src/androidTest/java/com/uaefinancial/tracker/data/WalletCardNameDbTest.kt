package com.uaefinancial.tracker.data

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.uaefinancial.tracker.core.IngestOutcome
import com.uaefinancial.tracker.parser.SmsParser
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
 * A wallet notification that names the card by NAME only ("Debit Mastercard. SOME CAFE AED 45.00", no digits), read by a rules-file
 * rule with no card at all. With the 2.8 cross-source merge it joins the bank's SMS for the same money (one row, the bank's card);
 * with no SMS it is kept once with the money as written and no card digits. Invented wordings only.
 */
@RunWith(AndroidJUnit4::class)
class WalletCardNameDbTest {
    private lateinit var db: AppDatabase
    private lateinit var repo: Repository

    @Before fun setUp() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(ctx, AppDatabase::class.java).allowMainThreadQueries().build()
        repo = Repository(db)
        SmsParser.setHomeCurrency("AED")
        SmsParser.setMonthFirstDates(false)
        Pack28.apply(
            listOf("crossSourceMerge", "notificationBanks"),
            listOf(
                Pack28.rule("Wallet", "w-name", """^\s*[^.]{2,40}\.\s*{MERCHANT}\s+{CUR}\s*{AMOUNT}\s*$""", "PURCHASE", "DEBIT", ",\"accountNotNamed\":true"),
                Pack28.rule("CBD", "cbd-cc", """Purchase of {CUR} {AMOUNT} on credit card {CARD} at {MERCHANT}\. Avl limit {ANYCUR} {AVAIL}""", "PURCHASE", "CREDIT"),
            ),
            listOf(Pack28.bank("Wallet", "WALLET")),
            "\"notificationBanks\":[{\"titlePattern\":\"^Wallet\",\"bank\":\"Wallet\",\"isAggregator\":true}]",
        )
    }

    @After fun tearDown() { Pack28.reset(); db.close() }

    private fun at(h: Int, min: Int = 0): Long = LocalDateTime.of(2026, 11, 20, h, min).toInstant(ZoneOffset.UTC).toEpochMilli()
    private fun sms(body: String, t: Long) = runBlocking { repo.ingestSms("CBD", body, t, null, SmsSource.LIVE) }
    private fun notif(body: String, t: Long) = runBlocking { repo.ingestSms("WALLET", body, t, null, SmsSource.NOTIF) }
    private fun txns() = runBlocking { db.dao().txnsListBetween(0L, Long.MAX_VALUE) }.sortedBy { it.id }

    private val w = "Debit Mastercard. SOME CAFE AED 45.00"
    private val b = "Purchase of AED 45.00 on credit card XXXX1234 at SOME CAFE DUBAI. Avl limit AED 955.00"

    @Test fun name_only_wallet_message_waits_for_the_bank_message_and_is_not_counted() {
        // 2.9.1: a wallet text is secondary. Read right (the money is in the message) but never counted on its own.
        assertEquals(IngestOutcome.IGNORED, notif(w, at(10)))
        assertTrue("no row, so in no total", txns().isEmpty())
        val m = runBlocking { db.dao().allSms() }.single()
        assertEquals(SmsStatus.WAITING, m.status)
        assertFalse("never an account of its own", runBlocking { db.dao().allCards() }.any { it.bank == "Wallet" })
    }

    @Test fun wallet_then_bank_sms_is_one_transaction_on_the_banks_card() {
        notif(w, at(10))
        assertEquals(IngestOutcome.TRANSACTION, sms(b, at(10, 1)))
        val t = txns().single()
        assertEquals(4_500L, t.amountMinor); assertEquals("1234", t.cardLast4); assertEquals("CBD", t.bank)
        assertFalse(runBlocking { db.dao().allCards() }.any { it.bank == "Wallet" })
        assertTrue("the wallet text is no longer waiting", runBlocking { db.dao().allSms() }.none { it.status == SmsStatus.WAITING })
    }

    @Test fun bank_sms_then_wallet_is_one_transaction() {
        sms(b, at(10))
        assertEquals(IngestOutcome.MERGED, notif(w, at(10, 2)))
        assertEquals(1, txns().size); assertEquals("1234", txns().single().cardLast4)
    }

    @Test fun a_re_read_keeps_one_transaction() {
        notif(w, at(10)); sms(b, at(10, 1))
        runBlocking { repo.reparseAll() }
        assertEquals(1, txns().size); assertEquals(4_500L, txns().single().amountMinor)
    }

    @Test fun a_different_amount_is_never_merged() {
        notif(w, at(10)); sms(b.replace("45.00", "54.00"), at(10, 1))
        assertEquals("only the bank's money counts; the wallet text keeps waiting", setOf(5_400L), txns().map { it.amountMinor }.toSet())
        assertEquals(1, runBlocking { db.dao().allSms() }.count { it.status == SmsStatus.WAITING })
    }
}
