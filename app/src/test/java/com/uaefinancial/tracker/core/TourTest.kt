package com.uaefinancial.tracker.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TourTest {
    private val all = (0..TourStep.entries.lastIndex).map(Tour::at)

    @Test fun every_step_comes_once_and_the_last_one_ends_it() {
        assertEquals(TourStep.entries.toList(), all.map { it.step })
        assertEquals(TourStep.DONE, Tour.at(99).step)
        assertEquals(TourStep.TOTAL, Tour.at(-1).step)
    }

    @Test fun what_you_tap_changes_the_figures() {
        val month = Tour.at(TourStep.MONTH.ordinal); val card = Tour.at(TourStep.CARD.ordinal); val went = Tour.at(TourStep.WENT.ordinal)
        assertEquals(1, card.monthsAgo)
        assertNotEquals("another month, another total", month.total, card.total)
        assertTrue("one card is less than all of them", went.total in 1 until card.total)
    }

    @Test fun the_categories_add_up_to_the_total_at_every_step() {
        all.forEach { s -> assertEquals(s.total, s.byCategory.sumOf { it.second }) }
    }

    @Test fun every_category_has_its_purchases() {
        all.forEach { s -> s.byCategory.forEach { (id, minor) -> assertEquals(minor, s.buys(id).sumOf { it.minor }) } }
    }
}
