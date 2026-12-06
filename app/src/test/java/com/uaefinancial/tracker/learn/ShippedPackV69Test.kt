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
import kotlin.test.assertTrue

/** 7 Dec 2026. Pack v69: nine owner-reviewed rules plus the Wio Family advert ignore and the PNB UPI merchant read. Values are invented. */
class ShippedPackV69Test {
    private val file = listOf(File("../rules/pack.json"), File("rules/pack.json")).first { it.exists() }

    @BeforeTest fun load() {
        val out = RulesPack.parse(file.readText(), currentVersion = 4)
        assertIs<RulesPack.Outcome.Ok>(out, (out as? RulesPack.Outcome.Rejected)?.reason)
        RulesPack.apply(out.pack)
    }
    @AfterTest fun reset() { RulesPack.apply(null) }

    private fun read(bank: String, body: String) = SmsParser.parseAsBank(bank, body, 1_796_000_000_000L, SmsParser.UAE_ZONE)
    private fun txn(bank: String, body: String): com.uaefinancial.tracker.parser.ParsedTransaction {
        val r = read(bank, body); assertIs<ParseResult.Transaction>(r, "got $r"); return r.txn
    }
    private fun ruleOf(bank: String, body: String): String? { val r = read(bank, body); return (r as? ParseResult.Transaction)?.ruleId }

    @Test fun hdfcUpiAmountSentIsAnAccountDebit() {
        val body = "Amt Sent Rs.500.00 From HDFC Bank A/C x1234 To RAVI On 05-12 Ref 123456789012"
        val t = txn("HDFC Bank", body)
        assertEquals("TRANSFER_OUT", t.type.name); assertEquals("INR", t.currency); assertEquals("500.00", t.amount.toString())
        assertEquals("ACCOUNT", t.cardType.name); assertEquals("RAVI", t.merchant); assertEquals("1234", t.cardLast4)
    }
    @Test fun adcbDirectDebitIsAnAccountDebit() {
        val t = txn("ADCB", "Direct debit payment of AED 500.00 for DEWA. has been honored. DDA ref: 12345678901234567890123")
        assertEquals("PURCHASE", t.type.name); assertEquals("ACCOUNT", t.cardType.name); assertEquals("DEWA", t.merchant); assertEquals("500.00", t.amount.toString())
    }
    @Test fun cbdDebitCardPurchaseReadsMerchantAndCard() {
        val t = txn("CBD", "AED 45.00 has been debited from account 1234567 using debit card 4567 at THE TAP HOUSE RESTAU on 05-12-2026 14:22. Your balance is AED 900.00.")
        assertEquals("DEBIT", t.cardType.name); assertEquals("4567", t.cardLast4); assertEquals("THE TAP HOUSE RESTAU", t.merchant)
    }
    @Test fun emiratesIslamicDoubleColonPurchase() {
        val t = txn("Emirates Islamic", "Credit Card Purchase Card Ending: : 1234 At: AMAZON.AE, Dubai Amount: AED 99.00 Date: 05-12-2026, 14:22 Available Limit: AED 4,000.00")
        assertEquals("CREDIT", t.cardType.name); assertEquals("1234", t.cardLast4); assertEquals("99.00", t.amount.toString())
    }
    @Test fun pnbMandateCreditIsMoneyIn() {
        val t = txn("Punjab National Bank", "Rs. 1,000.00 debited from your a/c XXXXXX1234 in HSBC BANK to credit your a/c XXXXXX5678 with us as per given mandate. -PNB")
        assertEquals("TRANSFER_IN", t.type.name); assertEquals("INR", t.currency); assertEquals("5678", t.cardLast4)
    }
    @Test fun sabArabicOnlinePurchase() {
        val t = txn("SAB", "شراء عبر الإنترنت باستخدام بطاقة الأول Mastercard Alfursan الائتمانية (1234) بمبلغ SAR 50.00 لدى AMAZON الرصيد: SAR 900.00")
        assertEquals("SAR", t.currency); assertEquals("1234", t.cardLast4); assertEquals("AMAZON", t.merchant)
    }
    @Test fun pnbUpiDebitKeepsTheAccountFormAndReadsTheShop() {
        for (body in listOf(
            "A/c XXXXX12345 debited Rs. 250.00 Dt 05-12-26 14:22:10 to NEW DROPS 1 thru UPI:123456789012.Bal Rs. 5,000.00 Not u?Fwd this SMS to 7308080123 to block UPI.-PNB",
            "A/c XXXXX12345 debited Rs. 250.00 Dt 05-12-26 14:22:10to NEW DROPS 1 thru UPI:123456789012.Bal Rs. 5,000.00 Not u?Fwd this SMS to 7308080123 to block UPI.-PNB")) {
            val t = txn("Punjab National Bank", body)
            assertEquals("NEW DROPS 1", t.merchant); assertEquals("2345", t.cardLast4); assertEquals("250.00", t.amount.toString()); assertEquals("INR", t.currency)
        }
        val credit = txn("Punjab National Bank", "A/c XXXXX12345 credited Rs. 250.00 Dt 05-12-26 14:22:10 from RAVI thru UPI:123456789012.Bal Rs. 5,000.00")
        assertEquals("TRANSFER_IN", credit.type.name); assertEquals("2345", credit.cardLast4)
    }

    @Test fun noticesAreIgnored() {
        assertIs<ParseResult.Ignored>(read("ADCB", "You have exceeded the credit limit on your card, Over limit fee of AED 50.00 applies. Please make an immediate payment to regularize your card."))
        assertIs<ParseResult.Ignored>(read("Other", "Reminder for Credit Card Payment Card Starting: 456789 Due Date: 05/Jun/26 Minimum Amount Due: AED 100.00 Amount to be paid to avoid charges: AED 1,000.00 Please pay on or before due date to avoid commitment to donate amount."))
        assertIs<ParseResult.Ignored>(read("SALIK", "Your outstanding amount on account 12345678 is AED 25.00. Please make the payment before 12-12-2026 to avoid violations: http://x.ae"))
        assertIs<ParseResult.Ignored>(read("Wio", "Open the door for your family. Invite someone to Wio Family today for a chance at AED 1,000. Complete every Christmas calendar challenge this month for a chance at AED 5,000."))
    }

    @Test fun lookAlikesAreNotHidden() {
        val credit = read("Wio", "You received AED 1,000 from your family member. Your balance is AED 5,000.")
        assertIs<ParseResult.Transaction>(credit); assertEquals("TRANSFER_IN", credit.txn.type.name)
        // A card payment confirmation is money and must never be swallowed by the reminder ignore.
        val pay = read("Other", "Payment towards Credit Card Amount: AED 1,500.00 From Account 1234567890123 Date: 05-12-2026 10:15:00 Available Balance: AED 9,000.00")
        assertTrue(pay !is ParseResult.Ignored, "got $pay")
    }
}
