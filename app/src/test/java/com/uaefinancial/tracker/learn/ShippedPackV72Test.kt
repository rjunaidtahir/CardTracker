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
import kotlin.test.assertTrue

/** 8 Dec 2026 (23:23 loop). Pack v72: ADIB cheque cleared and deposited (was wrongly hidden as an advert). Values are invented. */
class ShippedPackV72Test {
    private val file = listOf(File("../rules/pack.json"), File("rules/pack.json")).first { it.exists() }

    @BeforeTest fun load() {
        val out = RulesPack.parse(file.readText(), currentVersion = 4)
        assertIs<RulesPack.Outcome.Ok>(out, (out as? RulesPack.Outcome.Rejected)?.reason)
        assertNull(out.pack.extRejected)
        RulesPack.apply(out.pack)
    }
    @AfterTest fun reset() { RulesPack.apply(null) }

    private fun read(bank: String, body: String) = SmsParser.parseAsBank(bank, body, 1_796_000_000_000L, SmsParser.UAE_ZONE)
    private fun cleared(cur: String, amt: String, acct: String = "1234") =
        "Dear Customer, Chq No.123456 $cur $amt is cleared and deposited to a/c. $acct. For further information please contact ADIB. T&C apply."

    @Test fun clearedChequeIsMoneyInUnderEveryCurrency() {
        for ((cur, amt, want) in listOf(
            Triple("AED", "1,250.00", "1250.00"), Triple("SAR", "1,250.00", "1250.00"), Triple("USD", "1,250.00", "1250.00"),
            Triple("EUR", "1,250.00", "1250.00"), Triple("GBP", "1,250.00", "1250.00"), Triple("PKR", "1,250.00", "1250.00"),
            Triple("INR", "1,50,000.00", "150000.00"))) {
            val r = read("ADIB", cleared(cur, amt))
            assertIs<ParseResult.Transaction>(r, "$cur got $r")
            assertEquals(TxnType.TRANSFER_IN, r.txn.type)
            assertEquals(cur, r.txn.currency)
            assertEquals(want, r.txn.amount.toString())
            assertEquals("1234", r.txn.cardLast4)
            assertEquals("Cheque deposited", r.txn.merchant)
        }
        // an eight digit account reads the same last four
        assertEquals("5678", (read("ADIB", cleared("AED", "10.00", "12345678")) as ParseResult.Transaction).txn.cardLast4)
    }

    @Test fun nearestMessagesAreUnchanged() {
        // pending notice (the clearing arrives as its own message) stays hidden
        assertIs<ParseResult.Ignored>(read("ADIB", "Dear Customer, Chq No. 123456 for AED 1,250.00 Deposited for a/c 12345678 is sent for clearing. We will inform you once it clears. For further information please contact ADIB. T&C apply."))
        // insufficient-funds warning stays hidden
        assertIs<ParseResult.Ignored>(read("ADIB", "Dear Customer, there is insufficient balance in your account 12345678 to cover cheques 123456 for AED 1,250.00 due on 09/12/2026. Please deposit the cheque value before 10:00 to avoid cheque being returned due to insufficient funds. For further information please contact ADIB. T&C apply."))
        // an advert stays hidden
        assertIs<ParseResult.Ignored>(read("ADIB", "Enjoy easy monthly instalments on your purchase of AED 1,250.00 at ETIHAD AIRWAYS with zero processing fee www.example.com T&C apply."))
        // text appended after the notice: the anchored rule does not apply
        assertIs<ParseResult.Ignored>(read("ADIB", cleared("AED", "1,250.00") + " Your card ending 1234 was debited AED 50.00 at SHOP."))
        // other label: the ADIB rule does not apply
        assertIs<ParseResult.Ignored>(read("Other", cleared("AED", "1,250.00")))
    }
}
