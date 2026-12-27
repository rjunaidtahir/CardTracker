package com.uaefinancial.tracker.core

/** 3.0: a re-read of stored messages after new rules, which must be finished even when the app is closed half way. */
object Reread {
    fun needed(packVersion: Int, doneVersion: Int): Boolean = packVersion > doneVersion

    suspend fun <T> run(version: Int, markDone: (Int) -> Unit, reread: suspend () -> T): T {
        val result = reread()
        markDone(version)
        return result
    }
}
