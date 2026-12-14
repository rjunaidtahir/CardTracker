package com.uaefinancial.tracker.learn

import com.uaefinancial.tracker.parser.CardType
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
import kotlin.test.assertTrue

/** 14 Dec 2026 (accuracy loop, v81). Ruya debit card shop name and four notices. Values are invented. */
class ShippedPackV81Test {
    private val file = listOf(File("../rules/pack.json"), File("rules/pack.json")).first { it.exists() }
    private val rule = "pack:ruya-debit-card-from-account-20261214"

    @BeforeTest fun load() {
        val out = RulesPack.parse(file.readText(), currentVersion = 4)
        assertIs<RulesPack.Outcome.Ok>(out, (out as? RulesPack.Outcome.Rejected)?.reason)
        assertNull(out.pack.extRejected)
        RulesPack.apply(out.pack)
    }
    @AfterTest fun reset() { RulesPack.apply(null) }

    private fun read(bank: String, body: String) = SmsParser.parseAsBank(bank, body, 1_797_240_600_000L, SmsParser.UAE_ZONE)

    private fun ruya(money: String) =
        "Dear Customer, Debit Card Purchase of $money from account ending with 1111 was done by Card ending with 2222 " +
            "from SAMPLE MARKET on 14/12/2026, your available balance is AED 5,000.00"

    @Test fun ruyaShopAccountAndAmountAreRead() {
        val r = read("Ruya", ruya("AED 120.00"))
        assertIs<ParseResult.Transaction>(r)
        assertEquals(rule, r.ruleId)
        assertEquals(TxnType.PURCHASE, r.txn.type)
        assertEquals(CardType.ACCOUNT, r.txn.cardType)
        assertEquals("1111", r.txn.cardLast4)
        assertEquals("120.00", r.txn.amount.toPlainString())
        assertEquals("AED", r.txn.currency)
        assertEquals("SAMPLE MARKET", r.txn.merchant)
        assertEquals("5000.00", r.txn.availableLimit?.toPlainString())
        assertTrue(r.txn.dateFromSms)
    }

    @Test fun ruyaWrittenCurrencyIsKeptAndOtherWordingsDoNotUseTheRule() {
        for (code in listOf("SAR", "USD", "EUR", "GBP", "INR", "PKR", "KWD")) {
            val r = read("Ruya", ruya("$code 12.00"))
            assertIs<ParseResult.Transaction>(r)
            assertEquals(code, r.txn.currency)
        }
        val debit = read("Ruya", "AED 120.00 has been Debited from your account XXXXXX1111 on 14/12/2026. Available balance is 5000.00")
        assertEquals(false, (debit as? ParseResult.Transaction)?.ruleId == rule)
        val other = read("FAB", ruya("AED 120.00"))
        assertEquals(false, (other as? ParseResult.Transaction)?.ruleId == rule)
    }

    @Test fun noticesAreIgnored() {
        val cases = listOf(
            "HDFC Bank" to "Alert!HDFC Bank Mandate reference no: HDFC1234567890123456 issued to SAMPLE Ltd with value INR 1,500.00 and frequency ADHO is received today for processing.",
            "Other (EANDINF)" to "Bill Payment Due Soon Dear Customer, your bill of AED 123.45 for account 1234567890 is due on 18-Dec-2026 . Please pay now at https://example.com/p If you have already paid, please ignore this message.",
            "Axis Bank" to "Your Airtel Axis Bank Credit Card is waiting. Don't miss this chance on up to Rs 12000 annual cashback & Rs 5 Lakh credit limit. Complete your application today. Click https://example.com/a",
            "Axis Bank" to "Your UPI-Mandate is successfully revoked towards Amazon India for INR 199.00 - Axis Bank",
        )
        for ((bank, body) in cases) assertIs<ParseResult.Ignored>(read(bank, body), body)
    }

    @Test fun realTransactionsAreNotHidden() {
        val cases = listOf(
            "HDFC Bank" to "Sent Rs.1,500.00 From HDFC Bank A/C *1234 To SAMPLE On 14/12/26 Ref 123456789012",
            "HDFC Bank" to "UPDATE: INR 1,500.00 debited from HDFC Bank XX1234 on 14-DEC-26. Info: ACH D- SAMPLE MANDATE. Avl bal:INR 9,000.00",
            "Axis Bank" to "INR 199.00 debited from A/c no. XX1234 on 14-12-2026 at UPI/AMAZON. Avl Bal INR 9,000.00 - Axis Bank",
            "Other (EANDINF)" to "Thank you for your payment of AED 123.45 for your account number 1234567890. Your transaction ID is 998877.",
        )
        for ((bank, body) in cases) {
            val r = read(bank, body)
            assertEquals(false, r is ParseResult.Ignored, "$body -> $r")
        }
    }

    @Test fun noticeWithMoreTextAppendedIsNotHidden() {
        val body = "Your UPI-Mandate is successfully revoked towards Amazon India for INR 199.00 - Axis Bank. INR 50.00 debited from A/c XX1234"
        assertEquals(false, read("Axis Bank", body) is ParseResult.Ignored)
    }
}
