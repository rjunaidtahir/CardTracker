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
 * 2.9: the Needs-review list is rebuilt on every re-read (a card the new pass does not hold again is removed), and the rules file
 * can say what to do with a held re-read (`ext.readingPolicy.heldPolicy`): apply the new reading or keep yours, never for a money field.
 * The "new reading" is simulated by changing the stored text, as in KeyChangeDbTest.
 */
@RunWith(AndroidJUnit4::class)
class HeldCardsDbTest {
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

    private fun at(d: Int, h: Int = 12): Long = LocalDateTime.of(2025, 1, d, h, 0).toInstant(ZoneOffset.UTC).toEpochMilli()
    private fun debit(acct: String, amount: String, day: Int) =
        "An amount of AED $amount has been debited from your FAB account XXXX$acct on $day/01/25 .Your Available Balance is AED 28186.08"
    private fun ingest(body: String, t: Long) = runBlocking { repo.ingestSms("FAB", body, t, t, "SMS") }
    private fun txns() = runBlocking { db.dao().txnsListBetween(0L, Long.MAX_VALUE) }.sortedBy { it.id }
    private fun held() = runBlocking { db.dao().heldReadingsNow() }
    private fun setBody(id: Long, body: String) = db.openHelper.writableDatabase.execSQL("UPDATE sms SET body = ? WHERE id = ?", arrayOf(body, id))
    private fun reread() = runBlocking { repo.reparseAll() }
    private fun money() = txns().map { listOf(it.amountMinor, it.currency, it.type, it.bank) }.sortedBy { it.toString() }

    private fun story(newAcct: String = "7777", newAmount: String = "3865.95"): Long {
        assertEquals(IngestOutcome.TRANSACTION, ingest(debit("8001", "3865.95", 24), at(24)))
        assertEquals(IngestOutcome.TRANSACTION, ingest(debit("8001", "120.00", 25), at(25)))
        val first = runBlocking { db.dao().allSms() }.minByOrNull { it.id }!!.id
        setBody(first, debit(newAcct, newAmount, 24))
        return first
    }

    private val applyFab = "\"readingPolicy\":{\"heldPolicy\":[{\"bank\":\"FAB\",\"changes\":[\"card-or-account\",\"card-digits\"],\"action\":\"apply\"}]}"
    private val keepFab = "\"readingPolicy\":{\"heldPolicy\":[{\"bank\":\"FAB\",\"changes\":[\"card-or-account\",\"card-digits\"],\"action\":\"keep\"}]}"
    private val applyAll = "\"readingPolicy\":{\"heldPolicy\":[{\"bank\":\"*\",\"changes\":[\"card-or-account\",\"card-digits\",\"merchant\",\"date-and-time\",\"bank\"],\"action\":\"apply\"}]}"

    /** The 2.8 story: the card was held while the rules file did not apply key changes; a later rules file applies them. The old card must go. */
    @Test fun a_card_held_earlier_goes_away_when_the_rules_file_later_applies_the_change() {
        Pack28.apply(emptyList())
        story()
        reread()
        assertEquals("held under 2.8 without the lever", 1, held().size)
        Pack28.apply(listOf("keyChange"), more = "\"readingPolicy\":{\"applyKeyChangeFor\":[\"FAB\"]}")
        val moneyBefore = money()
        reread()
        assertTrue("the stale card is gone", held().isEmpty())
        assertEquals(moneyBefore, money())
    }

    @Test fun a_card_whose_message_now_reads_as_before_is_removed() {
        Pack28.apply(emptyList())
        val first = story()
        reread()
        assertEquals(1, held().size)
        setBody(first, debit("8001", "3865.95", 24))   // the reader now gives the old reading again
        reread()
        assertTrue(held().isEmpty())
    }

    @Test fun held_policy_apply_takes_the_new_key_and_leaves_no_card() {
        Pack28.apply(listOf("heldPolicy", "keyChange"), more = applyFab)
        story()
        val moneyBefore = money()
        reread()
        assertTrue(held().isEmpty())
        assertEquals(moneyBefore, money())
        assertEquals(2, txns().count { it.cardKey == "FAB ·7777" })
    }

    @Test fun held_policy_keep_keeps_your_reading_and_leaves_no_card() {
        Pack28.apply(listOf("heldPolicy"), more = keepFab)
        story()
        reread()
        assertTrue(held().isEmpty())
        assertEquals("your reading is kept", 2, txns().count { it.cardKey == "FAB ·8001" })
    }

    @Test fun held_policy_never_covers_a_money_change() {
        Pack28.apply(listOf("heldPolicy", "keyChange"), more = applyAll)
        story(newAcct = "7777", newAmount = "1.00")   // card and amount both differ
        val before = money()
        reread()
        assertEquals("amount change is held", 1, held().size)
        assertEquals(before, money())
    }

    @Test fun without_the_lever_a_held_policy_does_nothing() {
        Pack28.apply(emptyList(), more = applyFab)
        story()
        reread()
        assertEquals(1, held().size)
    }
}
