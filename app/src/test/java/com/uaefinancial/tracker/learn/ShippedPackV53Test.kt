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
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

/** 1 Dec 2026 (11:23 slot). Pack v53: 5 narrow ignores (HDFC AutoPay reminder 2nd wording, UPI collect requests x2, Flipkart refund-processed notice, Airtel Axis advert) and 2 readings (ICICI card refund credited, Wio subscription fee), each with a look-alike that must stay unchanged. */
class ShippedPackV53Test {
    private val file = listOf(File("../rules/pack.json"), File("rules/pack.json")).first { it.exists() }
    private val zone = SmsParser.UAE_ZONE
    private val received = 1_795_000_000_000L

    @BeforeTest fun load() {
        val out = RulesPack.parse(file.readText(), currentVersion = 4)
        assertIs<RulesPack.Outcome.Ok>(out, (out as? RulesPack.Outcome.Rejected)?.reason)
        assertTrue(out.pack.extRejected == null, "ext rejected: ${out.pack.extRejected}")
        assertTrue(out.pack.version >= 53)
        RulesPack.apply(out.pack)
    }
    @AfterTest fun reset() { RulesPack.apply(null) }

    private fun read(bank: String, body: String) = SmsParser.parseAsBank(bank, body, received, zone)

    @Test fun noticesAreHidden() {
        val notices = listOf(
            "HDFC Bank" to "AutoPay Reminder! Your Credit Card 5678 bill Amt: Rs.1,250.00 Will be deducted from HDFC Bank A/c XX1234 On 05/AUG/2027 Ignore if paid.Queries?Ask EVA https://example.com/x",
            "HDFC Bank" to "AutoPay Reminder! Your Credit Card 5678 bill Amt: Rs.980.00 Will be deducted from HDFC Bank A/c XX1234 On 05/APR/2027 Ignore if paid.Queries?Ask EVA https://example.com/x",
            "Other" to "NETFLIX has requested money from you on 05 Dec.Rs.499.00 will be debited from your account on approving the request - https://example.com/p",
            "Other" to "Prepaid Recharges has requested money from you on 05 Dec.Rs.99.00 will be debited from your account on approving the request - https://example.com/p",
            "ICICI Bank" to "AIRBNB has requested money through Google-pay. On approval, Rs.2,500.00 will be debited from your Bank Account-ICICI Bank.",
            "Axis Bank" to "AIRBNB has requested money from you on Google Pay. On approving the request, Rs.2,500.00 will be debited from your A/c - Axis Bank",
            "Other" to "Refund Processed: Refund of Rs.1,499.00 for your Flipkart order of Apple iPhone 15 (Black... is successfully processed to HDFC CREDIT card 1234 and will be credited by 05-Dec-2026.",
            "Other" to "Refund Processed: Refund of Rs.899.00 for your Flipkart order of Samsung Galaxy S23 128GB ... is successfully processed to ICICI CREDIT card 5678 and will be credited by 06-Dec-2026.",
            "Axis Bank" to "REMINDER: Airtel Axis Bank Credit Card is waiting for 9876543210 . 1. Get Credit limit - up to Rs.5,00,000 2. Annual cashback up to Rs.5,000 3. Save 10% on Airtel Bills & Recharges Click https://example.com/x",
            "Axis Bank" to "REMINDER 9876543210 : Credit Card with cashback up to Rs.5,000 is waiting for you! Enjoy credit limit up to Rs.3,00,000 with Airtel Axis Bank Credit Card. Click now https://example.com/x",
        )
        for ((bank, body) in notices) assertIs<ParseResult.Ignored>(read(bank, body), "got ${read(bank, body)} for $body")
    }

    @Test fun realMoneyLookAlikesAreNotIgnored() {
        val bodies = listOf(
            "HDFC Bank" to "Rs.1,250.00 has been debited from HDFC Bank A/c XX1234 on 05/AUG/2027 for Credit Card 5678 bill. Ignore if paid",
            "HDFC Bank" to "Rs.499.00 has been debited from your account on 05-12-26 via UPI to NETFLIX. Avl Bal Rs.900.00",
            "ICICI Bank" to "Rs.2,500.00 debited from your Bank Account-ICICI Bank on 05-12-26 UPI to AIRBNB via Google-pay. Avl Bal Rs.9,000.00",
            "HDFC Bank" to "Refund of Rs.1,499.00 credited to your HDFC Bank Credit Card XX1234 on 05-Dec-2026. Total due Rs.2,000.00",
            "Axis Bank" to "Spent Rs.500.00 on Airtel Axis Bank Credit Card XX1234 at AMAZON on 01-12-26. Avl limit Rs.9,000.00",
        )
        for ((bank, b) in bodies) assertFalse(read(bank, b) is ParseResult.Ignored, "ignored: $b")
    }

    @Test fun iciciRefundCreditedIsReadAsRefund() {
        val r = read("ICICI Bank", "IND*AMAZON refund of INR 1,234.00 credited to ICICI Bank Credit Card XX4321 on 29-Nov-2026. Revised total due INR 5,000.00, minimum due INR 250.00")
        assertIs<ParseResult.Transaction>(r, "got $r")
        assertEquals("pack:icici-card-refund-credited-20261201", r.ruleId)
        assertEquals(TxnType.REFUND, r.txn.type)
        assertEquals("1234.00", r.txn.amount.toPlainString()); assertEquals("INR", r.txn.currency)
        assertEquals("4321", r.txn.cardLast4); assertEquals("IND*AMAZON", r.txn.merchant)
        // look-alikes: the existing reversal rule and a purchase are not taken by the new rule
        val rev = read("ICICI Bank", "Reversal of INR 500.00 credited to ICICI Bank Credit Card XX4321 on 29-Nov-2026")
        assertIs<ParseResult.Transaction>(rev, "got $rev"); assertEquals("pack:icici-card-reversal", rev.ruleId)
        val buy = read("ICICI Bank", "INR 500.00 spent on ICICI Bank Credit Card XX4321 on 29-Nov-26 at AMAZON. Avl Limit: INR 9,000.00")
        assertFalse(buy is ParseResult.Transaction && buy.ruleId.contains("refund-credited"), "got $buy")
    }

    @Test fun wioSubscriptionFeeIsReadAsDebit() {
        val r = read("Wio", "Success. Your AED 49.00 subscription fee for December has been processed. Maintain your average balance to avoid charges next month.")
        assertIs<ParseResult.Transaction>(r, "got $r")
        assertEquals("pack:wio-subscription-fee-processed-20261201", r.ruleId)
        assertEquals(TxnType.PURCHASE, r.txn.type)
        assertEquals("49.00", r.txn.amount.toPlainString()); assertEquals("AED", r.txn.currency)
        assertEquals("Wio subscription fee", r.txn.merchant); assertTrue(r.txn.accountNotNamed)
        val other = read("Wio", "Your AED 49.00 subscription fee for December has been refunded to your account.")
        assertFalse(other is ParseResult.Transaction && other.ruleId.contains("subscription-fee-processed"), "got $other")
    }
}
