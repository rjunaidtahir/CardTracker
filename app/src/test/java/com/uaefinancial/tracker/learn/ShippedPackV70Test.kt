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

/** 7 Dec 2026 (21:21 loop). Pack v70: Al Hilal amount-first transfer, Liv transfer received, four notice ignores. Values are invented. */
class ShippedPackV70Test {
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
    private fun ruleOf(bank: String, body: String): String? = (read(bank, body) as? ParseResult.Transaction)?.ruleId

    @Test fun alHilalAmountFirstTransferIsMoneyOutWhateverTheCurrency() {
        for ((cur, amt, exp) in listOf(Triple("AED", "2,450.00", "2450.00"), Triple("USD", "12.50", "12.50"), Triple("SAR", "100.00", "100.00"), Triple("PKR", "5,000.00", "5000.00"), Triple("INR", "1,50,000.00", "150000.00"))) {
            val t = txn("Al Hilal", "Transfer of $amt $cur to NOVA TRADING LLC from account ending with 4321. New balance: 7,100.00 $cur.")
            assertEquals("TRANSFER_OUT", t.type.name); assertEquals("ACCOUNT", t.cardType.name); assertEquals(cur, t.currency)
            assertEquals(exp, t.amount.toString()); assertEquals("4321", t.cardLast4); assertEquals("NOVA TRADING LLC", t.merchant)
            assertEquals("pack:alhilal-transfer-out-amount-first-20261207", ruleOf("Al Hilal", "Transfer of $amt $cur to NOVA TRADING LLC from account ending with 4321. New balance: 7,100.00 $cur."))
        }
    }
    @Test fun alHilalLookAlikesStayAsTheyWere() {
        // Currency first keeps its older rule; another label is not read by this rule; an unknown currency stays unread; the opposite direction is not this rule.
        assertEquals("pack:alhilal-transfer-out-20261126", ruleOf("Al Hilal", "Transfer of AED 2,450.00 to NOVA TRADING LLC from account ending with 4321. New balance: AED 7,100.00."))
        assertTrue(ruleOf("Other", "Transfer of 2,450.00 AED to NOVA TRADING LLC from account ending with 4321. New balance: 7,100.00 AED.") != "pack:alhilal-transfer-out-amount-first-20261207")
        assertTrue(read("Al Hilal", "Transfer of 15.00 XYZ to X from account ending with 4321. New balance: 3,000.00 XYZ.") !is ParseResult.Ignored)
        assertTrue(ruleOf("Al Hilal", "Transfer of 2,450.00 AED from NOVA TRADING LLC to account ending with 4321. New balance: 7,100.00 AED.") != "pack:alhilal-transfer-out-amount-first-20261207")
    }

    @Test fun livTransferredToYourAccountIsMoneyIn() {
        for (cur in listOf("AED", "USD", "GBP", "INR")) {
            val t = txn("Liv", "$cur 250.00 has been transferred to your account 1234567890123. The available balance is $cur 900.00.")
            assertEquals("TRANSFER_IN", t.type.name); assertEquals("ACCOUNT", t.cardType.name); assertEquals(cur, t.currency)
            assertEquals("250.00", t.amount.toString()); assertEquals("0123", t.cardLast4); assertEquals("Transfer received", t.merchant)
        }
        assertEquals("TRANSFER_IN", txn("Liv", "INR 1,50,000.00 has been transferred to your account 1234567890123. The available balance is INR 1,60,000.00.").type.name)
    }
    @Test fun livOppositeAndOtherLabelsAreNotThisRule() {
        assertTrue(ruleOf("Liv", "AED 250.00 has been transferred from your account 1234567890123. The available balance is AED 900.00.") != "pack:liv-transferred-to-your-account-20261207")
        assertTrue(ruleOf("Liv UK", "AED 250.00 has been transferred to your account 1234567890123. The available balance is AED 900.00.") != "pack:liv-transferred-to-your-account-20261207")
        assertEquals("pack:enbd-transferred-to-your-account-20261202", ruleOf("Emirates NBD", "AED 250.00 has been transferred to your account 1234567890123. The available balance is AED 900.00."))
        assertEquals("TRANSFER_OUT", txn("Liv", "Dear Customer, AED 250.00 has been debited from your account 1234567890123 towards instant transfer. The available balance is AED 900.00.").type.name)
    }

    @Test fun noticesAreIgnored() {
        assertIs<ParseResult.Ignored>(read("Other", "Reminder for Credit Card Payment Card Starting: 456789 Due Date: 07/12/2026 Minimum Amount Due: AED 100.00 Amount to be paid to avoid charges: AED 1,000.00 Please pay on or before due date to avoid commitment to donate amount."))
        assertIs<ParseResult.Ignored>(read("ICICI Bank", "From 15 Dec 2026, SMS alerts for Electronic Banking transactions of Rs. 5000 and below will be discontinued. Email alerts will continue for all amounts.-ICICI Bank"))
        assertIs<ParseResult.Ignored>(read("Emirates NBD", "Save up to AED 5,000 on Nissan. Get complimentary window tinting and paint protection, plus exclusive Emirates NBD auto loan benefits. Visit any AWR Automotive Nissan showroom from 1-31 Dec 2026."))
        for (bank in listOf("Other", "Other (DIB-SMS)", "Dubai Islamic Bank")) {
            assertIs<ParseResult.Ignored>(read(bank, "Dear Customer, your Covered Card payment of AED 1,000.00 is overdue. Please settle the amount within 48 hours to avoid your rating being downgraded with the Central Bank and Al Etihad Credit Bureau. For more details, call 600500000. Please ignore if already paid. Please note Special Account Management Department working hours are from 8 am to 5 pm & 8:30 to 3:30."), bank)
        }
    }

    @Test fun nearestRealMessagesAreNotHidden() {
        // The same notices with a real debit appended, and the nearest real transaction of each bank, stay readable.
        assertTrue(read("Other", "Reminder for Credit Card Payment Card Starting: 456789 Due Date: 07/12/2026 Minimum Amount Due: AED 100.00 Amount to be paid to avoid charges: AED 1,000.00 Please pay on or before due date to avoid commitment to donate amount. Debited AED 50.00 from your card.") !is ParseResult.Ignored)
        assertTrue(read("ICICI Bank", "Rs 5,000.00 debited from your ICICI Bank Account XX1234 on 15-Dec-26 and credited to Ravi. UPI Ref 123456789012. Email alerts will continue.") !is ParseResult.Ignored)
        assertTrue(read("ICICI Bank", "Dear Customer, Acct XX123 debited with INR 500.00 on 07-Dec-26. Info: UPI/Electronic Banking transactions. Available Bal INR 9,000.00.") !is ParseResult.Ignored)
        assertEquals("NISSAN ARABIA", txn("Emirates NBD", "Purchase of AED 1,200.00 at NISSAN ARABIA with your Credit Card ending 1234 on 07-Dec-2026 14:30. Available limit is AED 9,000.00").merchant)
        assertTrue(read("Emirates NBD", "Save up to AED 5,000 on Nissan. Get complimentary window tinting and paint protection, plus exclusive Emirates NBD auto loan benefits. Visit any AWR Automotive Nissan showroom. Your card ending 1234 was debited AED 50.00.") !is ParseResult.Ignored)
        assertTrue(read("Other", "Dear Customer, your Covered Card payment of AED 1,000.00 is overdue. Please settle the amount within 48 hours to avoid your rating being downgraded with the Central Bank and Al Etihad Credit Bureau. For more details, call 600500000. Please ignore if already paid. Please note Special Account Management Department working hours are from 8 am to 5 pm & 8:30 to 3:30. Your card ending 1234 was debited AED 50.00 at SHOP.") !is ParseResult.Ignored)
        assertTrue(read("Dubai Islamic Bank", "Dear Customer, your Covered Card payment of AED 1,000.00 has been received. Thank you.") !is ParseResult.Ignored)
        assertTrue(read("Dubai Islamic Bank", "Dear Customer, Online Purchase of AED 1,000.00 on Covered Card 1234 on 07-Dec-2026 10:00 from www.shop.com.Available Credit Limit is AED 5,000.00") !is ParseResult.Ignored)
    }
}
