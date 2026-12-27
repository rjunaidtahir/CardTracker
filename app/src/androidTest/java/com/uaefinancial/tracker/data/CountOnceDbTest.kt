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

/** 3.0 task 9: one purchase is counted once, two purchases twice. */
@RunWith(AndroidJUnit4::class)
class CountOnceDbTest {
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

    private fun app(body: String, t: Long, sent: Long) = runBlocking { repo.ingestSms("CBD", body, t, sent, SmsSource.NOTIF) }

    @Test fun an_updated_notification_is_one_entry() {
        Pack28.apply(emptyList(), listOf(cc, ccApp))
        assertEquals(IngestOutcome.TRANSACTION, app("Card 1234 spent AED 45.00 at SOME CAFE", at(10), at(10)))
        // The bank app rewrites the same notification: same event time, slightly different words.
        assertEquals(IngestOutcome.DUPLICATE, app("Card 1234 spent AED 45.00 at SOME CAFE DUBAI", at(10, 0, 20), at(10)))
        assertEquals(1, txns().size)
    }

    @Test fun two_purchases_at_different_times_are_two() {
        Pack28.apply(emptyList(), listOf(cc, ccApp))
        app("Card 1234 spent AED 45.00 at SOME CAFE", at(10), at(10))
        app("Card 1234 spent AED 45.00 at SOME CAFE", at(10, 1), at(10, 1))
        assertEquals(2, txns().size)
    }

    @Test fun a_different_amount_in_the_same_notification_is_kept() {
        Pack28.apply(emptyList(), listOf(cc, ccApp))
        app("Card 1234 spent AED 45.00 at SOME CAFE", at(10), at(10))
        app("Card 1234 spent AED 54.00 at SOME CAFE", at(10, 1), at(10))
        assertEquals(listOf(4_500L, 5_400L), txns().map { it.amountMinor }.sorted())
    }
}
