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

/** 17 Dec 2026 (accuracy loop 23-23, v86). DIB covered card shop name; small-value SMS alert notice. All values are invented. */
class ShippedPackV86Test {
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

    private fun pos(cur: String, shop: String, time: String = "14:30", gap: String = "") =
        "POS Purchase of $cur 1,234.50 on Covered Card 4827 on 12-DEC-2026 $time${gap}from $shop Available Credit Limit is $cur 9,000.00"

    @Test fun coveredCardPurchaseReadsTheShop() {
        for (cur in listOf("AED", "SAR", "USD", "EUR", "GBP", "INR", "PKR", "KWD")) {
            val t = txn("Dubai Islamic Bank", pos(cur, "CARREFOUR MARKET."))
            assertEquals("CARREFOUR MARKET", t.merchant.trimEnd('.'), cur)
            assertEquals(0, t.amount.compareTo(java.math.BigDecimal("1234.50")), cur)
            assertEquals(cur, t.currency)
            assertEquals("PURCHASE", t.type.name)
            assertEquals("CREDIT", t.cardType.name)
            assertEquals("4827", t.cardLast4)
            assertEquals(false, t.dateFromSms)
        }
        for (time in listOf("14:30:05", "02:30 PM")) {
            assertEquals("SPINNEYS EXPRESS S", txn("Dubai Islamic Bank", pos("AED", "SPINNEYS EXPRESS S.", time, " ")).merchant.trimEnd('.'), time)
        }
    }

    @Test fun otherBanksAndTheOppositeDirectionAreUnchanged() {
        assertEquals("Card purchase", txn("Emirates NBD", pos("AED", "CARREFOUR MARKET.")).merchant)
        val refund = "POS Refund of AED 50.00 on Covered Card 4827 on 12-DEC-2026 14:30 from CARREFOUR. Available Credit Limit is AED 9,000.00"
        val r = read("Dubai Islamic Bank", refund)
        assertEquals(false, r is ParseResult.Transaction && r.txn.type.name == "PURCHASE" && r.txn.merchant == "CARREFOUR")
    }

    private fun notice(cur: String) =
        "SMS alerts will be discontinued. From Dec 20, 2026, SMS alerts for transactions of $cur 100 and below will be stopped. Tap here to update your e-mail ID to receive alerts on time."

    @Test fun alertNoticeIsHiddenButMoneyIsNot() {
        for (cur in listOf("Rs.", "INR", "₹", "AED")) assertIs<ParseResult.Ignored>(read("Other", notice(cur)), cur)
        assertEquals(false, read("Other", notice("INR") + " Your card 1234 was used for INR 55.00 at NOON.") is ParseResult.Ignored)
        assertEquals(false, read("Other", "INR 100.00 has been debited from your account XX1234. SMS alerts for transactions will continue.") is ParseResult.Ignored)
    }
}
