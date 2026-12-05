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

/** 5 Dec 2026. Pack v66: a RAKBANK minimum-due reminder and a CBI overdue-instalment reminder. Values are invented. */
class ShippedPackV66Test {
    private val file = listOf(File("../rules/pack.json"), File("rules/pack.json")).first { it.exists() }
    private val rak = "Reminder: RAKBANK pay minimum due"
    private val cbi = "Reminder: CBI overdue instalment"

    @BeforeTest fun load() {
        val out = RulesPack.parse(file.readText(), currentVersion = 4)
        assertIs<RulesPack.Outcome.Ok>(out, (out as? RulesPack.Outcome.Rejected)?.reason)
        RulesPack.apply(out.pack)
    }
    @AfterTest fun reset() { RulesPack.apply(null) }

    private fun read(bank: String, body: String) = SmsParser.parseAsBank(bank, body, 1_795_000_000_000L, SmsParser.UAE_ZONE)

    @Test fun remindersAreIgnored() {
        for ((case, label) in listOf(
            ("RAKBANK" to "Hello. A reminder to pay the minimum due of AED 120.00 on your Card 1234.5678 by 20/12/2026. Please ignore if already paid. For support, please call 600000000.") to rak,
            ("CBI" to "Dear SAMPLE NAME this is a polite reminder that there is an overdue installment of AED 500.00 on your account No. 1000000000000000 which must be paid immediately to avoid legal proceedings. If payment has already been made, please disregard this message. For assistance, call us on 600000000. Thank you") to cbi,
        )) {
            val r = read(case.first, case.second)
            assertIs<ParseResult.Ignored>(r, "got $r")
            assertEquals(label, r.reason)
        }
    }

    @Test fun realMoneyIsNotHiddenByTheseEntries() {
        for ((bank, body) in listOf(
            "RAKBANK" to "We have received your payment of AED 120.00 on your Card 1234.5678. Thank you.",
            "RAKBANK" to "AED 120.00 was spent on your Card 1234.5678 at SOME SHOP on 05/12/2026.",
            "CBI" to "AED 500.00 has been debited from your account No. 1000000000000000 towards your installment.",
        )) {
            val r = read(bank, body)
            if (r is ParseResult.Ignored) for (l in listOf(rak, cbi)) assertNotEquals(l, r.reason, body)
        }
    }
}
