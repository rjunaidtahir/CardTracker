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

/** 3.0 task 12: an app you ticked and tied to a bank is read with that bank's rules, and joins the bank's SMS in either order. */
@RunWith(AndroidJUnit4::class)
class AppBankDbTest {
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

    private val cc = Pack28.rule("CBD", "t-cc", """Purchase of {CUR} {AMOUNT} on credit card {CARD} at {MERCHANT}\. Avl limit {ANYCUR} {AVAIL}""", "PURCHASE", "CREDIT")
    private val ccApp = Pack28.rule("CBD", "t-cc-app", """^\s*Card {CARD} spent {CUR} {AMOUNT} at {MERCHANT}\s*$""", "PURCHASE", "CREDIT")

    private val appBody = "Card 1234 spent AED 45.00 at SOME CAFE"
    private val smsBody = "Purchase of AED 45.00 on credit card XXXX1234 at SOME CAFE. Avl limit AED 955.00"
    private fun link() { Pack28.apply(listOf("crossSourceMerge"), listOf(cc, ccApp)); runBlocking { repo.addSender("Zed Pocket", "CBD") } }
    private fun app(t: Long) = runBlocking { repo.ingestSms("Zed Pocket", appBody, t, t, SmsSource.NOTIF) }
    private fun sms(t: Long) = runBlocking { repo.ingestSms("CBD", smsBody, t, t, SmsSource.LIVE) }

    @Test fun notification_then_sms() { link(); app(at(10)); sms(at(10, 1)); assertEquals(1, txns().size); assertEquals("CBD", txns().single().bank) }
    @Test fun sms_then_notification() { link(); sms(at(10)); app(at(10, 1)); assertEquals(1, txns().size); assertEquals("CBD", txns().single().bank) }
}
