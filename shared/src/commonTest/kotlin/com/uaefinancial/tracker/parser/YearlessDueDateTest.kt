package com.uaefinancial.tracker.parser

import com.uaefinancial.tracker.core.CalendarDate
import com.uaefinancial.tracker.core.Decimal
import com.uaefinancial.tracker.parser.P28.file
import com.uaefinancial.tracker.parser.P28.rule
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * 2.9.1 item 26: a due date (or statement date) written as day and month only takes its year from the day the message arrived.
 * All values are invented.
 */
class YearlessDueDateTest {
    @AfterTest fun reset() {
        RulesPack.apply(null)
        SmsParser.setMonthFirstDates(false)
    }

    private val zone = SmsParser.UAE_ZONE
    private fun at(y: Int, m: Int, d: Int): Long = CalendarDate.of(y, m, d).atTime(10, 0).toEpochMillis(zone)
    private fun due(text: String, y: Int, m: Int, d: Int) = SmsParser.yearlessDate(text, at(y, m, d), zone, forward = true)
    private fun stmt(text: String, y: Int, m: Int, d: Int) = SmsParser.yearlessDate(text, at(y, m, d), zone, forward = false)

    // ---- the year rule

    @Test fun a_due_date_later_this_year_is_this_year() {
        assertEquals(CalendarDate.of(2026, 6, 5), due("05-Jun", 2026, 5, 25))
        assertEquals(CalendarDate.of(2026, 6, 5), due("05-Jun", 2026, 6, 5)) // due today
    }

    @Test fun a_due_date_up_to_15_days_past_still_means_this_year() {
        assertEquals(CalendarDate.of(2026, 6, 5), due("05-Jun", 2026, 6, 20)) // 15 days past
        assertEquals(CalendarDate.of(2027, 6, 4), due("04-Jun", 2026, 6, 20)) // 16 days past: the coming one
    }

    @Test fun december_message_with_a_january_due_date_is_next_year() {
        assertEquals(CalendarDate.of(2027, 1, 5), due("05-Jan", 2026, 12, 20))
        assertEquals(CalendarDate.of(2027, 1, 1), due("01-JAN", 2026, 12, 31))
        assertEquals(CalendarDate.of(2026, 12, 28), due("28-DEC", 2026, 12, 20))
    }

    @Test fun january_message_with_a_december_due_date() {
        // 6 days past: a late message about the due date that just passed (last year).
        assertEquals(CalendarDate.of(2026, 12, 28), due("28-Dec", 2027, 1, 3))
        // 24 days past is too long ago: the coming 10 December.
        assertEquals(CalendarDate.of(2027, 12, 10), due("10-Dec", 2027, 1, 3))
    }

    @Test fun a_statement_date_looks_back() {
        assertEquals(CalendarDate.of(2026, 12, 28), stmt("28-Dec", 2027, 1, 3))
        assertEquals(CalendarDate.of(2027, 1, 5), stmt("05-Jan", 2027, 1, 3)) // 2 days ahead: clock slack, same year
        assertEquals(CalendarDate.of(2026, 1, 10), stmt("10-Jan", 2027, 1, 3)) // a week ahead: last year
    }

    @Test fun not_a_real_date_is_not_read() {
        assertNull(due("31-Feb", 2026, 1, 10))
        assertNull(due("30-Feb", 2028, 1, 10))
        // 29 February: only in a leap year, and only within a year of the arrival day.
        assertEquals(CalendarDate.of(2028, 2, 29), due("29-Feb", 2028, 2, 10))
        assertNull(due("29-Feb", 2027, 2, 10))
        assertNull(due("31-13", 2026, 1, 10))
        assertNull(due("12.50", 2026, 1, 10))
        assertNull(due("AED", 2026, 1, 10))
    }

    @Test fun every_written_form() {
        val want = CalendarDate.of(2026, 12, 28)
        for (f in listOf("28-DEC", "28-Dec", "28 Dec", "28Dec", "28/Dec", "28th December", "28 December", "Dec 28", "December 28th", "28/12", "28-12", "28 Dec.")) {
            assertEquals(want, due(f, 2026, 12, 1), f)
        }
        // Ambiguous numeric day and month follow the region, like dates with a year.
        assertEquals(CalendarDate.of(2026, 3, 4), due("04/03", 2026, 2, 1))
        SmsParser.setMonthFirstDates(true)
        assertEquals(CalendarDate.of(2026, 4, 3), due("04/03", 2026, 2, 1))
        assertEquals(CalendarDate.of(2026, 12, 28), due("28/12", 2026, 12, 1)) // unambiguous either way
    }

    // ---- through a reading rule ({DUE} token)

    private val statementRule = rule(
        "Dubai Islamic Bank", "test-yearless-due",
        """payment is due on\s+{DUE}\s*,\s*outstanding amount is\s+{CUR}\s*{TOTAL}""", type = "PAYMENT", cardType = "CREDIT", kind = "STATEMENT",
    )

    private fun withRule(r: String = statementRule) = P28.apply(file(legacy = "\"rules\":[$r]"))

    @Test fun a_rule_with_due_reads_every_year_less_form() {
        withRule()
        for (f in listOf("28-DEC", "28 Dec", "Dec 28", "28th December", "28/12", "28-12")) {
            val r = SmsParser.parseAsBank("Dubai Islamic Bank", "Your card payment is due on $f, outstanding amount is AED 1,234.56", at(2026, 12, 1), zone)
            assertIs<ParseResult.Statement>(r, f)
            assertEquals(CalendarDate.of(2026, 12, 28), r.statement.dueDate, f)
            assertEquals(Decimal("1234.56"), r.statement.statementBalance)
        }
    }

    @Test fun dates_with_a_year_read_exactly_as_before() {
        withRule()
        for ((f, want) in listOf(
            "28-DEC-2026" to CalendarDate.of(2026, 12, 28), "28/12/2026" to CalendarDate.of(2026, 12, 28), "28 Dec 2027" to CalendarDate.of(2027, 12, 28),
            "Dec 28, 2025" to CalendarDate.of(2025, 12, 28), "28Dec26" to CalendarDate.of(2026, 12, 28),
        )) {
            // Arrival in another year on purpose: a written year always wins.
            val r = SmsParser.parseAsBank("Dubai Islamic Bank", "Your card payment is due on $f, outstanding amount is AED 10.00", at(2030, 1, 1), zone)
            assertIs<ParseResult.Statement>(r, f)
            assertEquals(want, r.statement.dueDate, f)
        }
    }

    @Test fun look_alikes_are_never_read_as_a_year_less_date() {
        withRule()
        for (f in listOf("12.50", "10:30", "28-12-", "05-Jun 2027", "05-Jun, 2027", "1234", "31-Feb")) {
            val r = SmsParser.parseAsBank("Dubai Islamic Bank", "Your card payment is due on $f, outstanding amount is AED 10.00", at(2026, 12, 1), zone)
            assertFalse(r is ParseResult.Statement && r.ruleId?.contains("test-yearless-due") == true, "$f -> $r")
            assertFalse(r is ParseResult.Ignored, "$f must not be hidden: $r")
        }
    }

    // ---- Sharjah Islamic Bank card dues (rule NOT in the shipped pack: the candidate is tested here only)

    /** The candidate rule for the rules file once phones run 2.9.1 (see the 2.9.1 parser report). Uses {CARD}: the last 4 digits. */
    private val sibCandidate = rule(
        "Sharjah Islamic Bank", "sib-card-due-yearless-candidate",
        """Card ending with\s+{CARD}\s+payment is due on\s+{DUE}\s*,\s*outstanding amount is\s+{CUR}\s*{TOTAL}\s*,\s*minimum payment due is\s+{ANYCUR}\s*{MIN}""",
        type = "PAYMENT", cardType = "CREDIT", kind = "STATEMENT",
    )

    private fun sib(card: String, due: String = "05-Jun") =
        "Covered Card ending with $card payment is due on $due,outstanding amount is AED 1,234.56, minimum payment due is AED 100.00. " +
            "Ensure paying before $due to avoid deducting any amount under commitment to donate."

    @Test fun sharjah_islamic_card_dues_read_as_a_statement_with_the_candidate_rule() {
        withRule(sibCandidate)
        for ((card, key) in listOf("12345678" to "5678", "1234" to "1234", "XXXX5678" to "5678")) {
            val r = SmsParser.parse("SIB", sib(card), at(2026, 5, 25), zone)
            assertIs<ParseResult.Statement>(r, card)
            val s = r.statement
            assertEquals("Sharjah Islamic Bank", s.bank)
            assertEquals(key, s.cardLast4, "card $card") // the same last-4 key form as the other Sharjah Islamic rules ({CARD})
            assertEquals(CardType.CREDIT, s.cardType)
            assertEquals(Decimal("1234.56"), s.statementBalance)
            assertEquals(Decimal("100.00"), s.minimumDue)
            assertEquals("AED", s.currency)
            assertEquals(CalendarDate.of(2026, 6, 5), s.dueDate)
        }
        // A December notice for a January due date.
        val dec = SmsParser.parse("SIB", sib("12345678", "05-Jan"), at(2026, 12, 28), zone)
        assertIs<ParseResult.Statement>(dec)
        assertEquals(CalendarDate.of(2027, 1, 5), dec.statement.dueDate)
    }

    @Test fun without_the_rule_the_sharjah_islamic_notice_stays_in_needs_review() {
        // Never hidden, never read with a guessed date: it waits for the rule (Rule Zero).
        val r = SmsParser.parse("SIB", sib("12345678"), at(2026, 5, 25), zone)
        assertIs<ParseResult.Failed>(r)
        assertTrue(r.bank == "Sharjah Islamic Bank")
    }
}
