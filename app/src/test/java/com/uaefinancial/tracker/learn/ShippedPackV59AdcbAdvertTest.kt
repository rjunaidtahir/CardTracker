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

/** 4 Dec 2026. An ADCB "switch to ADCB, earn TouchPoints" advert was read as money in. Values are invented. */
class ShippedPackV59AdcbAdvertTest {
    private val file = listOf(File("../rules/pack.json"), File("rules/pack.json")).first { it.exists() }
    private val label = "Advert: ADCB switch for TouchPoints"

    @BeforeTest fun load() {
        val out = RulesPack.parse(file.readText(), currentVersion = 4)
        assertIs<RulesPack.Outcome.Ok>(out, (out as? RulesPack.Outcome.Rejected)?.reason)
        assertTrue(out.pack.version >= 59)
        RulesPack.apply(out.pack)
    }
    @AfterTest fun reset() { RulesPack.apply(null) }

    private fun read(body: String) = SmsParser.parseAsBank("ADCB", body, 1_795_000_000_000L, SmsParser.UAE_ZONE)

    @Test fun advertIsIgnoredByThisEntry() {
        val r = read("10,000 reasons to switch. Switch your salary to ADCB and earn up to AED 1,000 worth of TouchPoints to spend your way. https://example.com Ts and Cs apply.")
        assertIs<ParseResult.Ignored>(r, "got $r")
        assertEquals(label, r.reason)
    }

    @Test fun realMoneyMessagesAreNotHidden() {
        for (m in listOf(
            "Your salary of AED 1,000.00 has been credited to your account XXX1234.",
            "AED 1,000.00 has been transferred from your account XXX1234.",
            "You have redeemed TouchPoints worth AED 100.00, credited to your card XX1234.",
        )) {
            val r = read(m)
            assertFalse(r is ParseResult.Ignored && r.reason == label, m)
        }
    }
}
