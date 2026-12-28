package com.uaefinancial.tracker.core

import com.uaefinancial.tracker.parser.TxnType
import org.junit.Test
import java.time.LocalDate
import java.time.YearMonth
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue

/** 3.0: the figures behind the redesigned screens (core/ScreenFigures.kt). */
class ScreenFiguresTest {
    private val today = LocalDate.of(2026, 12, 12)

    private fun t(day: LocalDate, minor: Long, shop: String, type: TxnType = TxnType.PURCHASE, card: String? = "A") =
        InsightTxn(day, type, minor, card, 1L, shop, shop.uppercase(), "AED", minor)

    // ---- merchants
    @Test fun merchants_are_ranked_with_visits_and_the_period_before() {
        val now = listOf(
            t(today, 5_000, "Cafe"), t(today, 3_000, "Cafe"), t(today, 20_000, "Grocer"),
            t(today, 1_000, "Cafe", TxnType.REFUND), t(today, 90_000, "Hidden", card = "OFF"),
        )
        val before = listOf(t(today.minusMonths(1), 14_000, "Cafe"))
        val m = Merchants.of(now, before, setOf("OFF"))
        assertEquals(listOf("Grocer", "Cafe"), m.map { it.name })
        assertEquals(7_000L, m[1].amountMinor); assertEquals("a refund is not a visit", 2, m[1].count)
        assertEquals(-50, m[1].changePercent); assertNull(m[0].changePercent)
    }

    @Test fun transfers_are_not_merchants() {
        assertTrue(Merchants.of(listOf(t(today, 9_000, "To savings", TxnType.TRANSFER_OUT)), emptyList(), emptySet()).isEmpty())
    }

    // ---- Home layout
    @Test fun home_starts_with_every_section_and_keeps_your_order() {
        assertEquals(HomeSection.entries.toSet(), HomeLayout.sections("my", null).toSet())
        val mine = listOf(HomeSection.LATEST, HomeSection.HERO)
        assertEquals(mine, HomeLayout.sections("my", HomeLayout.encode(mine)))
        assertEquals(HomeSection.LATEST, HomeLayout.sections("days", null)[1])
    }

    @Test fun a_section_this_version_does_not_know_is_skipped() {
        assertEquals(listOf(HomeSection.HERO), HomeLayout.sections("my", "HERO,SOMETHING_NEW"))
        assertTrue("an empty Home is allowed only by choice", HomeLayout.sections("my", "").isEmpty())
        assertEquals(HomeLayout.sections("my", null), HomeLayout.sections("no-such-layout", null))
    }

    // ---- Activity: day bars and calendar
    @Test fun a_long_period_is_split_into_twelve_bars_that_add_up() {
        val txns = (0L until 60).map { t(today.minusDays(it), 1_000, "Cafe") }
        val s = DayBars.of(txns, emptySet(), today.minusDays(59), today)
        assertEquals(12, s.size); assertEquals(60_000L, s.sumOf { it.amountMinor })
        assertEquals(today.minusDays(59), s.first().from); assertEquals(today, s.last().to)
    }

    @Test fun a_short_period_has_one_bar_a_day() {
        val s = DayBars.of(listOf(t(today, 1_000, "Cafe")), emptySet(), today.minusDays(6), today)
        assertEquals(7, s.size); assertTrue(s.all { it.from == it.to }); assertEquals(1_000L, s.last().amountMinor)
        assertTrue(DayBars.of(emptyList(), emptySet(), today, today.minusDays(1)).isEmpty())
    }

    @Test fun the_calendar_starts_on_monday_and_counts_only_days_that_happened() {
        val m = MonthDays.of(YearMonth.of(2026, 12), listOf(t(LocalDate.of(2026, 12, 3), 4_000, "Cafe")), emptySet(), today)
        assertEquals("1 December 2026 is a Tuesday", 1, m.leadingBlanks)
        assertEquals(31, m.dayMinor.size); assertEquals(12, m.daysSoFar)
        assertEquals(11, m.noSpendDays); assertEquals(3, m.biggestDay); assertEquals(4_000L / 12, m.averageMinor)
    }

    @Test fun a_month_without_spending_has_no_biggest_day() {
        val m = MonthDays.of(YearMonth.of(2027, 1), emptyList(), emptySet(), today)
        assertNull(m.biggestDay); assertEquals(0, m.daysSoFar); assertEquals(0L, m.averageMinor)
    }

    // ---- several cards at once
    @Test fun card_filter_takes_one_card_or_several() {
        assertTrue(CardFilter.shows("A", emptySet(), hidden = emptySet())); assertFalse(CardFilter.shows("A", emptySet(), hidden = setOf("A")))
        assertTrue("typed entries show with all cards", CardFilter.shows(null, emptySet(), setOf("A")))
        assertTrue("a switched-off card you pick is shown", CardFilter.shows("A", setOf("A", "B"), hidden = setOf("A")))
        assertFalse(CardFilter.shows("C", setOf("A", "B"), emptySet())); assertFalse(CardFilter.shows(null, setOf("A"), emptySet()))
        assertTrue(CardFilter.shows(null, setOf(CardFilter.TYPED), emptySet()))
        assertEquals(setOf("A"), CardFilter.toggle(emptySet(), "A")); assertEquals(emptySet<String>(), CardFilter.toggle(setOf("A"), "A"))
    }

    // ---- to pay
    @Test fun to_pay_is_sorted_by_date_and_leaves_out_what_you_marked_paid() {
        val items = listOf(
            ToPay.Item("card:B", "B", today.plusDays(12), 186_000, 10_000, false),
            ToPay.Item("card:A", "A", today.plusDays(6), 421_000, 21_050, true),
            ToPay.Item("fixed:1", "School", today.plusDays(8), 210_000, null, false),
        )
        assertEquals(listOf("School", "B"), ToPay.open(items).map { it.name })
        assertEquals(396_000L, ToPay.totalMinor(items))
        assertEquals(12L, ToPay.daysLeft(items[0], today))
    }

    @Test fun a_paid_mark_belongs_to_one_statement() {
        val marks = PaidMarks.set(emptySet(), "ADCB ·1234", 20_800L, true)
        assertTrue(PaidMarks.has(marks, "ADCB ·1234", 20_800L)); assertFalse("next month's statement is open again", PaidMarks.has(marks, "ADCB ·1234", 20_831L))
        assertTrue(PaidMarks.set(marks, "ADCB ·1234", 20_800L, false).isEmpty())
        assertEquals("old marks are dropped", 1, PaidMarks.set(marks, "FAB ·1", 21_000L, true).size)
    }

    // ---- usuals
    @Test fun usuals_are_places_you_go_to_often_at_their_usual_price() {
        val txns = listOf(t(today, 1_800, "Cafe"), t(today.minusDays(2), 2_200, "Cafe"), t(today.minusDays(4), 9_000, "Cafe"), t(today, 50_000, "Airline"))
        val u = Usuals.of(txns, emptySet())
        assertEquals(listOf("Cafe"), u.map { it.name }); assertEquals("the middle amount, not the average", 2_200L, u[0].amountMinor)
        assertTrue(Usuals.of(emptyList(), emptySet()).isEmpty())
    }

    // ---- days to pay for something bought today
    @Test fun `a purchase before the statement day is due after that statement`() {
        assertEquals(37L, BillingDays.toPay(23, 18, LocalDate.of(2026, 12, 12)))
    }

    @Test fun `a purchase after the statement day waits for the next statement`() {
        assertEquals(43L, BillingDays.toPay(1, 24, LocalDate.of(2026, 12, 12)))
    }

    @Test fun `a purchase on the statement day is taken as on that statement`() {
        assertEquals(25L, BillingDays.toPay(1, 26, LocalDate.of(2026, 12, 1)))
    }

    @Test fun `day 31 means the last day of a shorter month`() {
        // Statement 28 Feb, due 25 Mar.
        assertEquals(43L, BillingDays.toPay(31, 25, LocalDate.of(2027, 2, 10)))
    }

    @Test fun `unknown or impossible days give no answer`() {
        assertEquals(null, BillingDays.toPay(null, 18, LocalDate.of(2026, 12, 12)))
        assertEquals(null, BillingDays.toPay(23, null, LocalDate.of(2026, 12, 12)))
        assertEquals(null, BillingDays.toPay(0, 40, LocalDate.of(2026, 12, 12)))
    }

    // ---- found by the 3.0 review
    @Test fun `a tapped usual fills in its own price even when the name starts with a number`() {
        for (name in listOf("7 ELEVEN", "1004 GOURMET", "BURGER 28")) {
            val e = com.uaefinancial.tracker.parser.ManualEntryParser.parse(Usual(name, 1_250, 3, null).entryText())!!
            assertEquals(name, "12.50", e.amount.toPlainString())
            assertEquals(name, e.description.uppercase())
        }
    }

    @Test fun `a tapped shop shows only that shop`() {
        val shop = t(today, 5_000, "Al Maya Market")
        assertEquals("AL MAYA MARKET", Merchants.of(listOf(shop), emptyList(), emptySet()).single().key)
        assertTrue(ListFilter.Shop("AL MAYA MARKET", "Al Maya Market").shows(shop))
        assertFalse(ListFilter.Shop("AL MAYA MARKET", "Al Maya Market").shows(t(today, 5_000, "Al Safeer Market")))
    }

    @Test fun `a card says paid only when that is known`() {
        fun s(state: DueState, days: Long) = StatementStatus(state, 0, 300_000, days)
        assertEquals("an old unpaid statement can no longer be judged", DueWord.UNKNOWN, DueWord.of(s(DueState.OVERDUE, -60), false))
        assertEquals(DueWord.OPEN, DueWord.of(s(DueState.UNPAID, 5), false)); assertEquals(DueWord.OPEN, DueWord.of(s(DueState.OVERDUE, -10), false))
        assertEquals(DueWord.MARKED_PAID, DueWord.of(s(DueState.UNPAID, 5), true))
        assertEquals(DueWord.PAID, DueWord.of(s(DueState.PAID, -60), false)); assertEquals(DueWord.NOTHING_DUE, DueWord.of(s(DueState.NOTHING_DUE, 5), false))
    }
}
