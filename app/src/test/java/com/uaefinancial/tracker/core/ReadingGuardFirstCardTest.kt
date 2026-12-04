package com.uaefinancial.tracker.core

import com.uaefinancial.tracker.core.ReadingGuard.Line
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** 4 Dec 2026: a re-read that only adds the card number the old reading lacked was held for ever. Made-up values. */
class ReadingGuardFirstCardTest {
    private val old = Line("TXN", "PURCHASE", 2_500, "AED", 1_000, "CBD", "", "", "Shop One")
    private val now = old.copy(cardKey = "CBD ·4321", last4 = "4321")

    @Test fun aFirstCardNumberCanBeApplied() = assertEquals(listOf("" to "CBD ·4321"), ReadingGuard.keyChanges(listOf(old), listOf(now)))

    @Test fun moneyChangesAreStillHeld() {
        for (bad in listOf(now.copy(amountMinor = 1), now.copy(currency = "USD"), now.copy(type = "REFUND"), now.copy(bank = "ADCB"))) {
            assertNull(ReadingGuard.keyChanges(listOf(old), listOf(bad)))
        }
    }

    @Test fun aCardGoingAwayIsStillHeld() = assertNull(ReadingGuard.keyChanges(listOf(now), listOf(old)))
}
