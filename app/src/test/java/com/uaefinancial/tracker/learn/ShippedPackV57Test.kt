package com.uaefinancial.tracker.learn

import com.uaefinancial.tracker.parser.ParseResult
import com.uaefinancial.tracker.parser.RulesPack
import com.uaefinancial.tracker.parser.SmsParser
import java.io.File
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

/** 3 Dec 2026 (11:23 slot). Pack v57: 1 ignore (ADCB card loan advert). Amounts and numbers below are invented. */
class ShippedPackV57Test {
    private val file = listOf(File("../rules/pack.json"), File("rules/pack.json")).first { it.exists() }
    private val label = "Advert: ADCB card loan, low balance"

    @BeforeTest fun load() {
        val out = RulesPack.parse(file.readText(), currentVersion = 4)
        assertIs<RulesPack.Outcome.Ok>(out, (out as? RulesPack.Outcome.Rejected)?.reason)
        assertTrue(out.pack.version >= 57)
        RulesPack.apply(out.pack)
    }
    @AfterTest fun reset() { RulesPack.apply(null) }

    private fun read(body: String) = SmsParser.parseAsBank("ADCB", body, 1_795_000_000_000L, SmsParser.UAE_ZONE)

    @Test fun cardLoanAdvertIsIgnored() {
        val r = read("Low on balance? Avail a Credit Card Loan on your card ending with 1234 up to AED 5000.00. Login to the ADCB Mobile App and check your eligibility.")
        assertIs<ParseResult.Ignored>(r, "got $r")
    }

    @Test fun realMoneyMessagesAreNotHidden() {
        val re = Regex(RulesPack.parse(file.readText(), currentVersion = 4).let { (it as RulesPack.Outcome.Ok).pack.ignore.first { i -> i.label == label }.pattern }, RegexOption.IGNORE_CASE)
        for (m in listOf(
            "Your Credit Card Loan of AED 5000.00 on your card ending with 1234 has been credited to your account.",
            "Your Cr.Card XXX1234 was used for AED 50.00 on 01/12/2026 10:00:00 at SOME SHOP,DUBAI-AE. Avl. Cr.limit is AED 900.00",
        )) {
            assertFalse(re.containsMatchIn(m), m)
            assertFalse(read(m) is ParseResult.Ignored, m)
        }
    }
}
