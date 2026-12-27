package com.uaefinancial.tracker.core

/** 3.0: purchases saved twice by an older version, once from the bank's SMS and once from its app's notification. */
object Duplicates {
    /** [free]: not edited by you and not already joined with another message. */
    data class Item(
        val id: Long, val bank: String, val cardKey: String?, val amountMinor: Long, val currency: String, val type: String,
        val receivedAt: Long, val isNotification: Boolean, val free: Boolean,
    )
    data class Match(val keep: Long, val drop: Long)

    const val WINDOW_MS = 2 * 60 * 1000L

    fun clearPairs(items: List<Item>): List<Match> = emptyList()
}
