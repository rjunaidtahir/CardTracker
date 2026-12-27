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
import kotlin.test.assertNull

/** 3.0 task 14: problems seen on phones but not explained, tried with the shipped rules file and the real sender names. All values are invented. */
class UnexplainedReadingsTest {
    private val file = listOf(File("../rules/pack.json"), File("rules/pack.json")).first { it.exists() }

    @BeforeTest fun load() {
        val out = RulesPack.parse(file.readText(), currentVersion = 4)
        RulesPack.apply(assertIs<RulesPack.Outcome.Ok>(out).pack)
    }
    @AfterTest fun reset() { RulesPack.apply(null) }

    private fun txn(sender: String, body: String) = assertIs<ParseResult.Transaction>(SmsParser.parse(sender, body, 1_797_240_600_000L, SmsParser.UAE_ZONE), body).txn

    @Test fun `Dubai Islamic shop names stop before the available credit limit`() {
        val limit = "Available Credit Limit is AED 5,000.00"
        for (body in listOf(
            "Dear Customer, Online Purchase of AED 1,000.00 on Covered Card 1234 on 07-Dec-2026 10:00 from www.shop.com.$limit",
            "Dear Customer, Online Purchase of AED 1,000.00 on Covered Card 1234 on 07-Dec-2026 10:00 from www.shop.com $limit",
            "POS Purchase of AED 1,000.00 on Covered Card 1234 on 07-Dec-2026 10:00 at ZENITH BAKERY $limit",
            "AED 1,000.00 was spent on your Covered Card 1234 at ZENITH BAKERY. $limit",
            "AED 1,000.00 was spent on your Covered Card 1234 at ZENITH BAKERY $limit",
        )) {
            val t = txn("DIB-SMS", body)
            assertEquals("1000.00", t.amount.toPlainString(), body)
            assertFalse(t.merchant.contains("available", ignoreCase = true) || t.merchant.contains("limit", ignoreCase = true), "$body -> ${t.merchant}")
        }
    }

    @Test fun `Sharjah Islamic card messages are read from each of its sender names`() {
        for (sender in listOf("SIB", "SIBank", "SharjahIslamic", "AD-SIB", "SIB-Alerts")) {
            for (body in listOf(
                "A txn on your card XXXX1234 at ZENITH BAKERY for AED 45.50 on 07/12/2026 at 10:15:20 is approved. Your available balance is 900.00",
                "07/12/2026 10:15 Card : XXXX1234 Purchase of AED 45.50 at ZENITH BAKERY",
            )) {
                val t = txn(sender, body)
                assertEquals(TxnType.PURCHASE, t.type, "$sender $body")
                assertEquals("1234", t.cardLast4, "$sender $body")
            }
        }
    }

    /** "No card" on phones is right for this message: it never says which account, so Fils must not guess one. */
    @Test fun `HSBC Global Money Account names no account digits`() {
        val t = txn("HSBC", "From HSBC: 10DEC2026 Add Money Credit to HSBC Global Money Account AED 120.50. Your available balance is AED 1,420.75.")
        assertEquals(TxnType.TRANSFER_IN, t.type)
        assertNull(t.cardLast4)
    }
}
