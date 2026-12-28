package com.uaefinancial.tracker.core

import java.time.LocalDate

/** Which of a card's statements is the last one and which is the current one. */
object StatementTurn {
    /** A bank's message can come this long after the statement date before it counts as missing. */
    const val GRACE_DAYS = 3L
    /** Two messages about one statement (the statement, then a reminder) have due dates this close at most. */
    const val SAME_DAYS = 15L

    /** A message without a statement date: banks give about three weeks to pay, and a reminder can come days before the due date. */
    fun statementDate(printed: LocalDate?, received: LocalDate, due: LocalDate): LocalDate = printed ?: minOf(received, due.minusDays(21))

    fun sameStatement(dueA: LocalDate, dueB: LocalDate): Boolean =
        kotlin.math.abs(java.time.temporal.ChronoUnit.DAYS.between(dueA, dueB)) <= SAME_DAYS

    /** [statementDate] and [due] are what a statement should have had by today, worked out from the newest one read. */
    data class Missing(val statementDate: LocalDate, val due: LocalDate)

    /** The newest statement that should have arrived by [today] but was never read; null while the newest one read is still the current one. */
    fun missing(newestStatementDate: LocalDate, newestDue: LocalDate, today: LocalDate): Missing? {
        var months = 0L
        while (!newestStatementDate.plusMonths(months + 1).plusDays(GRACE_DAYS).isAfter(today)) months++
        return if (months == 0L) null else Missing(newestStatementDate.plusMonths(months), newestDue.plusMonths(months))
    }
}
