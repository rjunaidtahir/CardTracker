package com.uaefinancial.tracker.data

import com.uaefinancial.tracker.core.DueState
import com.uaefinancial.tracker.core.StatementTurn
import com.uaefinancial.tracker.parser.TxnType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneOffset

/** Which statement is the last one and which the current one. All figures are invented. */
class StatementPairTest {
    private val card = CardEntity("BANK ·0000", "Bank", "0000", CardTypes.CREDIT, true)
    private fun ms(d: LocalDate) = d.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
    private fun day(m: Int, d: Int, y: Int = 2026) = LocalDate.of(y, m, d)
    private fun statement(printed: LocalDate?, received: LocalDate, due: LocalDate, minor: Long) = StatementEntity(
        smsId = 0, receivedAt = ms(received), bank = "Bank", cardLast4 = "0000", cardKey = card.cardKey, balanceMinor = minor, minimumDueMinor = 100,
        currency = "AED", dueDateEpochDay = due.toEpochDay(), statementDateEpochDay = printed?.toEpochDay(),
    )
    private fun payment(d: LocalDate, minor: Long) = TransactionEntity(
        smsId = null, timestamp = ms(d), merchant = "Payment", amountMinor = minor, currency = "AED", amountAedMinor = minor, fxEstimated = false, type = TxnType.PAYMENT.name,
        bank = "Bank", cardLast4 = "0000", cardKey = card.cardKey, categoryId = null, availableLimitMinor = null, source = "SMS", ruleId = null,
    )
    private fun due(statements: List<StatementEntity>, today: LocalDate, vararg paid: TransactionEntity) =
        CardDues.compute(listOf(card), statements, paid.toList(), today, ZoneOffset.UTC).single()

    @Test fun an_old_paid_statement_is_not_the_current_one_once_the_next_should_have_come() {
        val d = due(listOf(statement(day(11, 9), day(11, 9), day(12, 4), 50_000)), day(12, 28), payment(day(12, 1), 50_000))
        assertEquals(DueState.PAID, d.status.state)
        assertEquals(StatementTurn.Missing(day(12, 9), day(1, 4, 2027)), d.missing)
    }

    @Test fun a_bank_has_a_few_days_to_send_its_message() {
        val list = listOf(statement(day(11, 9), day(11, 9), day(12, 4), 50_000))
        assertNull(due(list, day(12, 11)).missing)
        assertEquals(day(12, 9), due(list, day(12, 12)).missing?.statementDate)
    }

    @Test fun a_reminder_without_a_statement_date_does_not_hide_a_missing_statement() {
        assertEquals(day(12, 13), due(listOf(statement(null, day(12, 1), day(12, 4), 50_000)), day(12, 28)).missing?.statementDate)
    }

    @Test fun last_and_current_stand_side_by_side() {
        val list = listOf(statement(day(11, 9), day(11, 9), day(12, 4), 50_000), statement(day(12, 9), day(12, 9), day(1, 4, 2027), 70_000))
        val d = due(list, day(12, 28), payment(day(12, 1), 50_000), payment(day(12, 20), 10_000))
        assertNull(d.missing)
        assertEquals(70_000, d.statement.balanceMinor); assertEquals(DueState.MIN_PAID, d.status.state); assertEquals(10_000, d.status.paidMinor)
        assertEquals(50_000L, d.previous?.balanceMinor)
        assertEquals("a payment after the new statement belongs to the new one", 50_000L, d.previousStatus?.paidMinor)
        assertEquals(DueState.PAID, d.previousStatus?.state)
    }

    @Test fun two_messages_about_one_statement_are_not_two_statements() {
        val d = due(listOf(statement(day(12, 9), day(12, 9), day(1, 4, 2027), 70_000), statement(null, day(12, 27), day(1, 4, 2027), 70_000)), day(12, 28))
        assertNull(d.previous); assertNull(d.missing); assertEquals(day(12, 9), d.printedDate)
    }
}
