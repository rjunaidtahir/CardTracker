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
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.time.LocalDateTime
import java.time.ZoneOffset

/**
 * 2.8 spec 7.2-7.6 and 15 on a real Room database: a wallet app notification and the bank SMS for the same money become ONE
 * row (lever crossSourceMerge), whichever arrives first; look-alikes stay apart; wallet money-in goes on one account and is
 * not spending. Invented wordings only.
 */
@RunWith(AndroidJUnit4::class)
class WalletMergeDbTest {
    private lateinit var db: AppDatabase
    private lateinit var repo: Repository

    @Before fun setUp() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(ctx, AppDatabase::class.java).allowMainThreadQueries().build()
        repo = Repository(db)
        SmsParser.setHomeCurrency("AED")
        SmsParser.setMonthFirstDates(false)
    }

    @After fun tearDown() { Pack28.reset(); db.close() }

    private fun at(h: Int, min: Int = 0): Long = LocalDateTime.of(2026, 11, 20, h, min).toInstant(ZoneOffset.UTC).toEpochMilli()
    private fun sms(body: String, t: Long) = runBlocking { repo.ingestSms("CBD", body, t, null, SmsSource.LIVE) }
    private fun notif(body: String, t: Long) = runBlocking { repo.ingestSms("WALLET", body, t, null, SmsSource.NOTIF) }
    private fun txns() = runBlocking { db.dao().txnsListBetween(0L, Long.MAX_VALUE) }.sortedBy { it.id }
    private fun cards() = runBlocking { db.dao().allCards() }
    private fun waiting() = runBlocking { db.dao().allSms() }.filter { it.status == SmsStatus.WAITING }

    private val wallet = Pack28.rule("Wallet", "w-visa", """^\s*{MERCHANT}\.\s*{CUR}\s*{AMOUNT}\s+with\s+Visa\s+Signature\s+{CARD}\s*$""", "PURCHASE", "CREDIT")
    private val bankSms = Pack28.rule("CBD", "cbd-cc", """Purchase of {CUR} {AMOUNT} on credit card {CARD} at {MERCHANT}\. Avl limit {ANYCUR} {AVAIL}""", "PURCHASE", "CREDIT")
    private val refundSms = Pack28.rule("CBD", "cbd-refund", """Refund of {CUR} {AMOUNT} on credit card {CARD} from {MERCHANT}\.""", "REFUND", "CREDIT")
    private val banks = listOf(Pack28.bank("Wallet", "WALLET"))
    private fun on(merge: Boolean = true) =
        Pack28.apply(if (merge) listOf("crossSourceMerge", "notificationBanks") else emptyList(), listOf(wallet, bankSms, refundSms), banks,
            "\"notificationBanks\":[{\"titlePattern\":\"^Wallet\",\"bank\":\"Wallet\",\"isAggregator\":true}]")

    private val walletBody = "SOME CAFE. AED 45.00 with Visa Signature 1234"
    private val smsBody = "Purchase of AED 45.00 on credit card XXXX1234 at SOME CAFE DUBAI. Avl limit AED 955.00"

    private fun assertOneMerged() {
        val t = txns().single()
        assertEquals(4_500L, t.amountMinor); assertEquals("AED", t.currency); assertEquals("PURCHASE", t.type)
        assertEquals("merchant from the wallet", "SOME CAFE", t.merchant)
        assertEquals("balance from the SMS", 95_500L, t.availableLimitMinor)
        assertEquals("card from the bank", "CBD", t.bank); assertEquals("1234", t.cardLast4)
        assertFalse("no empty wallet card is left", cards().any { it.bank == "Wallet" })
    }

    @Test fun wallet_notification_then_sms_is_one_transaction() {
        on()
        // 2.9.1: the wallet text waits (never counted on its own); the bank's SMS is the row and takes the wallet's merchant.
        assertEquals(IngestOutcome.IGNORED, notif(walletBody, at(10)))
        assertTrue(txns().isEmpty())
        assertEquals(IngestOutcome.TRANSACTION, sms(smsBody, at(10, 1)))
        assertOneMerged()
    }

    @Test fun sms_then_wallet_notification_is_one_transaction() {
        on()
        sms(smsBody, at(10))
        assertEquals(IngestOutcome.MERGED, notif(walletBody, at(10, 2)))
        assertOneMerged()
    }

    @Test fun a_re_read_keeps_one_transaction() {
        on()
        notif(walletBody, at(10)); sms(smsBody, at(10, 1))
        runBlocking { repo.reparseAll() }
        assertEquals(1, txns().size); assertEquals(4_500L, txns().single().amountMinor)
    }

    @Test fun different_merchants_of_the_same_amount_stay_two() {
        on()
        notif("GARDEN TOOLS. AED 45.00 with Visa Signature 1234", at(10))
        sms(smsBody, at(10, 1))
        // 2.9.1: the bank's row is the money; the wallet text of another merchant is not joined and is not counted.
        assertEquals(1, txns().size)
        assertEquals("SOME CAFE", txns().single().merchant.take(9))
        assertEquals(1, waiting().size)
    }

    @Test fun purchase_and_refund_of_the_same_amount_stay_two() {
        on()
        notif(walletBody, at(10))
        sms("Refund of AED 45.00 on credit card XXXX1234 from SOME CAFE.", at(10, 1))
        // A refund is money in: never joined with a purchase. Only the bank's refund is a row.
        assertEquals(listOf("REFUND"), txns().map { it.type })
        assertEquals(1, waiting().size)
    }

    @Test fun the_same_purchase_an_hour_apart_stays_two() {
        on()
        notif(walletBody, at(10))
        sms(smsBody, at(11, 5))
        assertEquals(1, txns().size)
        assertEquals("outside the window: not joined", 1, waiting().size)
    }

    @Test fun different_amounts_keep_both() {
        on()
        notif(walletBody, at(10))
        sms(smsBody.replace("45.00", "54.00"), at(10, 1))
        assertEquals(listOf(5_400L), txns().map { it.amountMinor })
        assertEquals(1, waiting().size)
    }

    @Test fun two_candidates_merge_nothing() {
        on()
        notif(walletBody, at(10))
        notif(walletBody.replace("SOME CAFE", "SOME CAFE TWO"), at(10, 3))
        sms(smsBody, at(10, 4))
        assertEquals("ambiguous: the bank's row only, nothing joined by guess", 1, txns().size)
        assertEquals("both wallet texts keep waiting", 2, waiting().size)
        assertTrue(waiting().all { it.note == Repository.WAIT_AMBIGUOUS_NOTE })
    }

    @Test fun lever_off_keeps_the_2_7_behaviour() {
        on(merge = false)
        notif(walletBody, at(10))
        sms(smsBody, at(10, 1))
        // 2.7: the bank names differ (Wallet vs CBD), so nothing matched them and both were counted.
        assertEquals(2, txns().size)
    }

    // ---- section 15: wallet money-in with no account or card
    private val moneyIn = Pack28.rule("e& money", "eand-in", """Good news! {CUR} {AMOUNT} from {MERCHANT} in your account\.""", "TRANSFER_IN", "ACCOUNT", ",\"accountNotNamed\":true")

    @Test fun money_in_that_names_no_account_asks_which_account_and_is_filed_nowhere() {
        // 2.9.1: never a shared "e& money ·????" account. The message waits in Needs review, counted nowhere, until you answer.
        Pack28.apply(emptyList(), listOf(moneyIn), listOf(Pack28.bank("e& money", "EANDMONEY")))
        runBlocking {
            repo.ingestSms("EANDMONEY", "Good news! AED 200.00 from SOME FRIEND in your account. Check your new balance in the app.", at(9), null, SmsSource.LIVE)
            repo.ingestSms("EANDMONEY", "Good news! AED 75.00 from OTHER FRIEND in your account. Check your new balance in the app.", at(12), null, SmsSource.LIVE)
        }
        assertTrue(txns().isEmpty())
        assertTrue("no unnamed account is made", cards().none { it.bank == "e& money" })
        val asked = runBlocking { db.dao().allSms() }
        assertEquals(2, asked.size)
        assertTrue(asked.all { it.status == SmsStatus.FAILED && it.note == Repository.WHICH_ACCOUNT })
        // The answer: a new account by its last digits. It is filed there, is money in, and is not spending.
        assertTrue(runBlocking { repo.answerWhich(asked.first().id, null, "5566", false) })
        val rows = txns()
        assertEquals(1, rows.size)
        assertEquals("TRANSFER_IN", rows.single().type); assertEquals(20_000L, rows.single().amountMinor)
        val accounts = cards().filter { it.bank == "e& money" }
        assertEquals(1, accounts.size)
        assertEquals(CardTypes.ACCOUNT, accounts.single().cardType)
        assertFalse("an account is not counted as spending by default", accounts.single().countInSpending)
        assertEquals(accounts.single().cardKey, rows.single().cardKey)
    }
}
