package com.uaefinancial.tracker.core

import com.uaefinancial.tracker.parser.BankRules

/**
 * 3.0: FAB sends two messages for one card payment, about a minute apart: one says what it was for and names no account
 * ("payment instructions of AED .. to .."), the other names the account ("Outward Remittance Debit Account ..", "An amount of ..
 * has been debited from your FAB account .."). They are one entry on the named account. Pure logic: the app stores the result.
 * Bills ("payment instructions of .. to .. for consumer number ..") are not here: FAB sends no second message for them (owner, 31 Dec
 * 2026), so a debit of the same amount near one is other money. Standing instructions have their own rules ([StandingGap]).
 */
object AccountTwins {
    /** Usually about a minute; a late SMS may take a little longer. Measured between the times the messages arrived. */
    const val WINDOW_MS = 5 * 60 * 1000L

    private val noAccount = setOf("fab-card-payment", "fab-card-payment-2")
    private val namesAccount: Set<String> by lazy {
        BankRules.banks.flatMap { it.rules }.filter { it.pairGroup == "fab-transfer" && !it.namesDestination }.map { it.id }.toSet()
    }

    /** True: the message says what it paid but not from where. False: it names the account. Null: not one of these messages. */
    fun lacksAccount(ruleId: String?): Boolean? = when (ruleId) { in noAccount -> true; in namesAccount -> false; else -> null }

    /** [last4]: the account the message names, null when it names none. [source]: SMS and app notifications are matched separately. */
    data class Msg(val id: Long, val receivedAt: Long, val source: String, val bank: String, val amountMinor: Long, val currency: String, val last4: String?)
    data class Twin(val purpose: Long, val debit: Long, val last4: String)

    /**
     * The certain pairs only. Messages of the same money within [WINDOW_MS] of each other form a group. A group of one and one is a
     * pair. A group of several is paired in order only when both kinds are equally many and one account paid them all; anything
     * else is not clear and nothing in it is paired.
     */
    fun match(messages: List<Msg>): List<Twin> =
        messages.groupBy { listOf(it.source, it.bank.trim().lowercase(), it.amountMinor, it.currency) }.values.flatMap { same ->
            val groups = mutableListOf<MutableList<Msg>>()
            for (m in same.sortedWith(compareBy({ it.receivedAt }, { it.id }))) {
                val last = groups.lastOrNull()
                if (last != null && m.receivedAt - last.last().receivedAt <= WINDOW_MS) last += m else groups += mutableListOf(m)
            }
            groups.flatMap { g ->
                val (debits, purposes) = g.partition { it.last4 != null }
                val account = debits.mapNotNull { it.last4 }.distinct().singleOrNull()
                val pairs = purposes.zip(debits)
                if (account == null || purposes.size != debits.size || pairs.any { (p, d) -> kotlin.math.abs(p.receivedAt - d.receivedAt) > WINDOW_MS }) emptyList()
                else pairs.map { (p, d) -> Twin(p.id, d.id, account) }
            }
        }
}
