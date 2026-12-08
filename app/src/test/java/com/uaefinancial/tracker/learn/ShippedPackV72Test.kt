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
import kotlin.test.assertTrue

/** 8 Dec 2026 (23:23 loop). Pack v72: one notice ignore (Tabby failed top-up). Values are invented. */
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

    @Test fun failedTopUpNoticeIsIgnored() {
        for (cur in listOf("AED", "SAR", "USD", "EUR", "GBP", "INR", "PKR", "QAR")) {
            assertIs<ParseResult.Ignored>(read("Tabby", "We couldn't add $cur 100.00 to your account. To view, go to the Tabby app."), cur)
        }
        assertIs<ParseResult.Ignored>(read("Tabby", "We couldn’t add AED 1,100.50 to your account. To view, go to the Tabby app."))
    }

    @Test fun nearestRealMessagesAreNotHidden() {
        // extra text appended: anchored, not hidden
        assertTrue(read("Tabby", "We couldn't add AED 100.00 to your account. To view, go to the Tabby app. You spent AED 50.00 at SHOP. Your Tabby Card limit is now AED 1,000.00") !is ParseResult.Ignored)
        // another bank with the same wording is not covered by the bank-scoped entry
        assertTrue(read("ADCB", "We couldn't add AED 100.00 to your account. To view, go to the Tabby app.") !is ParseResult.Ignored)
        // a real Tabby spend stays read
        val r = read("Tabby", "You spent AED 50.00 at SHOP. Your Tabby Card limit is now AED 1,000.00")
        assertTrue(r !is ParseResult.Ignored, "got $r")
    }
}
