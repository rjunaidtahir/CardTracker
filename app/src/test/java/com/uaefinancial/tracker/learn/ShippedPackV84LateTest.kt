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

/** 16 Dec 2026 (accuracy loop 23-23, v84). Three reading rules and four notices. All values are invented. */
class ShippedPackV84LateTest {
    private val file = listOf(File("../rules/pack.json"), File("rules/pack.json")).first { it.exists() }

    @BeforeTest fun load() {
        val out = RulesPack.parse(file.readText(), currentVersion = 4)
        assertIs<RulesPack.Outcome.Ok>(out, (out as? RulesPack.Outcome.Rejected)?.reason)
        assertNull(out.pack.extRejected)
        RulesPack.apply(out.pack)
    }
    @AfterTest fun reset() { RulesPack.apply(null) }

    private fun read(bank: String, body: String) = SmsParser.parseAsBank(bank, body, 1_797_240_600_000L, SmsParser.UAE_ZONE)
    private fun txn(bank: String, body: String) = assertIs<ParseResult.Transaction>(read(bank, body), body).txn

    private fun sent(cur: String, acct: String) =
        "Sent $cur 500.00 From HDFC Bank A/C $acct To SAMPLE PAYEE On 16/12/26 Ref 123456789012 Not You? Call 18000000000/SMS BLOCK UPI to 9000000000"

    @Test fun hdfcSentNamesTheAccountAndKeepsTheCurrency() {
        for (acct in listOf("*1234", "x1234", "XX1234")) {
            val t = txn("HDFC Bank", sent("Rs.", acct))
            assertEquals("1234", t.cardLast4, acct)
            assertEquals(TxnType.TRANSFER_OUT, t.type)
            assertEquals(CardType.ACCOUNT, t.cardType)
            assertEquals("500.00", t.amount.toString())
            assertEquals("INR", t.currency)
            assertEquals("SAMPLE PAYEE", t.merchant)
        }
        assertEquals("AED", txn("HDFC Bank", sent("AED", "x1234")).currency)
    }

    @Test fun hdfcMoneyReceivedIsNotReadAsSent() {
        val r = read("HDFC Bank", "Received Rs.500.00 in HDFC Bank A/C x1234 from SAMPLE PAYEE On 16/12/26 Ref 123456789012")
        assertEquals(false, r is ParseResult.Transaction && r.txn.type == TxnType.TRANSFER_OUT)
    }

    private fun debit(cur: String, city: String) =
        "تمت عملية شراء بقيمة $cur 250.00 لدى SAMPLE MART ,$city باستخدام بطاقة خصم تنتهي أرقامها بـ 4821. الرصيد المتوفر هو AED 900.00."

    @Test fun enbdArabicDebitCardPurchaseNamesTheCard() {
        for (cur in listOf("AED", "EGP", "USD")) for (city in listOf("Giza", "DUBAI")) {
            val t = txn("Emirates NBD", debit(cur, city))
            assertEquals("4821", t.cardLast4)
            assertEquals(CardType.DEBIT, t.cardType)
            assertEquals(TxnType.PURCHASE, t.type)
            assertEquals("250.00", t.amount.toString())
            assertEquals(cur, t.currency)
            assertEquals("SAMPLE MART", t.merchant)
        }
    }

    private fun refund(cur: String) =
        "IND*AMAZON refund of $cur 499 credited to ICICI Bank Credit Card XX1234 on 16-DEC-26. Revised total due Rs 0, minimum due Rs 0"

    @Test fun iciciCardRefundReadsRupeeAbbreviation() {
        for (cur in listOf("Rs", "INR")) {
            val t = txn("ICICI Bank", refund(cur))
            assertEquals(TxnType.REFUND, t.type, cur)
            assertEquals("1234", t.cardLast4)
            assertEquals("499", t.amount.toString())
            assertEquals("INR", t.currency)
        }
    }

    private val notices = listOf(
        "ADCB" to "ADCBAlert. Low on balance? Avail a Credit Card Loan on your card ending with 1234 up to AED 5000.00. Login to the ADCB Mobile App to check your eligibility",
        "ADCB" to "Congratulations! You have AED 120.50 worth of TouchPoints ready to use. Activate your TouchPoints Flex Card on Mobile App and just tap to pay. https://example.com/x",
        "ICICI Bank" to "Manage spends effectively by increasing the limit on ICICI Bank Credit Card XX1234 from Rs 100000.00 to Rs150000. SMS CRLIM 1234 to 5676766 to raise the limit",
        "HSBC" to "Dear customer, we have reviewed your overall relationship with us. The limit for Credit Card ending 1234 is revised from AED 10,000.00 to AED 15,000.00 based on a reassessment of your circumstances. Do check your unused limit before using the card. For questions, call the number at the back of your card.",
    )

    @Test fun noticesAreHidden() {
        for ((bank, body) in notices) assertIs<ParseResult.Ignored>(read(bank, body), body)
    }

    @Test fun noticeWithAPurchaseAppendedIsNotHidden() {
        for ((bank, body) in notices) {
            assertEquals(false, read(bank, "$body Your card 1234 was used for AED 55.00 at NOON.") is ParseResult.Ignored, body)
        }
    }

    @Test fun nearestTransactionsAreNotHidden() {
        for ((bank, body) in listOf(
            "ADCB" to "ADCBAlert. Credit Card XX1234 was used for AED 55.00 on 16/12/2026 14:30 at SAMPLE MART, DUBAI-AE. Available limit AED 900.00",
            "ICICI Bank" to refund("Rs"),
            "HSBC" to "Your Credit Card ending 1234 was used for AED 55.00 at SAMPLE MART. Available limit AED 900.00",
        )) assertEquals(false, read(bank, body) is ParseResult.Ignored, body)
    }
}
