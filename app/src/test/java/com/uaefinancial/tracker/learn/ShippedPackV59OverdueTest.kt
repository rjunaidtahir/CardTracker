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

/** 4 Dec 2026. Emirates NBD "please deposit the overdue payment" was read as a card payment. Values are invented. */
class ShippedPackV59OverdueTest {
    private val file = listOf(File("../rules/pack.json"), File("rules/pack.json")).first { it.exists() }
    private val label = "Request: ENBD pay overdue card amount"

    @BeforeTest fun load() {
        val out = RulesPack.parse(file.readText(), currentVersion = 4)
        assertIs<RulesPack.Outcome.Ok>(out, (out as? RulesPack.Outcome.Rejected)?.reason)
        RulesPack.apply(out.pack)
    }
    @AfterTest fun reset() { RulesPack.apply(null) }

    private fun read(body: String) = SmsParser.parseAsBank("Emirates NBD", body, 1_795_000_000_000L, SmsParser.UAE_ZONE)

    @Test fun requestIsIgnored() {
        val r = read("Dear Customer, as promised please deposit the overdue payment of AED 1,250.00 for your Credit Card ending with by 05/12/2026. Please call 800123456 for assistance. To view your statement online, login to https://example.com/a. Thank you.")
        assertIs<ParseResult.Ignored>(r, "got $r")
        assertEquals(label, r.reason)
    }

    @Test fun realMoneyIsNotHiddenByThisEntry() {
        for (m in listOf(
            "AED 1,250.00 has been transferred to your account 101XXXXXXXX01. The available balance is AED 9,000.00.",
            "Dear Customer, your payment of AED 1,250.00 for your Credit Card ending with 1234 has been received. Thank you.",
        )) {
            val r = read(m)
            if (r is ParseResult.Ignored) assertNotEquals(label, r.reason, m)
        }
        assertIs<ParseResult.Transaction>(read("AED 1,250.00 has been transferred to your account 101XXXXXXXX01. The available balance is AED 9,000.00."))
    }
}
