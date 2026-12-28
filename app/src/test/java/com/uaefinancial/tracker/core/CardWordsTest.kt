package com.uaefinancial.tracker.core

import org.junit.Assert.assertEquals
import org.junit.Test

class CardWordsTest {
    @Test fun refunds_are_counted_apart_from_spends() {
        assertEquals("3 spends, 3 refunds", CardWords.counts(3, 3))
        assertEquals("1 spend, 1 refund", CardWords.counts(1, 1))
        assertEquals("0 spends", CardWords.counts(0, 0))
        assertEquals("2 refunds", CardWords.counts(0, 2))
    }

    @Test fun the_switch_says_what_a_tap_does() {
        assertEquals("Exclude", CardWords.switchWord(counted = true))
        assertEquals("Include", CardWords.switchWord(counted = false))
    }

    @Test fun the_period_reads_as_part_of_the_line() {
        assertEquals("Spent, this month", CardWords.spentIn("This month"))
        assertEquals("Spent, December 2026", CardWords.spentIn("December 2026"))
    }
}
