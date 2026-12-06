package com.uaefinancial.tracker.core

/**
 * 2.9.1: when and how a phone looks for a newer signed rules file (owner ruling, 6 Dec 20-15). Plain Kotlin, no network,
 * no clock: the Android side passes the times in and does the downloading, so every decision here is tested with a fake clock.
 *
 * - BACKGROUND: a WorkManager job about every 6 hours, only on a connection. The 6 hours are WorkManager's; here the job is
 *   only skipped when a check reached the server less than 15 minutes ago (the app was just opened).
 * - APP_OPEN and UNREAD (a message could not be read): at most once per 15 minutes after the last check that reached the
 *   server. A failed attempt is not a check, so the next trigger tries again (no sooner than 1 minute after the failed
 *   attempt, so a Sync full of unread messages on a bad connection does not start a download per message).
 * - MANUAL ("Check for new rules now"): always, through the same path.
 *
 * Small check first: only pack.sig (about 100 bytes) is fetched. The big pack.json is fetched only when that signature is
 * not the one of the rules already in use (or of a file already judged on this engine). A downloaded file is accepted only
 * when its signature verifies and the full validator accepts it, and never when its version is older than the rules in use.
 */
object RulesFetch {
    enum class Trigger { BACKGROUND, APP_OPEN, UNREAD, MANUAL }

    /** UP_TO_DATE / UPDATED / REFUSED reached the server (counts as a check). FAILED did not (network, size, crash). */
    enum class Result { UP_TO_DATE, UPDATED, REFUSED, FAILED }

    const val MINUTE_MS = 60_000L
    const val FOREGROUND_GAP_MS = 15 * MINUTE_MS
    const val BACKGROUND_PERIOD_HOURS = 6L
    const val FAILED_RETRY_GAP_MS = MINUTE_MS

    /**
     * Whether [trigger] should look for new rules now. [lastCheckMs] is the last check that reached the server (0 = never),
     * [lastAttemptMs] the last attempt whatever its result (0 = never). A clock that went backwards never blocks a check.
     */
    fun shouldCheck(trigger: Trigger, lastCheckMs: Long, nowMs: Long, lastAttemptMs: Long = 0L): Boolean {
        if (trigger == Trigger.MANUAL) return true
        val sinceCheck = nowMs - lastCheckMs
        if (lastCheckMs > 0 && sinceCheck in 0 until FOREGROUND_GAP_MS) return false
        if (trigger == Trigger.BACKGROUND) return true
        val sinceAttempt = nowMs - lastAttemptMs
        return !(lastAttemptMs > 0 && lastAttemptMs > lastCheckMs && sinceAttempt in 0 until FAILED_RETRY_GAP_MS)
    }

    /** Only a result that reached the server moves "last checked"; a failure is tried again at the next trigger. */
    fun countsAsChecked(r: Result): Boolean = r != Result.FAILED

    /** A verified, validated file replaces the rules in use only when newer, or the same version when none is saved. */
    fun shouldApply(newVersion: Int, currentVersion: Int, haveSavedPack: Boolean): Boolean =
        newVersion > currentVersion || (newVersion == currentVersion && !haveSavedPack)

    /** How many versions the phone is behind the live file; null when the live version is not known. */
    fun versionsBehind(phoneVersion: Int, liveVersion: Int): Int? =
        if (liveVersion <= 0) null else maxOf(0, liveVersion - phoneVersion)

    /**
     * A remote signature already judged on this engine, so its pack.json need not be downloaded again: either it was a
     * verified file of the version in use (UP_TO_DATE) or a verified file the validator refused (REFUSED, e.g. older).
     * A newer engine judges again. Stored as one line "engine|U or R|liveVersion|signature".
     */
    data class Settled(val engine: Int, val result: Result, val liveVersion: Int, val sig: String) {
        fun encode(): String = "$engine|${if (result == Result.REFUSED) "R" else "U"}|$liveVersion|$sig"

        companion object {
            fun decode(s: String?): Settled? {
                val p = s?.split("|", limit = 4) ?: return null
                if (p.size != 4) return null
                val engine = p[0].toIntOrNull() ?: return null
                val result = when (p[1]) { "U" -> Result.UP_TO_DATE; "R" -> Result.REFUSED; else -> return null }
                val live = p[2].toIntOrNull() ?: return null
                if (p[3].isBlank()) return null
                return Settled(engine, result, live, p[3])
            }
        }
    }

    /** [liveVersion]: the live file's version when this check learned it, else null. [settled]: new value to remember, if any. */
    data class Outcome(val result: Result, val liveVersion: Int? = null, val settled: Settled? = null)

    /**
     * One check. The lambdas do the I/O: [fetchSig] / [fetchPack] return null on any network failure; [verify] checks the
     * developer's signature; [validate] runs the full rules-file validator against the version in use and returns the
     * file's version, or null when refused (older, malformed, needs a newer engine...). UPDATED means: the file just
     * downloaded (whose signature verified and which the validator accepted) is newer, and the caller must now save it and put
     * it to work; if that fails the caller reports FAILED. An exception from any lambda is the caller's to turn into FAILED.
     */
    fun check(
        currentVersion: Int,
        haveSavedPack: Boolean,
        savedSig: String?,
        settled: Settled?,
        engine: Int,
        fetchSig: () -> String?,
        fetchPack: () -> ByteArray?,
        verify: (ByteArray, String) -> Boolean,
        validate: (ByteArray) -> Int?,
    ): Outcome {
        val sig = fetchSig()?.trim()?.takeIf { it.isNotEmpty() } ?: return Outcome(Result.FAILED)
        // The file in use is the live one: nothing to download.
        if (haveSavedPack && currentVersion > 0 && savedSig?.trim() == sig) return Outcome(Result.UP_TO_DATE, currentVersion)
        if (settled != null && settled.engine == engine && settled.sig == sig) {
            return Outcome(settled.result, settled.liveVersion.takeIf { it > 0 })
        }
        val data = fetchPack() ?: return Outcome(Result.FAILED)
        // A signature that does not match (a half-published pair, or a tampered file) changes nothing and is not remembered,
        // so the next check downloads again.
        if (!verify(data, sig)) return Outcome(Result.REFUSED)
        val version = validate(data) ?: return Outcome(Result.REFUSED, settled = Settled(engine, Result.REFUSED, 0, sig))
        if (!shouldApply(version, currentVersion, haveSavedPack)) {
            // Same version as in use (an older one is refused by the validator; this keeps the rule even if it were not).
            val r = if (version >= currentVersion) Result.UP_TO_DATE else Result.REFUSED
            return Outcome(r, version, Settled(engine, r, version, sig))
        }
        return Outcome(Result.UPDATED, version)
    }
}
