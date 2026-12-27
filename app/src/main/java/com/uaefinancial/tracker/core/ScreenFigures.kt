package com.uaefinancial.tracker.core

import com.uaefinancial.tracker.parser.TxnType
import java.time.LocalDate
import java.time.YearMonth
import java.time.temporal.ChronoUnit

/** 3.0: the figures behind the redesigned screens. No Android types, so every one is unit tested. */

/** One shop over a period. [count] = purchases (a refund is not a visit); [changePercent] is against the period before, null when it wasn't there. */
data class MerchantTotal(val name: String, val amountMinor: Long, val count: Int, val categoryId: Long?, val changePercent: Int?, val key: String = "")

private fun InsightTxn.spend(excluded: Set<String>): Long =
    Spending.contributionAedMinor(type, amountAedMinor, cardKey == null || cardKey !in excluded)

private fun InsightTxn.shopKey(): String = merchantKey.ifBlank { merchant }

object Merchants {
    /** Net spending per shop, largest first. */
    fun of(now: List<InsightTxn>, before: List<InsightTxn>, excluded: Set<String>): List<MerchantTotal> {
        val earlier = before.groupBy { it.shopKey() }.mapValues { (_, l) -> l.sumOf { it.spend(excluded) } }
        return now.filter { it.cardKey == null || it.cardKey !in excluded }.groupBy { it.shopKey() }.mapNotNull { (key, l) ->
            val total = l.sumOf { it.spend(excluded) }
            if (total <= 0) return@mapNotNull null
            val was = earlier[key] ?: 0L
            MerchantTotal(
                key = key, name = l.maxBy { it.date }.merchant, amountMinor = total, count = l.count { it.type == TxnType.PURCHASE },
                categoryId = l.firstNotNullOfOrNull { it.categoryId },
                changePercent = if (was > 0) ((total - was) * 100 / was).toInt() else null,
            )
        }.sortedByDescending { it.amountMinor }
    }
}

enum class HomeSection(val label: String) {
    HERO("Total spent"), CATEGORIES("Where it went"), MERCHANTS("Top merchants"), TO_PAY("To pay"), CARDS("Spending by card"),
    RECURRING("Recurring payments"), TREND("Spending over time"), BUDGETS("Budgets"), LATEST("Latest spends"), GOALS("Savings goals"),
    FOREIGN("Foreign spends"),
}

/** Which sections Home shows and in what order. "my" is yours to arrange; the others are ready-made. */
object HomeLayout {
    data class Preset(val id: String, val name: String, val note: String, val sections: List<HomeSection>)

    val presets: List<Preset> = listOf(
        Preset("my", "My Home", "Everything, in the order you choose", HomeSection.entries),
        Preset(
            "sun", "Month sun", "What's due first, then where it went",
            listOf(HomeSection.HERO, HomeSection.TO_PAY, HomeSection.CATEGORIES, HomeSection.MERCHANTS, HomeSection.CARDS, HomeSection.BUDGETS, HomeSection.TREND, HomeSection.GOALS, HomeSection.RECURRING, HomeSection.FOREIGN),
        ),
        Preset(
            "tiles", "Tiles", "Categories, shops and cards first",
            listOf(HomeSection.HERO, HomeSection.CATEGORIES, HomeSection.MERCHANTS, HomeSection.CARDS, HomeSection.TO_PAY, HomeSection.TREND, HomeSection.BUDGETS, HomeSection.GOALS, HomeSection.RECURRING, HomeSection.FOREIGN),
        ),
        Preset("days", "Day by day", "Short: latest spends and what's due", listOf(HomeSection.HERO, HomeSection.LATEST, HomeSection.TO_PAY, HomeSection.BUDGETS)),
    )

    fun preset(id: String): Preset = presets.firstOrNull { it.id == id } ?: presets.first()

    /** [saved] is your own order (null = never arranged) and only applies to "my". Names this version doesn't know are skipped. */
    fun sections(layoutId: String, saved: String?): List<HomeSection> {
        val p = preset(layoutId)
        if (p.id != "my" || saved == null) return p.sections
        return saved.split(',').mapNotNull { n -> HomeSection.entries.firstOrNull { it.name == n } }.distinct()
    }

    fun encode(sections: List<HomeSection>): String = sections.joinToString(",") { it.name }
}

/** One bar over the Activity timeline: a day, or several days of a long period. */
data class DayBar(val from: LocalDate, val to: LocalDate, val amountMinor: Long)

object DayBars {
    const val MAX = 12

    /** At most [MAX] bars from [start] to [end], oldest first; together they cover every day once. */
    fun of(txns: List<InsightTxn>, excluded: Set<String>, start: LocalDate, end: LocalDate): List<DayBar> {
        if (end.isBefore(start)) return emptyList()
        val days = ChronoUnit.DAYS.between(start, end) + 1
        val n = minOf(days, MAX.toLong()).toInt()
        val sums = LongArray(n)
        fun from(i: Int) = start.plusDays(days * i / n)
        val starts = (0 until n).map { from(it) }
        for (t in txns) {
            if (t.date.isBefore(start) || t.date.isAfter(end)) continue
            sums[starts.indexOfLast { !t.date.isBefore(it) }] += t.spend(excluded)
        }
        return (0 until n).map { DayBar(starts[it], if (it == n - 1) end else starts[it + 1].minusDays(1), sums[it]) }
    }
}

/** One calendar month, day by day. [daysSoFar] = days of it that have happened. */
data class MonthDays(val leadingBlanks: Int, val dayMinor: List<Long>, val daysSoFar: Int) {
    val noSpendDays: Int get() = dayMinor.take(daysSoFar).count { it <= 0 }
    /** Day of the month, or null when nothing was spent. */
    val biggestDay: Int? get() = dayMinor.indices.maxByOrNull { dayMinor[it] }?.takeIf { dayMinor[it] > 0 }?.plus(1)
    val averageMinor: Long get() = if (daysSoFar == 0) 0 else dayMinor.take(daysSoFar).sum() / daysSoFar

    companion object {
        /** Weeks start on Monday. */
        fun of(month: YearMonth, txns: List<InsightTxn>, excluded: Set<String>, today: LocalDate): MonthDays {
            val sums = LongArray(month.lengthOfMonth())
            for (t in txns) if (YearMonth.from(t.date) == month) sums[t.date.dayOfMonth - 1] += t.spend(excluded)
            val current = YearMonth.from(today)
            val soFar = when { month.isBefore(current) -> month.lengthOfMonth(); month == current -> today.dayOfMonth; else -> 0 }
            return MonthDays(month.atDay(1).dayOfWeek.value - 1, sums.toList(), soFar)
        }
    }
}

/** The cards ticked in "Which cards?". Nothing ticked = every card you count, plus typed entries. */
object CardFilter {
    /** Stands for entries you typed, which have no card. */
    const val TYPED = "typed"

    fun shows(cardKey: String?, picked: Set<String>, hidden: Set<String>): Boolean =
        if (picked.isEmpty()) cardKey == null || cardKey !in hidden else (cardKey ?: TYPED) in picked

    fun toggle(picked: Set<String>, key: String): Set<String> = if (key in picked) picked - key else picked + key
}

object ToPay {
    /** [amountMinor] is in your home currency; [original] is the figure as billed when that was another currency. */
    data class Item(
        val id: String, val name: String, val due: LocalDate, val amountMinor: Long, val minimumMinor: Long?, val paid: Boolean, val original: String? = null,
    )

    fun open(items: List<Item>): List<Item> = items.filterNot { it.paid }.sortedBy { it.due }
    fun totalMinor(items: List<Item>): Long = open(items).sumOf { it.amountMinor }
    fun daysLeft(i: Item, today: LocalDate): Long = ChronoUnit.DAYS.between(today, i.due)
}

/** "Mark paid" on a card: belongs to one statement (by its due date), so the next statement is open again. */
object PaidMarks {
    private const val KEEP_DAYS = 180

    private fun entry(cardKey: String, dueEpochDay: Long) = "$dueEpochDay|$cardKey"

    fun has(marks: Set<String>, cardKey: String, dueEpochDay: Long): Boolean = entry(cardKey, dueEpochDay) in marks

    fun set(marks: Set<String>, cardKey: String, dueEpochDay: Long, paid: Boolean): Set<String> {
        val e = entry(cardKey, dueEpochDay)
        if (!paid) return marks - e
        return marks.filter { (it.substringBefore('|').toLongOrNull() ?: 0L) >= dueEpochDay - KEEP_DAYS }.toSet() + e
    }
}

/** A place you go to often, at the amount you usually pay there. */
data class Usual(val name: String, val amountMinor: Long, val count: Int, val categoryId: Long?) {
    /** What a tap writes in the "type it" box. */
    fun entryText(): String = "${com.uaefinancial.tracker.parser.Money.fromMinor(amountMinor).toPlainString()} $name" // the first number is read as the amount
}

object Usuals {
    /** Shops with at least 3 purchases, most visited first. Only home-currency figures, so one tap adds the right amount. */
    fun of(txns: List<InsightTxn>, excluded: Set<String>, max: Int = 4): List<Usual> =
        txns.filter { it.type == TxnType.PURCHASE && (it.amountAedMinor ?: 0L) > 0 && (it.cardKey == null || it.cardKey !in excluded) }
            .groupBy { it.shopKey() }.values.filter { it.size >= 3 }
            .map { l ->
                val amounts = l.map { it.amountAedMinor!! }.sorted()
                Usual(l.maxBy { it.date }.merchant, amounts[amounts.size / 2], l.size, l.firstNotNullOfOrNull { it.categoryId })
            }
            .sortedWith(compareByDescending<Usual> { it.count }.thenByDescending { it.amountMinor }).take(max)
}

/** How long you have to pay for something bought today, from a card's statement day and due day. */
object BillingDays {
    /** Days until the due date of the statement a purchase on [today] lands on; null when a day isn't known. */
    fun toPay(statementDay: Int?, dueDay: Int?, today: LocalDate): Long? {
        if (statementDay !in 1..31 || dueDay !in 1..31) return null
        val onDay = { m: YearMonth, day: Int -> m.atDay(minOf(day, m.lengthOfMonth())) }
        val month = YearMonth.from(today)
        val statement = onDay(month, statementDay!!).let { if (it < today) onDay(month.plusMonths(1), statementDay) else it }
        val after = YearMonth.from(statement)
        val due = onDay(after, dueDay!!).let { if (it <= statement) onDay(after.plusMonths(1), dueDay) else it }
        return ChronoUnit.DAYS.between(today, due)
    }
}

/** One tapped shop: only its own entries, never others that share a word with it. */
object ShopFilter {
    fun shows(txn: InsightTxn, key: String?): Boolean = key == null || txn.shopKey() == key
}

/** What a card may say about its last statement. */
enum class DueWord { OPEN, MARKED_PAID, PAID, NOTHING_DUE, UNKNOWN;
    companion object {
        fun of(status: StatementStatus, markedPaid: Boolean): DueWord = when {
            markedPaid -> MARKED_PAID
            status.state == DueState.PAID -> PAID
            status.state == DueState.NOTHING_DUE -> NOTHING_DUE
            status.isStale -> UNKNOWN // the payment SMS may never have been read
            else -> OPEN
        }
    }
}
