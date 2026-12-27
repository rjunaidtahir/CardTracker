package com.uaefinancial.tracker.core

import java.time.LocalDate
import java.time.YearMonth

data class MerchantTotal(val name: String, val amountMinor: Long, val count: Int, val categoryId: Long?, val changePercent: Int?)
object Merchants { fun of(now: List<InsightTxn>, before: List<InsightTxn>, excluded: Set<String>): List<MerchantTotal> = emptyList() }
enum class HomeSection(val label: String) { HERO("Total spent"), CATEGORIES("Where it went"), MERCHANTS("Top merchants"), TO_PAY("To pay"), CARDS("Spending by card"), RECURRING("Recurring payments"), TREND("Spending over time"), BUDGETS("Budgets"), LATEST("Latest spends"), GOALS("Savings goals"), FOREIGN("Foreign spends") }
object HomeLayout {
    fun sections(layoutId: String, saved: String?): List<HomeSection> = listOf(HomeSection.HERO, HomeSection.HERO)
    fun encode(sections: List<HomeSection>): String = "?"
}
data class DayBar(val from: LocalDate, val to: LocalDate, val amountMinor: Long)
object DayBars { fun of(txns: List<InsightTxn>, excluded: Set<String>, start: LocalDate, end: LocalDate): List<DayBar> = listOf(DayBar(start, start, 0)) }
data class MonthDays(val leadingBlanks: Int, val dayMinor: List<Long>, val daysSoFar: Int) {
    val noSpendDays: Int get() = -1
    val biggestDay: Int? get() = -1
    val averageMinor: Long get() = -1
    companion object { fun of(month: YearMonth, txns: List<InsightTxn>, excluded: Set<String>, today: LocalDate) = MonthDays(-1, emptyList(), -1) }
}
object CardFilter {
    const val TYPED = "typed"
    fun shows(cardKey: String?, picked: Set<String>, hidden: Set<String>): Boolean = false
    fun toggle(picked: Set<String>, key: String): Set<String> = picked
}
object ToPay {
    data class Item(val id: String, val name: String, val due: LocalDate, val amountMinor: Long, val minimumMinor: Long?, val paid: Boolean)
    fun open(items: List<Item>): List<Item> = items
    fun totalMinor(items: List<Item>): Long = -1
    fun daysLeft(i: Item, today: LocalDate): Long = -1
}
object PaidMarks {
    fun has(marks: Set<String>, cardKey: String, dueEpochDay: Long): Boolean = false
    fun set(marks: Set<String>, cardKey: String, dueEpochDay: Long, paid: Boolean): Set<String> = marks
}
data class Usual(val name: String, val amountMinor: Long, val count: Int, val categoryId: Long?)
object Usuals { fun of(txns: List<InsightTxn>, excluded: Set<String>): List<Usual> = listOf(Usual("?", 0, 0, null)) }
