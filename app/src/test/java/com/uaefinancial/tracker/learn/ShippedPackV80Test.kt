package com.uaefinancial.tracker.learn

import com.uaefinancial.tracker.parser.ParseResult
import com.uaefinancial.tracker.parser.RulesPack
import com.uaefinancial.tracker.parser.SmsParser
import com.uaefinancial.tracker.parser.TxnType
import java.io.File
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull

/** 13 Dec 2026 (accuracy loop, v80). ADCB card use whose time is glued to "at": the shop was not read. Values are invented. */
class ShippedPackV80Test {
    private val file = listOf(File("../rules/pack.json"), File("rules/pack.json")).first { it.exists() }
    private val rule = "pack:adcb-card-used-glued-at-20261213"

    @BeforeTest fun load() {
        val out = RulesPack.parse(file.readText(), currentVersion = 4)
        assertIs<RulesPack.Outcome.Ok>(out, (out as? RulesPack.Outcome.Rejected)?.reason)
        assertNull(out.pack.extRejected)
        RulesPack.apply(out.pack)
    }
    @AfterTest fun reset() { RulesPack.apply(null) }

    private fun read(bank: String, body: String) = SmsParser.parseAsBank(bank, body, 1_797_154_200_000L, SmsParser.UAE_ZONE)

    private fun used(money: String, gap: String = "") =
        "Congratulations on the first usage of your ADCB Credit Card with Apple Pay. Your Cr.Card XXXX1234 was used for " +
            "$money on 13/12/2026 13:29:05${gap}at SAMPLE MARKET,DUBAI- AE. Avl.Cr.limit is now AED 5,000.00."

    @Test fun shopAmountAndCardAreRead() {
        for (body in listOf(used("AED 120.00"), used("AED 120.00", " "))) {
            val r = read("ADCB", body)
            assertIs<ParseResult.Transaction>(r)
            assertEquals(rule, r.ruleId)
            assertEquals(TxnType.PURCHASE, r.txn.type)
            assertEquals("1234", r.txn.cardLast4)
            assertEquals("120.00", r.txn.amount.toPlainString())
            assertEquals("AED", r.txn.currency)
            assertEquals("SAMPLE MARKET", r.txn.merchant)
            assertEquals("5000.00", r.txn.availableLimit?.toPlainString())
        }
    }

    @Test fun writtenCurrencyIsKept() {
        for (code in listOf("SAR", "USD", "EUR", "GBP", "INR", "PKR", "KWD")) {
            val r = read("ADCB", used("$code 12.00"))
            assertIs<ParseResult.Transaction>(r)
            assertEquals(code, r.txn.currency)
        }
    }

    @Test fun refundAndOtherBanksDoNotUseTheRule() {
        val refund = read("ADCB", "AED 120.00 has been refunded to your debit card XXXX1234 on 13/12/2026 13:29:05by SAMPLE MARKET,DUBAI- AE. The amount will be credited")
        assertIs<ParseResult.Transaction>(refund)
        assertEquals(TxnType.REFUND, refund.txn.type)
        val other = read("FAB", used("AED 120.00"))
        assertEquals(false, (other as? ParseResult.Transaction)?.ruleId == rule)
    }
}
