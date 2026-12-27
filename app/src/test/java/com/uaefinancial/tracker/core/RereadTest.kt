package com.uaefinancial.tracker.core

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 3.0 task 4: a re-read that did not finish is done again at the next start. */
class RereadTest {
    @Test fun finished_reread_is_marked() = runBlocking {
        var done = 0
        assertEquals("report", Reread.run(97, { done = it }) { assertEquals(0, done); "report" })
        assertEquals(97, done)
    }

    @Test fun interrupted_reread_is_not_marked() = runBlocking {
        var done = 96
        runCatching { Reread.run<Unit>(97, { done = it }) { error("closed half way") } }
        assertEquals(96, done)
        assertTrue(Reread.needed(packVersion = 97, doneVersion = done))
    }

    @Test fun nothing_to_do_when_up_to_date() {
        assertFalse(Reread.needed(97, 97))
        assertFalse(Reread.needed(0, 0))
    }
}
