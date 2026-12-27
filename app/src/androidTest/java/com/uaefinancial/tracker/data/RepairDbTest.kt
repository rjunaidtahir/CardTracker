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

/**
 * 3.0 task 9: a signed rules entry marked `repair` may remove or correct a wrong saved entry you never touched. Anything you
 * edited is only ever held for you, and without the mark nothing is removed (as in 2.9.1).
 */
@RunWith(AndroidJUnit4::class)
class RepairDbTest {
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

    private val body = "Zorbit points of AED 45.00 credited as spend at SOME SHOP. Card XXXX1234."
    private val wrong = Pack28.rule("CBD", "r-wrong", """Zorbit points of {CUR} {AMOUNT} credited as spend at {MERCHANT}\. Card {CARD}\.""", "PURCHASE", "CREDIT")
    private fun ignore(repair: Boolean) =
        "\"ignore\":[{\"label\":\"Zorbit points\",\"pattern\":\"Zorbit points of\",\"bank\":\"CBD\"" + (if (repair) ",\"repair\":true" else "") + "}]"
    private fun save() {
        Pack28.apply(emptyList(), listOf(wrong))
        assertEquals(IngestOutcome.TRANSACTION, runBlocking { repo.ingestSms("CBD", body, at(10), at(10), SmsSource.LIVE) })
    }

    @Test fun an_untouched_wrong_entry_is_removed() {
        save()
        Pack28.apply(emptyList(), emptyList(), more = ignore(repair = true)); reread()
        assertTrue(txns().isEmpty()); assertTrue(held().isEmpty())
        assertEquals(SmsStatus.IGNORED, allSms().single().status)
    }

    @Test fun without_the_mark_it_stays() {
        save()
        Pack28.apply(emptyList(), emptyList(), more = ignore(repair = false)); reread()
        assertEquals(1, txns().size)
    }

    @Test fun an_entry_you_edited_is_held() {
        save()
        runBlocking { db.dao().setTxnCategory(txns().single().id, 3L) }
        Pack28.apply(emptyList(), emptyList(), more = ignore(repair = true)); reread()
        assertEquals(1, txns().size); assertEquals(1, held().size)
    }

    @Test fun a_repair_rule_corrects_the_amount_of_an_untouched_entry_only() {
        val b = "Quill card XXXX1234 used at SOME SHOP. Was AED 90.00 now AED 45.00."
        val first = Pack28.rule("CBD", "r-first", """Quill card {CARD} used at {MERCHANT}\. Was {CUR} {AMOUNT} now""", "PURCHASE", "CREDIT")
        fun fixed(repair: Boolean) = Pack28.rule("CBD", "r-fixed", """Quill card {CARD} used at {MERCHANT}\. Was [A-Z]{3} [\d.]+ now {CUR} {AMOUNT}\.""", "PURCHASE", "CREDIT", if (repair) ",\"repair\":true" else "")
        Pack28.apply(emptyList(), listOf(first))
        runBlocking { repo.ingestSms("CBD", b, at(10), at(10), SmsSource.LIVE) }
        assertEquals(9_000L, total())
        Pack28.apply(emptyList(), listOf(fixed(false))); reread()
        assertEquals("held as today", 9_000L, total()); assertEquals(1, held().size)
        Pack28.apply(emptyList(), listOf(fixed(true))); reread()
        assertEquals(4_500L, total()); assertTrue(held().isEmpty())
    }
}
