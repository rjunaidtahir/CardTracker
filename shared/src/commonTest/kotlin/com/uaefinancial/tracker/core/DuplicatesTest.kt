package com.uaefinancial.tracker.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** 3.0 task 13: which saved rows are certainly one purchase counted twice. */
class DuplicatesTest {
    private fun row(id: Long, min: Double, notif: Boolean, amount: Long = 4500, card: String? = "CBD ·1234", bank: String = "CBD", cur: String = "AED", type: String = "PURCHASE", free: Boolean = true) =
        Duplicates.Item(id, bank, card, amount, cur, type, (min * 60_000).toLong(), notif, free)

    @Test fun one_sms_and_one_notification_are_a_clear_pair() =
        assertEquals(listOf(Duplicates.Match(keep = 1, drop = 2)), Duplicates.clearPairs(listOf(row(1, 0.0, false), row(2, 1.5, true))))

    @Test fun anything_else_is_not() {
        val a = row(1, 0.0, false)
        for (b in listOf(
            row(2, 1.0, false), row(2, 2.5, true), row(2, 1.0, true, amount = 4501), row(2, 1.0, true, card = "CBD ·9999"),
            row(2, 1.0, true, card = null), row(2, 1.0, true, bank = "FAB"), row(2, 1.0, true, cur = "USD"),
            row(2, 1.0, true, type = "REFUND"), row(2, 1.0, true, free = false),
        )) assertTrue(Duplicates.clearPairs(listOf(a, b)).isEmpty(), "$b")
    }

    @Test fun three_that_could_fit_are_never_guessed() {
        assertTrue(Duplicates.clearPairs(listOf(row(1, 0.0, false), row(2, 1.0, true), row(3, 1.5, true))).isEmpty())
        assertTrue(Duplicates.clearPairs(listOf(row(1, 0.0, false), row(2, 1.0, true), row(3, 2.0, false))).isEmpty())
    }
}
