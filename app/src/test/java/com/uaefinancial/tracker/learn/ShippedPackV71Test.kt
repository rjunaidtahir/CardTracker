package com.uaefinancial.tracker.learn

import com.uaefinancial.tracker.parser.ParseResult
import com.uaefinancial.tracker.parser.RulesPack
import com.uaefinancial.tracker.parser.SmsParser
import java.io.File
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** 8 Dec 2026 (11:23 loop). Pack v71: Wio "with Own AED funds" payment, two notice ignores, gated ask entries, category words. Values are invented. */
class ShippedPackV71Test {
    private val file = listOf(File("../rules/pack.json"), File("rules/pack.json")).first { it.exists() }

    @BeforeTest fun load() {
        val out = RulesPack.parse(file.readText(), currentVersion = 4)
        assertIs<RulesPack.Outcome.Ok>(out, (out as? RulesPack.Outcome.Rejected)?.reason)
        assertNull(out.pack.extRejected)
        RulesPack.apply(out.pack)
    }
    @AfterTest fun reset() { RulesPack.apply(null) }

    private fun read(bank: String, body: String) = SmsParser.parseAsBank(bank, body, 1_796_000_000_000L, SmsParser.UAE_ZONE)
    private fun txn(bank: String, body: String): com.uaefinancial.tracker.parser.ParsedTransaction {
        val r = read(bank, body); assertIs<ParseResult.Transaction>(r, "got $r"); return r.txn
    }
    private fun ruleOf(bank: String, body: String): String? = (read(bank, body) as? ParseResult.Transaction)?.ruleId
    private val own = "pack:wio-payment-was-done-own-aed-funds-20261208"

    @Test fun wioOwnFundsPaymentIsADebitCardPurchaseWhateverTheCurrency() {
        for ((cur, amt, exp) in listOf(Triple("AED", "85.00", "85.00"), Triple("USD", "12.50", "12.50"), Triple("EUR", "30.00", "30.00"), Triple("GBP", "9.99", "9.99"), Triple("SAR", "100.00", "100.00"), Triple("INR", "1,50,000.00", "150000.00"), Triple("PKR", "5,000.00", "5000.00"))) {
            val body = "Payment of $cur $amt was done at The rally club llc using your Wio Personal card 1234 with Own AED funds"
            val t = txn("Wio", body)
            assertEquals("PURCHASE", t.type.name); assertEquals("DEBIT", t.cardType.name); assertEquals("OUT", t.direction.name)
            assertEquals(cur, t.currency); assertEquals(exp, t.amount.toString()); assertEquals("1234", t.cardLast4)
            assertEquals("The rally club llc", t.merchant); assertEquals(own, ruleOf("Wio", body))
        }
        val two = txn("Wio", "Payment of USD 12.00 (AED 44.07) was done at Park Hyatt Vendome using your Wio Personal card 1234 with Own AED funds")
        assertEquals("USD", two.currency); assertEquals("12.00", two.amount.toString()); assertEquals("Park Hyatt Vendome", two.merchant); assertEquals("DEBIT", two.cardType.name)
    }

    @Test fun wioOtherFundingAndOtherWordingsAreNotThisRule() {
        assertTrue(ruleOf("Wio", "Payment of AED 85.00 (AED 85.00) was done at Noon using your Wio Personal card 1234 with Credit money") != own)
        assertTrue(ruleOf("Other", "Payment of AED 85.00 was done at Noon using your Wio Personal card 1234 with Own AED funds") != own)
        assertEquals("pack:wio-payment-was-done-lounge-20261123", ruleOf("Wio", "Payment of AED 80.00 was done at Jazz Lounge Spa using your Wio Personal card 1234 with Own AED funds"))
        assertEquals("REFUND", txn("Wio", "Payment of AED 85.00 at Noon was cancelled and the amount has been credited back to your Wio Personal card ending with 1234").type.name)
        assertEquals("pack:wio-card-payment-two-amounts-20261123", ruleOf("Wio", "✅ card payment. AED 85.00 (AED 85.00) at La tabatiere using your Wio Personal card 1234 with Own AED funds"))
    }

    @Test fun noticesAreIgnored() {
        assertIs<ParseResult.Ignored>(read("Other", "Dear Customer, due to a technical issue, you may have received an incorrect SMS from the Bank regarding an overdue payment of AED 150.00 on your Credit Card. Please disregard the message and we apologize for the inconvenience."))
        assertIs<ParseResult.Ignored>(read("Other", "The payment of your Emirates Islamic card starting with 123456* is overdue. Please pay the minimum amount of AED 250.00 or more to regularize your card payment. Thank you."))
    }

    @Test fun nearestRealMessagesAreNotHidden() {
        assertTrue(read("Other", "Dear Customer, due to a technical issue, you may have received an incorrect SMS from the Bank regarding an overdue payment of AED 150.00 on your Credit Card. Please disregard the message and we apologize for the inconvenience. Your card ending 1234 was debited AED 50.00 at SHOP.") !is ParseResult.Ignored)
        assertTrue(read("Other", "The payment of your Emirates Islamic card starting with 123456* is overdue. Please pay the minimum amount of AED 250.00 or more to regularize your card payment. Thank you. Your card ending 1234 was debited AED 50.00 at SHOP.") !is ParseResult.Ignored)
        assertTrue(read("Emirates Islamic", "Dear Customer, your credit card ending 1234 was used for AED 45.50 at NOON on 07-12-2026. Available limit AED 9,000.00") !is ParseResult.Ignored)
        assertTrue(read("Emirates Islamic", "Payment of AED 500.00 received on your card ending 1234. Thank you.") !is ParseResult.Ignored)
    }

    @Test fun gatedAskEntriesAreLoadedAndOlderFieldsUnchanged() {
        val fields = RulesPack.ask.flatMap { it.fields }.toSet()
        assertTrue(fields.containsAll(listOf("fullerWords", "layout", "currency", "dateShape", "accountForm", "senderId", "localEvidence")), fields.toString())
    }
}
