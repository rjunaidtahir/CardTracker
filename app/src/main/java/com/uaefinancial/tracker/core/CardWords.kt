package com.uaefinancial.tracker.core

/** The small words on a card's face. */
object CardWords {
    /** "3 spends, 3 refunds": a refund is not a spend, and a total of 0 must be easy to understand. */
    fun counts(spends: Int, refunds: Int): String {
        val s = if (spends == 1) "1 spend" else "$spends spends"
        val r = if (refunds == 1) "1 refund" else "$refunds refunds"
        return if (refunds == 0) s else if (spends == 0) r else "$s, $r"
    }

    /** The switch says what a tap does. */
    fun switchWord(counted: Boolean): String = if (counted) "Exclude" else "Include"

    /** "Spent, this month", "Spent, December 2026". */
    fun spentIn(period: String): String =
        "Spent, " + if (period.startsWith("This ") || period.startsWith("Last ")) period.replaceFirstChar { it.lowercase() } else period
}
