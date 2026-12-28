package com.uaefinancial.tracker.core

import com.uaefinancial.tracker.parser.TxnType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.YearMonth

/** Back, and what a tapped tile shows. */
class GoingTest {
    private val home = listOf(BackEntry("home"))
    private fun List<BackEntry<String>>.names() = map { it.route }

    @Test fun back_from_a_page_of_the_bottom_bar_returns_to_the_screen_before() {
        val s = BackStack.tab(BackStack.tab(home, "activity"), "cards")
        assertEquals(listOf("home", "activity"), BackStack.back(s).names())
        assertEquals(listOf("home"), BackStack.back(BackStack.back(s)).names())
        assertEquals("only Home leaves the app", listOf("home"), BackStack.back(home).names())
    }

    @Test fun a_page_opened_again_comes_to_the_front_as_you_left_it() {
        val s = BackStack.tab(BackStack.tab(home, "activity"), "cards")
        val again = BackStack.tab(s, "activity")
        assertEquals(listOf("home", "cards", "activity"), again.names())
        assertEquals("same scroll and tabs", s[1].id, again.last().id)
        assertNotEquals("tapped while there: from the top", again.last().id, BackStack.tab(again, "activity").last().id)
    }

    @Test fun home_lets_go_of_everything_newest_first() {
        val undone = mutableListOf<String>()
        val s = BackStack.open(BackStack.open(home, "activity") { undone += "first" }, "activity") { undone += "second" }
        assertEquals(listOf("home"), BackStack.home(s).names())
        assertEquals(listOf("second", "first"), undone)
    }

    private val december = Period.month(YearMonth.of(2026, 12))
    private val before = FilterState(december, "", null, setOf("A"), null)

    @Test fun back_puts_back_what_the_tile_changed() {
        val after = before.copy(list = ListFilter.Spends, period = Period.month(YearMonth.of(2026, 11)))
        assertEquals(before, FilterState.undo(after, before, after))
    }

    @Test fun back_keeps_what_you_changed_yourself_in_the_list() {
        val after = before.copy(list = ListFilter.Spends)
        val now = after.copy(cards = setOf("A", "B"), category = 4L)
        val f = FilterState.undo(now, before, after)
        assertNull(f.list); assertEquals(setOf("A", "B"), f.cards); assertEquals(4L, f.category)
    }

    private fun t(type: TxnType, cat: Long? = 1L, cur: String = "AED") = InsightTxn(LocalDate.of(2026, 12, 1), type, 100, "A", cat, "Cafe", "CAFE", cur, 100)

    @Test fun each_list_shows_what_its_tile_counted() {
        assertTrue(ListFilter.Spends.shows(t(TxnType.PURCHASE))); assertTrue(ListFilter.Spends.shows(t(TxnType.REFUND)))
        assertFalse(ListFilter.Spends.shows(t(TxnType.PAYMENT))); assertFalse(ListFilter.Spends.shows(t(TxnType.TRANSFER_OUT)))
        assertTrue(ListFilter.MoneyIn.shows(t(TxnType.TRANSFER_IN))); assertFalse(ListFilter.MoneyIn.shows(t(TxnType.REFUND)))
        assertTrue(ListFilter.Currency("USD").shows(t(TxnType.PURCHASE, cur = "USD"))); assertFalse(ListFilter.Currency("USD").shows(t(TxnType.PURCHASE)))
        assertTrue(ListFilter.NoCategory.shows(t(TxnType.PURCHASE, cat = null))); assertFalse(ListFilter.NoCategory.shows(t(TxnType.PURCHASE)))
    }
}
