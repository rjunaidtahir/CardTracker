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

/** 4 Dec 2026. A Mashreq Neo "win in N ways" advert stayed in Needs review. Values are invented. */
class ShippedPackV59MashreqNeoAdvertTest {
    private val file = listOf(File("../rules/pack.json"), File("rules/pack.json")).first { it.exists() }
    private val label = "Advert: Mashreq Neo win in ways"

    @BeforeTest fun load() {
        val out = RulesPack.parse(file.readText(), currentVersion = 4)
        assertIs<RulesPack.Outcome.Ok>(out, (out as? RulesPack.Outcome.Rejected)?.reason)
        assertTrue(out.pack.version >= 59)
        RulesPack.apply(out.pack)
    }
    @AfterTest fun reset() { RulesPack.apply(null) }

    private fun read(body: String) = SmsParser.parseAsBank("Mashreq Neo", body, 1_795_000_000_000L, SmsParser.UAE_ZONE)

    @Test fun advertIsIgnoredByThisEntry() {
        val r = read("Wow! Win AED 1,000 in 5 ways! Shop, Send money home, Transfer Salary, Buy Millionaire Certificates or Insurance & Refer Friends! https://example.com")
        assertIs<ParseResult.Ignored>(r, "got $r")
        assertEquals(label, r.reason)
    }

    @Test fun realMoneyMessagesAreNotHidden() {
        for (m in listOf(
            "Your salary of AED 1,000.00 has been credited to your account XXX1234.",
            "AED 1,000.00 has been transferred from your account XXX1234 to send money home.",
            "Thank you for using your card ending 1234 for AED 100.00 at SAMPLE SHOP on 01-Dec-2026.",
            "Congratulations! AED 1,000.00 you won has been credited to your account XXX1234.",
        )) {
            val r = read(m)
            assertFalse(r is ParseResult.Ignored && r.reason == label, m)
        }
    }
}
