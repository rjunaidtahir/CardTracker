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

/** 5 Dec 2026. Pack v65: two HDFC notices and an ADCB foreign-currency advert. Values are invented. */
class ShippedPackV65Test {
    private val file = listOf(File("../rules/pack.json"), File("rules/pack.json")).first { it.exists() }
    private val upi = "Notice: HDFC stopping UPI SMS alerts"
    private val forex = "Notice: HDFC Forex loading maintenance"
    private val fx = "Advert: ADCB FX cash rewards draw"

    @BeforeTest fun load() {
        val out = RulesPack.parse(file.readText(), currentVersion = 4)
        assertIs<RulesPack.Outcome.Ok>(out, (out as? RulesPack.Outcome.Rejected)?.reason)
        RulesPack.apply(out.pack)
    }
    @AfterTest fun reset() { RulesPack.apply(null) }

    private fun read(bank: String, body: String) = SmsParser.parseAsBank(bank, body, 1_795_000_000_000L, SmsParser.UAE_ZONE)

    @Test fun noticesAreIgnored() {
        for ((case, label) in listOf(
            ("HDFC Bank" to "Update! From 1 Jan 2027, HDFC Bank will stop UPI SMS alerts up to Rs.100. All UPI email alerts continue. Update email: https://example.com/a") to upi,
            ("HDFC Bank" to "Scheduled Maintenance HDFC Bank Forex Card loading via NetBanking unavailable on 12 Dec'26, 01:00-03:00 IST(2hrs) Info https://example.com/a") to forex,
            ("ADCB" to "Convert or transfer AED 500 or more in foreign currency at competitive FX rates with ADCB and get a chance to win up to AED 10,000 cash rewards. https://example.com/a") to fx,
        )) {
            val r = read(case.first, case.second)
            assertIs<ParseResult.Ignored>(r, "got $r")
            assertEquals(label, r.reason)
        }
    }

    @Test fun realMoneyIsNotHiddenByTheseEntries() {
        for ((bank, body) in listOf(
            "HDFC Bank" to "Sent Rs.80.00 From HDFC Bank A/C x1234 To SOME SHOP On 05/12/26 Ref 123456789012",
            "HDFC Bank" to "Rs.5,000.00 loaded on your HDFC Bank Forex Card ending 1234 via NetBanking.",
            "ADCB" to "AED 500.00 has been transferred in foreign currency from your account XXX1234 at ADCB.",
        )) {
            val r = read(bank, body)
            if (r is ParseResult.Ignored) for (l in listOf(upi, forex, fx)) assertNotEquals(l, r.reason, body)
        }
    }
}
