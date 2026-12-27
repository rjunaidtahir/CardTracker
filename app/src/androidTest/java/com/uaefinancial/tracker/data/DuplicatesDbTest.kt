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

/** 3.0 task 13: duplicates saved before the merge existed are joined once, can be undone, and nothing unclear is touched. */
@RunWith(AndroidJUnit4::class)
class DuplicatesDbTest {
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

    private fun app(body: String, t: Long) = runBlocking { repo.ingestSms("CBD", body, t, t, SmsSource.NOTIF) }
    private fun sms(amount: String, t: Long) = runBlocking { repo.ingestSms("CBD", "Purchase of AED $amount on credit card XXXX1234 at SOME CAFE. Avl limit AED 955.00", t, t, SmsSource.LIVE) }
    private fun clean() = runBlocking { repo.mergeClearDuplicates() }

    /** The state an older version left: both messages saved as rows of their own. */
    private fun bothSaved(amount: String, t: Long) {
        app("Card 1234 spent AED $amount at SOME CAFE", t)
        val row = txns().last()
        // Kept out of the live twin check while the SMS comes in, then put back beside it.
        db.openHelper.writableDatabase.execSQL("UPDATE transactions SET amountMinor = 1 WHERE id = ${row.id}")
        sms(amount, t + 60_000)
        db.openHelper.writableDatabase.execSQL("UPDATE transactions SET amountMinor = ${row.amountMinor} WHERE id = ${row.id}")
    }

    @Test fun a_clear_pair_is_merged_once_and_undo_puts_it_back() {
        Pack28.apply(emptyList(), listOf(cc, ccApp))
        bothSaved("45.00", at(10))
        assertEquals(2, txns().size)
        assertEquals(1, clean())
        assertEquals(1, txns().size); assertEquals("only the copy left the total", 4_500L, total())
        assertEquals("the bank SMS stays", 95_500L, txns().single().availableLimitMinor)
        reread()
        assertEquals("a re-read does not bring it back", 1, txns().size); assertTrue(held().isEmpty())
        runBlocking { repo.undoDuplicateMerges() }
        assertEquals(2, txns().size); assertEquals(9_000L, total())
        assertEquals("never merged again after Undo", 0, clean())
        reread()
        assertEquals(2, txns().size)
    }

    @Test fun two_purchases_are_left_alone() {
        Pack28.apply(emptyList(), listOf(cc, ccApp))
        sms("45.00", at(10)); sms("45.00", at(10, 1))
        assertEquals(0, clean()); assertEquals(2, txns().size)
    }

    @Test fun more_than_two_minutes_apart_is_left_alone() {
        Pack28.apply(emptyList(), listOf(cc, ccApp))
        app("Card 1234 spent AED 45.00 at SOME CAFE", at(10)); sms("45.00", at(10, 15))
        assertEquals(0, clean()); assertEquals(2, txns().size)
    }
}
