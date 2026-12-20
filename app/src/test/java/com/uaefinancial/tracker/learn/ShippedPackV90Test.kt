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

/** 20 Dec 2026 (accuracy loop 23-23, v90). Al Hilal account transfer out to a named beneficiary. All values are invented. */
class ShippedPackV90Test {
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

    private fun msg(cur: String, amt: String = "1,234.50") =
        "A transfer of $amt $cur was made to JOHN SMITH from your account ending with 4827. Your balance is now 9,000.00 $cur."

    @Test fun transferToBeneficiaryReadsEveryField() {
        for ((cur, want) in listOf("AED" to "AED", "SAR" to "SAR", "USD" to "USD", "EUR" to "EUR", "GBP" to "GBP", "INR" to "INR", "PKR" to "PKR", "KWD" to "KWD", "Rs." to "INR")) {
            val t = txn("Al Hilal", msg(cur))
            assertEquals("TRANSFER_OUT", t.type.name, cur)
            assertEquals("1234.50", t.amount.toString(), cur)
            assertEquals(want, t.currency, cur)
            assertEquals("ACCOUNT", t.cardType.name, cur)
            assertEquals("4827", t.cardLast4, cur)
            assertEquals("JOHN SMITH", t.merchant, cur)
        }
        assertEquals("150000.00", txn("Al Hilal", msg("INR", "1,50,000.00")).amount.toString())
        assertEquals("55.00", txn("Al Hilal", "A transfer of 55.00 AED was made to JOHN SMITH from your account ending with 4827.").amount.toString())
    }

    @Test fun nearestLookAlikesAreUnchanged() {
        // another label, an own-account transfer, a credit, a purchase, a cashback and a message with extra text
        for (bank in listOf("Other", "Wio")) assertEquals(false, read(bank, msg("AED")) is ParseResult.Transaction, bank)
        val own = "A transfer of 10.00 AED between your accounts was made from your account ending with 4827. Your balance is now 9.00 AED."
        assertEquals(false, read("Al Hilal", own) is ParseResult.Transaction)
        val inc = read("Al Hilal", "A transfer of 10.00 AED was received from JOHN SMITH to your account ending with 4827. Your balance is now 99.00 AED.")
        assertEquals(false, inc is ParseResult.Transaction && inc.txn.type.name == "TRANSFER_OUT")
        assertEquals("PURCHASE", txn("Al Hilal", "Purchase of 3,589.95 AED at LIVA INS B S C CLOSED    ABU DHABI    AE on 14-09-2026,  10:20:46, card 3976. Limit: 338.04 AED.").type.name)
        assertEquals("REFUND", txn("Al Hilal", "A cashback amount of 3.14 AED was credited to your credit card ending with 3976. Your available limit is now 4,093.50 AED.").type.name)
        assertEquals("PURCHASE", txn("Al Hilal", msg("AED") + " Your card 1234 was used for AED 55.00 at NOON.").type.name)
        assertEquals(false, read("Al Hilal", msg("ZZZ")) is ParseResult.Transaction)
    }
}
