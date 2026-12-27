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
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.time.LocalDateTime
import java.time.ZoneOffset

/** 3.0 task 5: one account printed two ways ("789" and "6XXX789") is one account; two that could fit are never joined. */
@RunWith(AndroidJUnit4::class)
class AccountAliasDbTest {
    private lateinit var db: AppDatabase
    private lateinit var repo: Repository
    private lateinit var prefs: Prefs

    @Before fun setUp() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(ctx, AppDatabase::class.java).allowMainThreadQueries().build()
        prefs = Prefs(ctx)
        prefs.duplicateMerges = emptySet()
        repo = Repository(db, prefs)
        SmsParser.setHomeCurrency("AED")
        SmsParser.setMonthFirstDates(false)
    }

    @After fun tearDown() { prefs.duplicateMerges = emptySet(); SmsParser.setCustomSenders(emptyMap()); Pack28.reset(); db.close() }

    private fun at(h: Int, min: Int = 0, sec: Int = 0): Long = LocalDateTime.of(2026, 11, 20, h, min, sec).toInstant(ZoneOffset.UTC).toEpochMilli()
    private fun txns() = runBlocking { db.dao().txnsListBetween(0L, Long.MAX_VALUE) }.sortedBy { it.id }
    private fun cards() = runBlocking { db.dao().allCards() }
    private fun allSms() = runBlocking { db.dao().allSms() }.sortedBy { it.id }
    private fun held() = runBlocking { db.dao().heldReadingsNow() }
    private fun reread() = runBlocking { repo.reparseAll() }
    private fun total() = txns().sumOf { it.amountMinor }

    private val acct = Pack28.rule("CBD", "a-acct", """Quill debit of {CUR} {AMOUNT} at {MERCHANT}\. Acct {ACCT}\.""", "PURCHASE", "ACCOUNT")
    private fun sms(n: Int, acctText: String) = runBlocking { repo.ingestSms("CBD", "Quill debit of AED $n.00 at SOME SHOP. Acct $acctText.", at(9 + n), at(9 + n), SmsSource.LIVE) }

    @Test fun the_masked_form_joins_the_account_already_known() {
        Pack28.apply(listOf("acctToken"), listOf(acct))
        sms(1, "789"); sms(2, "6XXX789")
        assertEquals(2, txns().size)
        assertEquals(1, cards().size)
        assertEquals(1, txns().map { it.cardKey }.distinct().size)
        reread()
        assertEquals("a re-read keeps it", 1, cards().size)
        assertTrue(held().isEmpty())
    }

    @Test fun two_possible_accounts_are_never_joined() {
        Pack28.apply(listOf("acctToken"), listOf(acct))
        sms(1, "6XXX789"); sms(2, "5XXX789"); sms(3, "789")
        assertEquals(3, cards().size)
    }
}
