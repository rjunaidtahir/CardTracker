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
 * FAB sends two messages for one card payment, about a minute apart: one says what it paid and names no account, the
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

    /** The payment was filed on the only account known at the time (6677); its debit names another (4455) and is a second entry. */
    private fun countedTwice() {
        repo.whichAccountPrompt = false
        sms(salary("6677"), at(6)); sms(cardPayment("700.00"), at(8)); sms(debit("700.00"), at(14, 1))
        repo.whichAccountPrompt = true
        val id = allSms().single { it.body.contains("payment instructions") }.id
        db.openHelper.writableDatabase.execSQL("UPDATE sms SET receivedAt = ? WHERE id = ?", arrayOf<Any>(at(14), id))
        assertEquals("two entries before", listOf("FAB ·4455", "FAB ·6677"), out().map { it.cardKey }.sortedBy { it })
    }
    private fun payment() = out().first { it.merchant != "Outward remittance" }

    @Test fun a_payment_counted_twice_becomes_one_entry_on_the_account_its_debit_names() {
        countedTwice()
        reread(); assertOne("re-read", "TRANSFER_OUT", 70_000L)
        assertEquals("Home says how many were joined", 1, repo.twinNotice.value)
        reread(); assertOne("second re-read", "TRANSFER_OUT", 70_000L)
        assertEquals("said once", 1, repo.twinNotice.value)
    }

    @Test fun your_category_stays_on_the_joined_entry() {
        countedTwice()
        val key = allSms().single { it.id == payment().smsId }.dedupKey
        runBlocking { db.dao().upsertOverrides(listOf(TxnOverrideEntity(dedupKey = key, categoryId = CategoryRules.FAMILY))) }
        reread(); assertOne("re-read", "TRANSFER_OUT", 70_000L)
        assertEquals(CategoryRules.FAMILY, out().single().categoryId)
        assertTrue(out().single().categoryUserSet)
    }

    // ---- never guessed

    @Test fun an_account_you_confirmed_yourself_is_not_changed() {
        countedTwice()
        runBlocking { repo.keepCurrentReading(payment().smsId!!) }
        reread()
        assertEquals("your own reading stays", "FAB ·6677", payment().cardKey)
        assertEquals(2, out().size)
    }

    @Test fun two_debits_on_two_accounts_join_nothing_as_certain() {
        countedTwice(); sms(debit("700.00", acct = "6677"), at(14, 2))
        val before = out().map { it.cardKey }.toSet()
        reread()
        assertEquals("both debits are still there", before, out().map { it.cardKey }.toSet())
        assertEquals(0, repo.twinNotice.value)
    }

    @Test fun a_bill_has_no_second_message_so_a_debit_of_the_same_amount_stays_its_own_entry() {
        repo.whichAccountPrompt = false
        sms(salary("4455"), at(6)); sms(bill("250.00"), at(14)); sms(debit("250.00"), at(14, 1))
        repo.whichAccountPrompt = true
        for (step in listOf("live", "re-read", "second re-read")) {
            if (step != "live") reread()
            assertEquals(step, setOf("PURCHASE" to 25_000L, "TRANSFER_OUT" to 25_000L), out().map { it.type to it.amountMinor }.toSet())
            assertEquals("$step: both on the account they had", listOf("FAB ·4455", "FAB ·4455"), out().map { it.cardKey })
            assertTrue(step, held().isEmpty())
        }
    }
}
