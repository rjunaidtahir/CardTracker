package com.uaefinancial.tracker.core

import com.uaefinancial.tracker.parser.CategoryRules

/** The guided tour: it points at one thing, you tap it, and the example screen reacts. */
enum class TourStep(val title: String, val text: String, val todo: String) {
    TOTAL("Your total comes first", "Everything you spent this month, from your bank messages.", "Tap the total"),
    MONTH("Change the month here", "Every screen follows the month you pick.", "Tap the left arrow"),
    CARD("One card or all of them", "Pick a card and the whole of Home follows it.", "Tap ADCB"),
    WENT("Where your money went", "Each tile is a category. A tap opens its purchases.", "Tap a tile"),
    CARDS("Your cards live here", "What each card spent, what is left on it and when to pay.", "Tap Cards"),
    SWIPE("Swipe up for the next card", "The due date is at the bottom of each card. A tap turns a card over.", "Swipe the card up"),
    ADD("Paid in cash?", "Tap + and write it the way you'd say it: lunch 45. Fils picks the category.", "Tap +"),
    DONE("That's all you need", "Home has a short list of first steps. This tour is in More, under Help, if you want it again.", ""),
}

object Tour {
    class Buy(val shop: String, val categoryId: Long, val minor: Long, val card: String, val monthsAgo: Int)

    const val ADCB = "1234"
    const val ENBD = "9012"

    /** Made-up purchases. Every figure on the tour is added up from these. */
    private val buys = listOf(
        Buy("Lulu", CategoryRules.GROCERIES, 64_000, ADCB, 0), Buy("Carrefour", CategoryRules.GROCERIES, 50_000, ENBD, 0),
        Buy("Talabat", CategoryRules.DINING, 7_700, ADCB, 0), Buy("Shake Shack", CategoryRules.DINING, 88_700, ENBD, 0),
        Buy("ADNOC", CategoryRules.TRANSPORT, 40_200, ADCB, 0),
        Buy("Lulu", CategoryRules.GROCERIES, 71_500, ADCB, 1), Buy("Spinneys", CategoryRules.GROCERIES, 28_000, ADCB, 1), Buy("Carrefour", CategoryRules.GROCERIES, 60_500, ENBD, 1),
        Buy("Talabat", CategoryRules.DINING, 31_000, ADCB, 1), Buy("Starbucks", CategoryRules.DINING, 12_500, ENBD, 1),
        Buy("ADNOC", CategoryRules.TRANSPORT, 26_000, ADCB, 1), Buy("Salik", CategoryRules.TRANSPORT, 9_600, ENBD, 1),
    )

    class State(val step: TourStep, val monthsAgo: Int, val card: String?) {
        private val shown = buys.filter { it.monthsAgo == monthsAgo && (card == null || it.card == card) }
        val total: Long = shown.sumOf { it.minor }
        val byCategory: List<Pair<Long, Long>> = shown.groupBy { it.categoryId }.map { (id, l) -> id to l.sumOf { it.minor } }.sortedByDescending { it.second }
        fun buys(categoryId: Long): List<Buy> = shown.filter { it.categoryId == categoryId }
    }

    /** What the example screens show at a step: everything tapped before it has happened. */
    fun at(index: Int): State {
        val step = TourStep.entries[index.coerceIn(0, TourStep.entries.lastIndex)]
        return State(step, if (step > TourStep.MONTH) 1 else 0, if (step > TourStep.CARD) ADCB else null)
    }
}
