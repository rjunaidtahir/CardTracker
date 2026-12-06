package com.uaefinancial.tracker.parser

import com.uaefinancial.tracker.core.Decimal
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * 2.9.1 item 11: an amount next to a currency code or sign that is not on the app's list is never hidden as
 * "Informational (no amount)"; it stays in Needs review with "Currency not recognised" and the code. Known currencies read
 * exactly as before. All values are invented ("QQZ" and "JJW" are not currencies).
 */
class UnknownCurrencyTest {
    private val now = 1_780_000_000_000L

    @AfterTest fun reset() { SmsParser.setHomeCurrency("AED"); RulesPack.apply(null) }

    private fun parse(bank: String, body: String) = SmsParser.parseAsBank(bank, body, now, SmsParser.UAE_ZONE)

    @Test fun an_unknown_code_keeps_the_message_in_needs_review() {
        for ((body, code) in listOf(
            "Your account XXXX1234 was debited with QQZ 1,250.00 on 05/12/2026." to "QQZ",
            "Purchase of 99.50 QQZ at SOME SHOP with card ending 1234." to "QQZ",
            "QQZ 500 debited from A/C XXXXXX1234 to RAVI Ref:123456789012" to "QQZ",
            "JJW 12.500 credited to your account 1234" to "JJW",
        )) {
            val r = parse("Emirates NBD", body)
            assertIs<ParseResult.Failed>(r, body)
            assertEquals(Stage.UNKNOWN_CURRENCY, r.stage, body)
            assertEquals(code, r.unknownCurrency, body)
            assertTrue(r.reason.startsWith(SmsParser.CURRENCY_NOT_RECOGNISED), r.reason)
        }
    }

    @Test fun the_same_holds_for_every_kind_of_bank() {
        val body = "Your account XXXX1234 was debited with QQZ 1,250.00 on 05/12/2026."
        for (bank in listOf("FAB", "ADCB", "Mashreq", "Wio", "HSBC", "Dubai Islamic Bank")) {
            val r = parse(bank, body)
            assertFalse(r is ParseResult.Ignored, "$bank: $r")
        }
    }

    @Test fun an_unknown_currency_sign_is_reported_by_its_code_point() {
        // U+20BF (bitcoin sign) is not on the currency list.
        val r = parse("Emirates NBD", "Card ending 1234 was used for ₿ 0.50 at SOME SHOP")
        assertIs<ParseResult.Failed>(r)
        assertEquals("U+20BF", r.unknownCurrency)
    }

    @Test fun an_unknown_code_beside_a_known_balance_is_not_hidden_as_a_balance_update() {
        val r = parse("Emirates NBD", "QQZ 75.00 spent. Available balance AED 1,000.00")
        assertFalse(r is ParseResult.Ignored, r.toString())
    }

    @Test fun capital_words_masks_and_dates_are_not_unknown_codes() {
        for (t in listOf(
            "Your OTP for login is ready. REF 123456",
            "Dear customer, A/C XXX1234 statement is ready",
            "Call us on 800 1234. Valid till DEC 2026",
            "UPI 123456789012 registration done",
            "Your card 1234 is blocked. Visit www.bank.ae",
            "Your request no 12345 is closed",
        )) assertNull(SmsParser.unknownCurrencyIn(t), t)
        // A plain whole number next to capital letters is only an amount when the message speaks of money.
        assertNull(SmsParser.unknownCurrencyIn("Your ABC 1234 order is on the way"))
    }

    @Test fun informational_messages_without_any_amount_are_still_hidden() {
        val r = parse("Emirates NBD", "Dear Customer, your new card has been dispatched. Call 800 1234 for help.")
        assertIs<ParseResult.Ignored>(r)
        assertEquals("Informational (no amount)", r.reason)
    }

    @Test fun known_currencies_read_exactly_as_before() {
        for ((code, amt) in listOf("AED" to "45.50", "INR" to "1,250.00", "SAR" to "99.00", "GBP" to "12.30", "USD" to "7.99", "KWD" to "12.500", "PKR" to "5,000.00", "EUR" to "20.00")) {
            val r = parse("Emirates NBD", "Your Credit Card ending 1234 was used for $code $amt at SOME SHOP on 05-12-2026")
            assertFalse(r is ParseResult.Failed && r.stage == Stage.UNKNOWN_CURRENCY, "$code: $r")
            assertFalse(r is ParseResult.Ignored, "$code: $r")
            if (r is ParseResult.Transaction) {
                assertEquals(code, r.txn.currency)
                assertEquals(SmsParser.parseAmount(amt, code), r.txn.amount)
            }
        }
        // Abbreviations and symbols the list knows.
        for ((written, code) in listOf("Rs." to "INR", "SR" to "SAR", "£" to "GBP", "$" to "USD", "₹" to "INR", "Dhs" to "AED")) {
            assertNull(SmsParser.unknownCurrencyIn("Your card ending 1234 was used for $written 100.00 at SOME SHOP"), written)
        }
        assertNull(SmsParser.unknownCurrencyIn("AED 1,234.56 debited"))
        assertEquals(Decimal("1234.56"), SmsParser.parseAmount("1,234.56", "AED"))
    }
}
