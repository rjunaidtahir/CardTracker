package com.uaefinancial.tracker.learn

import com.uaefinancial.tracker.core.ReadingGuard
import com.uaefinancial.tracker.core.ReadingGuard.Line
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** 30 Nov 2026: a message first read with no known bank ("Other") that a rules update now attributes to a named bank. */
class ReadingGuardUnknownBankTest {
    private val old = Line("TXN", "PURCHASE", 5_000, "AED", 1_795_000_000_000, "Other", "Other ·1234", "1234", "Cafe")

    @Test fun otherBecomingANamedBankIsAKeyChange() {
        val now = old.copy(bank = "Deem", cardKey = "Deem ·1234")
        assertEquals(listOf("Other ·1234" to "Deem ·1234"), ReadingGuard.keyChanges(listOf(old), listOf(now)))
        assertTrue(ReadingGuard.allBanksUnknown(listOf(old)))
    }

    @Test fun aNamedBankChangingToAnotherIsStillHeld() {
        val named = old.copy(bank = "Wio", cardKey = "Wio ·1234")
        assertNull(ReadingGuard.keyChanges(listOf(named), listOf(named.copy(bank = "ADCB", cardKey = "ADCB ·1234"))))
        assertNull(ReadingGuard.keyChanges(listOf(named), listOf(old)))
        assertFalse(ReadingGuard.allBanksUnknown(listOf(named)))
    }

    @Test fun moneyStillMattersWhenTheBankIsNamed() {
        val now = old.copy(bank = "Deem", cardKey = "Deem ·1234")
        assertNull(ReadingGuard.keyChanges(listOf(old), listOf(now.copy(amountMinor = 4_000))))
        assertNull(ReadingGuard.keyChanges(listOf(old), listOf(now.copy(type = "REFUND"))))
        assertNull(ReadingGuard.keyChanges(listOf(old), emptyList()))
    }
}
