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
import kotlin.test.assertNotEquals

/** 4 Dec 2026. An Emirates NBD "you have sent an Aani money request" was read as money out. Values are invented. */
class ShippedPackV59AaniRequestTest {
    private val file = listOf(File("../rules/pack.json"), File("rules/pack.json")).first { it.exists() }
    private val label = "Request: ENBD Aani money request sent"

    @BeforeTest fun load() {
        val out = RulesPack.parse(file.readText(), currentVersion = 4)
        assertIs<RulesPack.Outcome.Ok>(out, (out as? RulesPack.Outcome.Rejected)?.reason)
        RulesPack.apply(out.pack)
    }
    @AfterTest fun reset() { RulesPack.apply(null) }

    private fun read(body: String) = SmsParser.parseAsBank("Emirates NBD", body, 1_795_000_000_000L, SmsParser.UAE_ZONE)

    @Test fun requestIsIgnored() {
        val r = read("Dear Customer, you have sent an Aani money request to SAMPLE PERSON for the amount of AED 125.00.")
        assertIs<ParseResult.Ignored>(r, "got $r")
        assertEquals(label, r.reason)
    }

    @Test fun realAaniMoneyIsNotHiddenByThisEntry() {
        for (m in listOf(
            "Dear Customer, your Aani payment of AED 125.00 to SAMPLE PERSON is successful.",
            "You have sent AED 125.00 to SAMPLE PERSON via Aani from account XXXX4455 on 01/12/2026.",
            "You have received AED 125.00 from SAMPLE PERSON for your Aani money request in account XXXX4455.",
        )) {
            val r = read(m)
            if (r is ParseResult.Ignored) assertNotEquals(label, r.reason, m)
        }
        assertIs<ParseResult.Transaction>(read("Dear Customer, your Aani payment of AED 125.00 to SAMPLE PERSON is successful."))
    }
}
