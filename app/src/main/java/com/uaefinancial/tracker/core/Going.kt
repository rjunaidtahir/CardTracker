package com.uaefinancial.tracker.core

import com.uaefinancial.tracker.parser.TxnType
import java.util.UUID

/** One screen you can go back to. [undo] puts back what opening it changed; [id] keeps its scroll and tabs apart from the others'. */
data class BackEntry<R>(val route: R, val undo: (() -> Unit)? = null, val id: String = UUID.randomUUID().toString())

/** What Back goes through, oldest first. Never empty, and the first one is always Home: only there does Back leave the app. */
object BackStack {
    fun <R> open(stack: List<BackEntry<R>>, route: R, undo: (() -> Unit)? = null): List<BackEntry<R>> = stack + BackEntry(route, undo)

    fun <R> back(stack: List<BackEntry<R>>): List<BackEntry<R>> {
        if (stack.size <= 1) return stack
        stack.last().undo?.invoke()
        return stack.dropLast(1)
    }

    /** Home in the bottom bar: everything opened since is let go, newest first. */
    fun <R> home(stack: List<BackEntry<R>>): List<BackEntry<R>> {
        var s = stack
        while (s.size > 1) s = back(s)
        // Tapped while already there: from the top again.
        return if (stack.size == 1) listOf(s.first().copy(id = UUID.randomUUID().toString())) else s
    }

    /** Another page of the bottom bar: the one you already had open comes to the front as you left it, so Back never goes round in circles. */
    fun <R> tab(stack: List<BackEntry<R>>, route: R): List<BackEntry<R>> {
        if (stack.last().route == route) return stack.dropLast(1) + stack.last().copy(id = UUID.randomUUID().toString())
        val had = stack.drop(1).lastOrNull { it.route == route } ?: return open(stack, route)
        return stack.filter { it !== had } + had
    }
}

/** What the Activity list is narrowed to by something you tapped, beside the cards, category and period you choose yourself. */
sealed interface ListFilter {
    fun shows(t: InsightTxn): Boolean

    /** One tapped shop: only its own entries, never others that share a word with it. */
    data class Shop(val key: String, val name: String) : ListFilter {
        override fun shows(t: InsightTxn) = t.merchantKey.ifBlank { t.merchant } == key
    }
    /** What Home counts as "spends": purchases and refunds. */
    data object Spends : ListFilter {
        override fun shows(t: InsightTxn) = t.type == TxnType.PURCHASE || t.type == TxnType.REFUND
    }
    /** Money that came into an account, counted or not, as in "Money in" on Home. */
    data object MoneyIn : ListFilter {
        override fun shows(t: InsightTxn) = t.type == TxnType.TRANSFER_IN
    }
    data class Currency(val code: String) : ListFilter {
        override fun shows(t: InsightTxn) = t.type == TxnType.PURCHASE && t.currency == code
    }
    data object NoCategory : ListFilter {
        override fun shows(t: InsightTxn) = t.categoryId == null && Spends.shows(t)
    }
}

/** Everything that decides which transactions the screens show. */
data class FilterState(val period: Period, val search: String, val list: ListFilter?, val cards: Set<String>, val category: Long?) {
    companion object {
        /** Going back from a list a tap opened: what the tap changed is put back, but anything you changed yourself since then stays. */
        fun undo(now: FilterState, before: FilterState, after: FilterState) = FilterState(
            period = if (now.period == after.period) before.period else now.period,
            search = if (now.search == after.search) before.search else now.search,
            list = if (now.list == after.list) before.list else now.list,
            cards = if (now.cards == after.cards) before.cards else now.cards,
            category = if (now.category == after.category) before.category else now.category,
        )
    }
}
