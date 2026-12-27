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

    /**
     * The pairs that are certainly one purchase: one SMS and one notification of the same bank, card, amount, currency and type,
     * within [WINDOW_MS], where each fits no other row at all. A third row that could fit means nothing is joined.
     */
    fun clearPairs(items: List<Item>): List<Match> =
        items.filter { it.cardKey != null }
            .groupBy { listOf(it.bank.trim().lowercase(), it.cardKey, it.amountMinor, it.currency, it.type) }
            .values.flatMap { same ->
                fun fits(a: Item) = same.filter { it.isNotification != a.isNotification && kotlin.math.abs(it.receivedAt - a.receivedAt) <= WINDOW_MS }
                same.filter { !it.isNotification }.mapNotNull { sms ->
                    val note = fits(sms).singleOrNull() ?: return@mapNotNull null
                    if (sms.free && note.free && fits(note).singleOrNull() == sms) Match(keep = sms.id, drop = note.id) else null
                }
            }
}
