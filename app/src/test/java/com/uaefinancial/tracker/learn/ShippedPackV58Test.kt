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

/** 3 Dec 2026 (19:23 slot). Pack v58: 1 bank-scoped ignore (RAKBANK approval request). Amounts and numbers are invented. */
class ShippedPackV58Test {
    private val file = listOf(File("../rules/pack.json"), File("rules/pack.json")).first { it.exists() }
    private val label = "Request: RAKBANK approve transaction"

    @BeforeTest fun load() {
        val out = RulesPack.parse(file.readText(), currentVersion = 4)
        assertIs<RulesPack.Outcome.Ok>(out, (out as? RulesPack.Outcome.Rejected)?.reason)
        assertTrue(out.pack.version >= 58)
        RulesPack.apply(out.pack)
    }
    @AfterTest fun reset() { RulesPack.apply(null) }

    private fun read(body: String) = SmsParser.parseAsBank("RAKBANK", body, 1_795_000_000_000L, SmsParser.UAE_ZONE)

    @Test fun approvalRequestIsIgnoredByThisEntry() {
        val r = read("You've got a transaction to approve on your card ending 51234 for AED 120.00. Click on the link to approve: https://example.com/a1")
        assertIs<ParseResult.Ignored>(r, "got $r")
        assertEquals(label, r.reason)
    }

    @Test fun realMoneyMessagesAreNotHidden() {
        val pack = (RulesPack.parse(file.readText(), currentVersion = 4) as RulesPack.Outcome.Ok).pack
        val entry = pack.ext!!.ignore.first { it.label == label }
        assertEquals("rakbank", entry.bank)
        val re = Regex(entry.pattern, RegexOption.IGNORE_CASE)
        for (m in listOf(
            "Hello. You spent AED 120.00 at SOME SHOP on your Credit Card 123456XXXXXX1234 on 03/12. Combined Available Balance: AED 900.00.",
            "Your transaction on your card ending 51234 for AED 120.00 was approved.",
        )) {
            assertFalse(re.containsMatchIn(m), m)
            assertFalse(read(m) is ParseResult.Ignored, m)
        }
    }
}
