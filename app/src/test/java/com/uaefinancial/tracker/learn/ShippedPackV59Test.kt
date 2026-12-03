package com.uaefinancial.tracker.learn

import com.uaefinancial.tracker.parser.ParseResult
import com.uaefinancial.tracker.parser.RulesPack
import com.uaefinancial.tracker.parser.SmsParser
import java.io.File
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

/** 3 Dec 2026 (23:23 slot). Pack v59: 1 ignore (PhonePe Invest brokerage advert). Amounts and numbers are invented. */
class ShippedPackV59Test {
    private val file = listOf(File("../rules/pack.json"), File("rules/pack.json")).first { it.exists() }
    private val label = "Advert: PhonePe Invest brokerage"

    @BeforeTest fun load() {
        val out = RulesPack.parse(file.readText(), currentVersion = 4)
        assertIs<RulesPack.Outcome.Ok>(out, (out as? RulesPack.Outcome.Rejected)?.reason)
        assertTrue(out.pack.version >= 59)
        RulesPack.apply(out.pack)
    }
    @AfterTest fun reset() { RulesPack.apply(null) }

    private fun read(body: String) = SmsParser.parseAsBank("Other", body, 1_795_000_000_000L, SmsParser.UAE_ZONE)

    @Test fun advertIsIgnoredByThisEntry() {
        val r = read("Free brokerage for 30 days!. Then enjoy flat ₹20 per F&O trade. Start trading on PhonePe Invest today")
        assertIs<ParseResult.Ignored>(r, "got $r")
        assertEquals(label, r.reason)
    }

    @Test fun realMoneyMessagesAreNotHidden() {
        for (m in listOf(
            "Brokerage of ₹20.00 for your F&O trade on PhonePe Invest has been debited from your account XX1234.",
            "Paid ₹500.00 to PhonePe Invest from your account XX1234.",
            "₹500.00 withdrawn from PhonePe Invest is credited to your account XX1234.",
        )) {
            val r = read(m)
            assertFalse(r is ParseResult.Ignored && r.reason == label, m)
        }
    }
}
