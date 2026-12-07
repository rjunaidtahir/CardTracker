package com.uaefinancial.tracker.data

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.uaefinancial.tracker.learn.Learning
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** 2.9: a card that is still held after a newer rules file is reported again, once per rules version, at most MAX_RESENDS times. */
@RunWith(AndroidJUnit4::class)
class HeldResendTest {
    private lateinit var ctx: Context
    private lateinit var prefs: Prefs
    private val body = "Your credit card XX1234 was used for AED 10.00 at A SHOP on 03/11/2026. Available limit AED 5,000.00"
    private val us = '\u001F'

    @Before fun setUp() {
        ctx = ApplicationProvider.getApplicationContext()
        prefs = Prefs(ctx)
        prefs.shareConsent = Learning.ON
        prefs.shapeQueue = emptyList(); prefs.sentShapeHashes = emptyList(); prefs.resendState = emptyList()
        prefs.packVersion = 50
    }

    private fun queue() = Learning.queue(ctx, prefs, "ADCBAlert", "ADCB", body, "held:card-or-account")

    /** What the sender worker does after a successful post: the queued hashes become "sent". */
    private fun send(): List<String> {
        // The app's own startup queues a daily event:health row at the same moment; this test is about held rows only.
        val all = prefs.shapeQueue
        val q = all.filterNot { it.split(us).getOrElse(3) { "" }.startsWith("event:") }
        prefs.sentShapeHashes = prefs.sentShapeHashes + all.map { it.substringBefore(us) }
        prefs.shapeQueue = emptyList()
        return q
    }

    /** One row expected; on failure show the kinds of the rows (kind column only, no message text). */
    private fun List<String>.one(): String {
        assertEquals("queued kinds: " + joinToString(" || ") { it.split(us).getOrElse(3) { "?" }.take(120) }, 1, size)
        return first()
    }

    @Test fun a_held_card_is_reported_again_for_each_new_rules_version_up_to_the_cap() {
        assertTrue(queue())
        val first = send().one()
        assertTrue(first, first.contains("held:card-or-account") && !first.contains("again="))
        assertFalse("same rules version: nothing new", queue())
        for ((i, pv) in listOf(51, 52, 53).withIndex()) {
            prefs.packVersion = pv
            assertTrue("resend ${i + 1} at pack $pv", queue())
            val row = send().one()
            assertTrue(row, row.contains("again=${i + 1}") && row.contains("held:card-or-account"))
            assertFalse("only once per rules version", queue())
        }
        prefs.packVersion = 54
        assertFalse("capped at ${Learning.MAX_RESENDS} resends", queue())
        assertEquals(emptyList<String>(), prefs.shapeQueue.filterNot { it.split(us).getOrElse(3) { "" }.startsWith("event:") })
    }

    @Test fun without_sharing_nothing_is_queued() {
        prefs.shareConsent = 0
        assertFalse(queue())
    }
}
