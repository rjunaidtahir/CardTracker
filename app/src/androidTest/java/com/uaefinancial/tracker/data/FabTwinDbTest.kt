package com.uaefinancial.tracker.data

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.uaefinancial.tracker.parser.CategoryRules
import com.uaefinancial.tracker.parser.SmsParser
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.time.LocalDateTime
import java.time.ZoneOffset

/**
 * FAB sends two messages for one card payment or bill, about a minute apart: one says what it was for and names no account, the
 * other names the account. They are one entry, on that account, when they arrive and after every re-read. Invented values only.
 */
@RunWith(AndroidJUnit4::class)
class FabTwinDbTest {
    private lateinit var db: AppDatabase
    private lateinit var repo: Repository

    @Before fun setUp() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(ctx, AppDatabase::class.java).allowMainThreadQueries().build()
        repo = Repository(db)
        SmsParser.setHomeCurrency("AED")
        SmsParser.setMonthFirstDates(false)
    }

    @After fun tearDown() { db.close() }

    private fun at(h: Int, min: Int = 0): Long = LocalDateTime.of(2026, 11, 20, h, min).toInstant(ZoneOffset.UTC).toEpochMilli()
    private fun debit(amount: String, acct: String = "4455", balance: String = "9000.00") =
        "Outward Remittance\nDebit\nAccount XXXX$acct\nAED $amount\nDate 20/11/2026\nBalance AED $balance"
    private fun accountDebit(amount: String, acct: String = "4455") =
        "An amount of AED $amount has been debited from your FAB account XXXX$acct on 20/11/26 .Your Available Balance is AED 9000.00"
    private fun bill(amount: String, to: String = "ZEDPOWER") =
        "Dear Customer, Your payment instructions of AED $amount to $to for consumer number 000111222 has been processed on 20/11/2026 14:00"
    private fun cardPayment(amount: String) =
        "Dear Customer, Your payment instructions of AED $amount to 5000********1122 has been processed on 20/11/2026 14:00"
    private fun salary(acct: String) = "Salary Credit\nAccount XXXX$acct\nAED 1.00\n19/11/26\nAvailable Balance AED 9500.00"

    private fun sms(body: String, t: Long) = runBlocking { repo.ingestSms("FAB", body, t, t, "SMS") }
    private fun allSms() = runBlocking { db.dao().allSms() }
    private fun out() = runBlocking { db.dao().txnsListBetween(0L, Long.MAX_VALUE) }.filter { it.type != "TRANSFER_IN" }.sortedBy { it.id }
    private fun held() = runBlocking { db.dao().heldReadingsNow() }
    private fun waiting() = runBlocking { db.dao().failedSmsList() }
    private fun reread() = runBlocking { repo.reparseAll() }
    /** Two accounts at the bank, so the app cannot fall back on "the only one". */
    private fun twoAccounts() { sms(salary("4455"), at(6)); sms(salary("6677"), at(7)) }
    /** Moves a stored message in time: an older version kept these two apart, and the rows are still apart. */
    private fun moveTo(part: String, t: Long) {
        val id = allSms().single { it.body.contains(part) }.id
        db.openHelper.writableDatabase.execSQL("UPDATE sms SET receivedAt = ? WHERE id = ?", arrayOf<Any>(t, id))
    }

    private fun assertOne(what: String, type: String, minor: Long, key: String = "FAB ·4455") {
        val rows = out().map { listOf(it.cardKey, it.type, it.amountMinor, it.merchant) }
        assertEquals("$what: one entry: $rows, held ${held().map { it.newSummary }}", 1, rows.size)
        val t = out().single()
        assertEquals(what, listOf(key, type, minor), listOf(t.cardKey, t.type, t.amountMinor))
        assertEquals("$what: the balance of the message that names the account", 900_000L, t.availableLimitMinor)
        assertTrue("$what: nothing on hold: ${held().map { it.newSummary }}", held().isEmpty())
        assertTrue("$what: nothing asked: ${waiting().map { it.note }}", waiting().isEmpty())
    }

    // ---- as they arrive, then two re-reads

    @Test fun a_bill_then_its_debit_is_one_spend_on_the_named_account() {
        twoAccounts(); sms(bill("250.00"), at(14)); sms(debit("250.00"), at(14, 1))
        assertOne("live", "PURCHASE", 25_000L)
        assertTrue(out().single().merchant, out().single().merchant.contains("ZEDPOWER", ignoreCase = true))
        reread(); assertOne("re-read", "PURCHASE", 25_000L)
        reread(); assertOne("second re-read", "PURCHASE", 25_000L)
        assertTrue(out().single().merchant.contains("ZEDPOWER", ignoreCase = true))
    }

    @Test fun a_debit_then_its_bill_is_one_spend_on_the_named_account() {
        twoAccounts(); sms(accountDebit("250.00"), at(14)); sms(bill("250.00"), at(14, 1))
        assertOne("live", "PURCHASE", 25_000L)
        assertTrue(out().single().merchant.contains("ZEDPOWER", ignoreCase = true))
        reread(); assertOne("re-read", "PURCHASE", 25_000L)
    }

    @Test fun a_card_payment_and_its_debit_are_one_transfer_in_either_order() {
        twoAccounts(); sms(cardPayment("700.00"), at(14)); sms(debit("700.00"), at(14, 1))
        assertOne("payment first", "TRANSFER_OUT", 70_000L)
        reread(); assertOne("payment first, re-read", "TRANSFER_OUT", 70_000L)
        db.clearAllTables()
        twoAccounts(); sms(debit("700.00"), at(14)); sms(cardPayment("700.00"), at(14, 1))
        assertOne("debit first", "TRANSFER_OUT", 70_000L)
        reread(); assertOne("debit first, re-read", "TRANSFER_OUT", 70_000L)
    }

    @Test fun a_transfer_whose_two_messages_both_name_the_account_stays_one_entry() {
        twoAccounts()
        sms("Dear Customer, your funds transfer request of  AED 700.00 to IBAN/Account/Card XXXX1122 has been processed successfully from your account/card XXXX4455 on 20/11/2026 14:00", at(14))
        sms(debit("700.00"), at(14, 1))
        assertOne("live", "TRANSFER_OUT", 70_000L)
        reread(); assertOne("re-read", "TRANSFER_OUT", 70_000L)
    }

    // ---- already counted twice by an older version

    /** The bill or payment was filed on the only account known at the time; its debit was saved as a second entry. */
    private fun countedTwice(body: String, amount: String) {
        repo.whichAccountPrompt = false
        sms(salary("4455"), at(6)); sms(body, at(8)); sms(debit(amount), at(14, 1))
        repo.whichAccountPrompt = true
        sms(salary("6677"), at(15))
        moveTo("payment instructions", at(14))
    }

    @Test fun a_bill_already_counted_twice_becomes_one_spend_at_the_re_read() {
        countedTwice(bill("250.00"), "250.00")
        assertEquals("counted twice before", 2, out().size)
        reread(); assertOne("re-read", "PURCHASE", 25_000L)
        reread(); assertOne("second re-read", "PURCHASE", 25_000L)
    }

    @Test fun a_payment_saved_on_the_wrong_account_moves_to_the_account_its_debit_names() {
        repo.whichAccountPrompt = false
        sms(salary("6677"), at(6)); sms(cardPayment("700.00"), at(8)); sms(debit("700.00"), at(14, 1))
        repo.whichAccountPrompt = true
        moveTo("payment instructions", at(14))
        assertEquals("two entries on two accounts before", setOf("FAB ·4455", "FAB ·6677"), out().map { it.cardKey }.toSet())
        reread(); assertOne("re-read", "TRANSFER_OUT", 70_000L)
    }

    @Test fun your_category_and_your_own_reading_of_the_bill_stay() {
        countedTwice(bill("250.00"), "250.00")
        val b = out().first { it.type == "PURCHASE" }
        runBlocking {
            db.dao().upsertOverrides(listOf(TxnOverrideEntity(dedupKey = allSms().single { it.id == b.smsId }.dedupKey, categoryId = CategoryRules.FAMILY)))
            repo.keepCurrentReading(b.smsId!!)
        }
        reread(); assertOne("re-read", "PURCHASE", 25_000L)
        assertEquals(CategoryRules.FAMILY, out().single().categoryId)
        assertTrue(out().single().categoryUserSet)
    }

    // ---- never guessed

    @Test fun two_debits_that_could_both_be_the_bill_join_nothing() {
        countedTwice(bill("250.00"), "250.00"); sms(debit("250.00", acct = "6677"), at(14, 2))
        assertEquals(3, out().size)
        reread(); assertEquals("not clear which account paid", 3, out().size)
    }

    @Test fun a_debit_much_later_is_another_payment() {
        countedTwice(bill("250.00"), "250.00"); moveTo("payment instructions", at(13, 30))
        reread(); assertEquals(2, out().size)
    }

    @Test fun two_equal_bills_with_two_debits_from_one_account_are_two_spends() {
        twoAccounts()
        sms(bill("250.00"), at(14)); sms(debit("250.00", balance = "9250.00"), at(14, 1))
        sms(bill("250.00", to = "ZEDWATER"), at(14, 2)); sms(debit("250.00"), at(14, 3))
        for (step in listOf("live", "re-read")) {
            assertEquals("$step: ${out().map { it.merchant to it.type }}", listOf("PURCHASE", "PURCHASE"), out().map { it.type })
            assertEquals(step, setOf("FAB ·4455"), out().map { it.cardKey }.toSet())
            if (step == "live") reread()
        }
    }
}
