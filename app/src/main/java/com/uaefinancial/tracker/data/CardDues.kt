package com.uaefinancial.tracker.data

import com.uaefinancial.tracker.core.CardPayment
import com.uaefinancial.tracker.core.CardPayments
import com.uaefinancial.tracker.core.StatementStatus
import com.uaefinancial.tracker.core.StatementStatusCalc
import com.uaefinancial.tracker.core.StatementTurn
import com.uaefinancial.tracker.parser.TxnType
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/** The latest statement of a card with its paid / due status. */
data class CardDue(
    val card: CardEntity,
    val statement: StatementEntity,
    val status: StatementStatus,
    val payments: List<CardPayment>,
    /** The statement before [statement], if it was read, and how it ended (payments made before the newer statement). */
    val previous: StatementEntity? = null,
    val previousStatus: StatementStatus? = null,
    /** Set when a newer statement than [statement] should have arrived but no message for it was read. */
    val missing: StatementTurn.Missing? = null,
    /** The statement date, as printed by any message about [statement]. */
    val printedDate: LocalDate? = null,
) {
    val label: String get() = card.nickname ?: card.cardKey
}

class CardDues(private val dao: AppDao) {
    suspend fun currentDues(today: LocalDate = LocalDate.now()): List<CardDue> {
        val since = System.currentTimeMillis() - 150L * 86_400_000L
        return compute(dao.allCards(), dao.allStatements(), dao.txnsSince(since), today)
    }

    companion object {
        private fun day(ms: Long, zone: ZoneId) = Instant.ofEpochMilli(ms).atZone(zone).toLocalDate()

        /** Payments reaching each card: its bank's "payment received" SMS + transfers to it from your accounts. */
        fun paymentsByCard(txns: List<TransactionEntity>, zone: ZoneId = ZoneId.systemDefault()): Map<String, List<CardPayment>> {
            val bank = txns.filter { it.type == TxnType.PAYMENT.name && it.cardKey != null }
                .groupBy { it.cardKey!! }
                .mapValues { (_, l) -> l.map { CardPayment(day(it.timestamp, zone), it.amountMinor, true) } }
            val transfers = txns.filter { it.counterpartyKey != null }
                .groupBy { it.counterpartyKey!! }
                .mapValues { (_, l) -> l.map { CardPayment(day(it.timestamp, zone), it.amountMinor, false) } }
            return (bank.keys + transfers.keys).associateWith { k ->
                CardPayments.combine(bank[k].orEmpty(), transfers[k].orEmpty())
            }
        }

        fun compute(
            cards: List<CardEntity>,
            statements: List<StatementEntity>,
            txns: List<TransactionEntity>,
            today: LocalDate,
            zone: ZoneId = ZoneId.systemDefault(),
        ): List<CardDue> {
            val payments = paymentsByCard(txns, zone)
            val byCard = statements.groupBy { it.cardKey }
                .mapValues { (_, l) -> l.sortedWith(compareByDescending<StatementEntity> { it.dueDateEpochDay }.thenByDescending { it.receivedAt }) }
            fun due(s: StatementEntity) = LocalDate.ofEpochDay(s.dueDateEpochDay)
            fun printed(s: StatementEntity) = s.statementDateEpochDay?.let { LocalDate.ofEpochDay(it) }
            return cards.filter { !it.archived }.mapNotNull { c ->
                val all = byCard[c.cardKey].orEmpty()
                val s = all.firstOrNull() ?: return@mapNotNull null
                val p = payments[c.cardKey].orEmpty()
                fun status(st: StatementEntity, paid: List<CardPayment>) = StatementStatusCalc.of(
                    balanceMinor = st.balanceMinor,
                    minimumDueMinor = st.minimumDueMinor,
                    dueDate = due(st),
                    statementDate = printed(st),
                    receivedDate = day(st.receivedAt, zone),
                    payments = paid,
                    today = today,
                )
                // Another message about the same statement may be the one that prints its date.
                val same = all.filter { StatementTurn.sameStatement(due(it), due(s)) }
                val opened = same.firstNotNullOfOrNull { printed(it) } ?: StatementTurn.statementDate(null, same.minOf { day(it.receivedAt, zone) }, due(s))
                val before = all.firstOrNull { it !in same }
                CardDue(
                    c, s, status(s, p), p,
                    previous = before,
                    previousStatus = before?.let { b -> status(b, p.filter { it.date.isBefore(opened) }) },
                    missing = StatementTurn.missing(opened, due(s), today),
                    printedDate = same.firstNotNullOfOrNull { printed(it) },
                )
            }.sortedBy { it.status.daysLeft }
        }
    }
}
