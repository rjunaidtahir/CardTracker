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
import kotlin.test.assertTrue

/**
 * 30 Nov 2026 (15:23 run). Pack v48: one reading rule, from ONE loose-masked report (2.8/e8): DIB
 * "has been drawn from A/C No. ... as PYMT OF CUST LIAB UNDER LS" (debit, account, amount; no merchant in the message).
 */
class ShippedPackV48Test {
    private val file = listOf(File("../rules/pack.json"), File("rules/pack.json")).first { it.exists() }
    private val zone = SmsParser.UAE_ZONE
    private val received = 1_795_000_000_000L
    private val dib = "Dubai Islamic Bank"

    @BeforeTest fun load() {
        val out = RulesPack.parse(file.readText(), currentVersion = 4)
        assertIs<RulesPack.Outcome.Ok>(out, (out as? RulesPack.Outcome.Rejected)?.reason)
        assertTrue(out.pack.extRejected == null, "ext rejected: ${out.pack.extRejected}")
        assertTrue(out.pack.version >= 48)
        RulesPack.apply(out.pack)
    }
    @AfterTest fun reset() { RulesPack.apply(null) }

    private fun read(bank: String, body: String) = SmsParser.parseAsBank(bank, body, received, zone)

    @Test fun dibLiabilityPaymentIsReadAsDebit() {
        for (bal in listOf("1.56", "34.56", "1,234.56", "12,345.56")) {
            val r = read(dib, "AED 2,150.00 has been drawn from A/C No. 123-654321XXXX-02 as PYMT OF CUST LIAB UNDER LS. Available balance is $bal")
            assertIs<ParseResult.Transaction>(r, "got $r")
            assertEquals("pack:dib-drawn-liability-payment-20261130", r.ruleId)
            assertEquals(TxnType.PURCHASE, r.txn.type)
            assertEquals("2150.00", r.txn.amount.toPlainString()); assertEquals("AED", r.txn.currency)
            assertEquals("21XXXX02", r.txn.cardLast4); assertEquals("Liability payment", r.txn.merchant)
        }
    }

    @Test fun lookAlikesAreNotReadByTheNewRule() {
        fun notNew(bank: String, body: String) {
            val r = read(bank, body)
            assertTrue(!(r is ParseResult.Transaction && r.ruleId.endsWith("dib-drawn-liability-payment-20261130")), "got $r for $body")
        }
        // a credit with the same words
        notNew(dib, "AED 500.00 has been credited to A/C No. 123-123456XXXX-01 as PYMT OF CUST LIAB UNDER LS. Available balance is 1,234.56")
        // extra words after the reason
        notNew(dib, "AED 500.00 has been drawn from A/C No. 123-123456XXXX-01 as PYMT OF CUST LIAB UNDER LS FEES. Available balance is 1,234.56")
        // other bank
        notNew("ADIB", "AED 500.00 has been drawn from A/C No. 123-123456XXXX-01 as PYMT OF CUST LIAB UNDER LS. Available balance is 1,234.56")
        // existing DIB readings unchanged
        val own = read(dib, "AED 3.15 has been drawn from A/C No. 123-123456XXXX-01 as OWN ACCOUNT TRNSFER. Available balance is 1,234.56")
        assertIs<ParseResult.Transaction>(own); assertEquals("pack:dib-drawn-own-transfer-20261129", own.ruleId)
        val fees = read(dib, "AED 3.15 has been drawn from A/C No. 123-123456XXXX-01 as PROCESSING FEES. Available balance is 1,234.56")
        assertIs<ParseResult.Transaction>(fees); assertEquals("pack:dib-drawn-fees-20261126", fees.ruleId)
        val bill = read(dib, "AED 120.00 has been drawn from A/C No. 123-123456XXXX-01 as ETISALAT PAYMENT. Available balance is 1,234.56")
        assertIs<ParseResult.Transaction>(bill); assertEquals("pack:dib-drawn-bill-payment-20261126", bill.ruleId)
    }
}
