package com.uaefinancial.tracker.core

import com.uaefinancial.tracker.core.RulesFetch.Result
import com.uaefinancial.tracker.core.RulesFetch.Trigger
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class RulesFetchTest {
    private val min = 60_000L
    private val hour = 60 * min
    private val t0 = 1_800_000_000_000L

    // ------------------------------------------------------------ throttles (fake clock)
    @Test fun manual_always_checks() {
        assertTrue(RulesFetch.shouldCheck(Trigger.MANUAL, lastCheckMs = t0, nowMs = t0))
        assertTrue(RulesFetch.shouldCheck(Trigger.MANUAL, lastCheckMs = t0, nowMs = t0 + 1, lastAttemptMs = t0 + 1))
    }

    @Test fun never_checked_checks_for_every_trigger() {
        for (t in Trigger.values()) assertTrue(RulesFetch.shouldCheck(t, 0L, t0), t.name)
    }

    @Test fun open_and_unread_at_most_once_per_15_minutes() {
        for (t in listOf(Trigger.APP_OPEN, Trigger.UNREAD)) {
            assertFalse(RulesFetch.shouldCheck(t, t0, t0 + 1), t.name)
            assertFalse(RulesFetch.shouldCheck(t, t0, t0 + 14 * min + 59_999), t.name)
            assertTrue(RulesFetch.shouldCheck(t, t0, t0 + 15 * min), t.name)
        }
    }

    @Test fun unread_triggers_one_check_not_more_than_one_per_15_minutes() {
        // Unread messages every 30 seconds for an hour; every check succeeds.
        var lastCheck = 0L
        var lastAttempt = 0L
        val checks = mutableListOf<Long>()
        var now = t0
        while (now < t0 + hour) {
            if (RulesFetch.shouldCheck(Trigger.UNREAD, lastCheck, now, lastAttempt)) {
                lastAttempt = now
                checks += now
                lastCheck = now
            }
            now += 30_000
        }
        assertEquals(listOf(t0, t0 + 15 * min, t0 + 30 * min, t0 + 45 * min), checks)
    }

    @Test fun background_skips_only_right_after_a_check() {
        assertFalse(RulesFetch.shouldCheck(Trigger.BACKGROUND, t0, t0 + 10 * min))
        assertTrue(RulesFetch.shouldCheck(Trigger.BACKGROUND, t0, t0 + 15 * min))
        assertTrue(RulesFetch.shouldCheck(Trigger.BACKGROUND, t0, t0 + 6 * hour))
        // A failed attempt a moment ago does not stop the background job (WorkManager's backoff paces it).
        assertTrue(RulesFetch.shouldCheck(Trigger.BACKGROUND, t0, t0 + 6 * hour, lastAttemptMs = t0 + 6 * hour - 1000))
    }

    @Test fun failed_download_retries_at_the_next_trigger() {
        // Last good check 20 minutes ago, then an attempt that failed. A failure never counts as a check.
        assertFalse(RulesFetch.countsAsChecked(Result.FAILED))
        assertTrue(RulesFetch.countsAsChecked(Result.UP_TO_DATE))
        assertTrue(RulesFetch.countsAsChecked(Result.UPDATED))
        assertTrue(RulesFetch.countsAsChecked(Result.REFUSED))
        val lastCheck = t0
        val failedAt = t0 + 20 * min
        // The next trigger a few minutes later tries again (not 15 minutes later, not the next app start).
        assertTrue(RulesFetch.shouldCheck(Trigger.UNREAD, lastCheck, failedAt + 2 * min, failedAt))
        assertTrue(RulesFetch.shouldCheck(Trigger.APP_OPEN, lastCheck, failedAt + 2 * min, failedAt))
        // ...but not in the same minute, so a burst of unread messages on a bad connection is one attempt.
        assertFalse(RulesFetch.shouldCheck(Trigger.UNREAD, lastCheck, failedAt + 10_000, failedAt))
    }

    @Test fun clock_going_backwards_never_blocks() {
        assertTrue(RulesFetch.shouldCheck(Trigger.APP_OPEN, t0, t0 - hour))
        assertTrue(RulesFetch.shouldCheck(Trigger.UNREAD, t0, t0 - hour, lastAttemptMs = t0 + 1))
    }

    // ------------------------------------------------------------ versions
    @Test fun older_version_never_replaces_newer() {
        assertFalse(RulesFetch.shouldApply(newVersion = 55, currentVersion = 56, haveSavedPack = true))
        assertFalse(RulesFetch.shouldApply(newVersion = 55, currentVersion = 56, haveSavedPack = false))
        assertFalse(RulesFetch.shouldApply(newVersion = 56, currentVersion = 56, haveSavedPack = true))
        assertTrue(RulesFetch.shouldApply(newVersion = 56, currentVersion = 56, haveSavedPack = false))
        assertTrue(RulesFetch.shouldApply(newVersion = 57, currentVersion = 56, haveSavedPack = true))
        assertTrue(RulesFetch.shouldApply(newVersion = 1, currentVersion = 0, haveSavedPack = false))
    }

    @Test fun versions_behind() {
        assertEquals(38, RulesFetch.versionsBehind(18, 56))
        assertEquals(0, RulesFetch.versionsBehind(56, 56))
        assertEquals(0, RulesFetch.versionsBehind(57, 56))
        assertNull(RulesFetch.versionsBehind(18, 0))
    }

    @Test fun settled_round_trip() {
        val s = RulesFetch.Settled(9, Result.REFUSED, 0, "MEUCIQ+/abc==")
        assertEquals(s, RulesFetch.Settled.decode(s.encode()))
        val u = RulesFetch.Settled(9, Result.UP_TO_DATE, 56, "sig")
        assertEquals(u, RulesFetch.Settled.decode(u.encode()))
        assertNull(RulesFetch.Settled.decode(null))
        assertNull(RulesFetch.Settled.decode(""))
        assertNull(RulesFetch.Settled.decode("9|X|1|sig"))
        assertNull(RulesFetch.Settled.decode("9|U|1|"))
    }

    // ------------------------------------------------------------ one check, with a fake server
    private class Fake(
        var sig: String? = "SIG-57",
        var pack: ByteArray? = "pack57".encodeToByteArray(),
        var signedBy: String = "SIG-57",
        var version: Int? = 57,
    ) {
        var sigFetches = 0
        var packFetches = 0
        /** What the caller would save and put to work (only on UPDATED). */
        val applied = mutableListOf<Int>()

        fun run(current: Int, havePack: Boolean, savedSig: String?, settled: RulesFetch.Settled? = null, engine: Int = 9): RulesFetch.Outcome {
            val o = RulesFetch.check(
                currentVersion = current, haveSavedPack = havePack, savedSig = savedSig, settled = settled, engine = engine,
                fetchSig = { sigFetches++; sig },
                fetchPack = { packFetches++; pack },
                verify = { _, s -> s == signedBy },
                // The real validator refuses a version older than the one in use.
                validate = { _ -> version?.takeIf { it >= current } },
            )
            if (o.result == Result.UPDATED) applied += o.liveVersion!!
            return o
        }
    }

    @Test fun latest_phone_fetches_only_the_small_signature() {
        val f = Fake()
        val o = f.run(current = 57, havePack = true, savedSig = "SIG-57\n")
        assertEquals(Result.UP_TO_DATE, o.result)
        assertEquals(57, o.liveVersion)
        assertEquals(1, f.sigFetches)
        assertEquals(0, f.packFetches)
        assertTrue(f.applied.isEmpty())
    }

    @Test fun new_signature_downloads_verifies_and_applies() {
        val f = Fake()
        val o = f.run(current = 56, havePack = true, savedSig = "SIG-56")
        assertEquals(Result.UPDATED, o.result)
        assertEquals(57, o.liveVersion)
        assertEquals(listOf(57), f.applied)
        assertEquals(1, f.packFetches)
    }

    @Test fun no_saved_pack_always_downloads() {
        val f = Fake()
        assertEquals(Result.UPDATED, f.run(current = 0, havePack = false, savedSig = null).result)
        assertEquals(listOf(57), f.applied)
    }

    @Test fun unsigned_or_wrongly_signed_pack_is_refused_and_not_remembered() {
        val f = Fake(signedBy = "SOMEONE-ELSE")
        val o = f.run(current = 56, havePack = true, savedSig = "SIG-56")
        assertEquals(Result.REFUSED, o.result)
        assertNull(o.settled) // downloaded again next time (a half-published pair settles by itself)
        assertTrue(f.applied.isEmpty())
    }

    @Test fun older_pack_is_refused_and_not_downloaded_again_on_this_engine() {
        val f = Fake(sig = "SIG-50", signedBy = "SIG-50", version = 50)
        val o = f.run(current = 56, havePack = true, savedSig = "SIG-56")
        assertEquals(Result.REFUSED, o.result)
        assertTrue(f.applied.isEmpty())
        val settled = o.settled!!
        val again = f.run(current = 56, havePack = true, savedSig = "SIG-56", settled = settled)
        assertEquals(Result.REFUSED, again.result)
        assertEquals(1, f.packFetches)
        // A newer engine judges the same file again.
        f.run(current = 56, havePack = true, savedSig = "SIG-56", settled = settled, engine = 10)
        assertEquals(2, f.packFetches)
    }

    @Test fun same_version_resigned_is_settled_without_applying() {
        val f = Fake(sig = "SIG-57b", signedBy = "SIG-57b", version = 57)
        val o = f.run(current = 57, havePack = true, savedSig = "SIG-57")
        assertEquals(Result.UP_TO_DATE, o.result)
        assertTrue(f.applied.isEmpty())
        f.run(current = 57, havePack = true, savedSig = "SIG-57", settled = o.settled)
        assertEquals(1, f.packFetches)
    }

    @Test fun network_failures_are_failed_not_checked() {
        assertEquals(Result.FAILED, Fake(sig = null).run(56, true, "SIG-56").result)
        assertEquals(Result.FAILED, Fake(sig = "  ").run(56, true, "SIG-56").result)
        val noPack = Fake(pack = null)
        assertEquals(Result.FAILED, noPack.run(56, true, "SIG-56").result)
        assertTrue(noPack.applied.isEmpty())
    }
}
