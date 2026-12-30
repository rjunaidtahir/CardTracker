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

/** 30 Dec 2026 (accuracy loop 23-23, v101). One iMobile advert that stayed in Needs review. All values are invented. */
class ShippedPackV101Test {
    private val file = listOf(File("../rules/pack.json"), File("rules/pack.json")).first { it.exists() }

    @BeforeTest fun load() {
        val out = RulesPack.parse(file.readText(), currentVersion = 4)
        assertIs<RulesPack.Outcome.Ok>(out, (out as? RulesPack.Outcome.Rejected)?.reason)
        assertNull(out.pack.extRejected)
        RulesPack.apply(out.pack)
    }
    @AfterTest fun reset() { RulesPack.apply(null) }

    private fun read(bank: String, body: String) = SmsParser.parseAsBank(bank, body, 1_797_240_600_000L, SmsParser.UAE_ZONE)
    private fun label(bank: String, body: String) = (read(bank, body) as? ParseResult.Ignored)?.reason
    private val curs = listOf("AED", "SAR", "USD", "EUR", "GBP", "INR", "PKR", "KWD", "Rs.", "\u20B9")

    @Test fun newYearAdvertIsHidden() {
        for (b in listOf("IMOBILE", "Other")) for (c in curs) {
            assertEquals("Advert: iMobile new year PIN-less", label(b, "Step into a new year of PIN-less payments. Faster payments up to ${c}5,000 with UPI biometric authentication"), c)
            assertEquals("Advert: iMobile new year PIN-less", label(b, "Step into a new year of PIN-less payments. Faster payments up to $c 1,50,000.00 with UPI biometric authentication."), c)
        }
    }

    @Test fun lookAlikesAreNotHiddenByThisRule() {
        val ours = "Advert: iMobile new year"
        fun ok(bank: String, body: String) { val l = label(bank, body); assert(l == null || !l.startsWith(ours)) { "$bank: $body -> $l" } }
        ok("IMOBILE", "Step into a new year of PIN-less payments. Faster payments up to Rs 5,000 with UPI biometric authentication. Rs 500.00 debited from your A/c XX1234 on 21-09-26 Avl bal Rs 2,000.00")
        ok("ICICI Bank", "Rs 500.00 debited from A/c XX1234 on 21-09-26 and credited to VPA shop@okicici UPI Ref 123456789012. Step into a new year of PIN-less payments. Faster payments up to Rs 5,000 with UPI biometric authentication")
        ok("IMOBILE", "Your payment of Rs 500.00 to SHOP via UPI is successful. Faster payments up to Rs 5,000 with UPI biometric authentication")
        assertIs<ParseResult.Transaction>(read("ICICI Bank", "Rs 500.00 debited from A/c XX1234 on 21-09-26 and credited to VPA shop@okicici UPI Ref 123456789012. Call 18002662 for dispute."))
    }
}
