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

/** 6 Dec 2026. Pack v67: Sharjah Islamic card-due notices whose due date has no year (the parser cannot read them). Values are invented. */
class ShippedPackV67Test {
    private val file = listOf(File("../rules/pack.json"), File("rules/pack.json")).first { it.exists() }
    private val label = "Card due notice: due date has no year"
    private val bank = "Sharjah Islamic Bank"

    @BeforeTest fun load() {
        val out = RulesPack.parse(file.readText(), currentVersion = 4)
        assertIs<RulesPack.Outcome.Ok>(out, (out as? RulesPack.Outcome.Rejected)?.reason)
        RulesPack.apply(out.pack)
    }
    @AfterTest fun reset() { RulesPack.apply(null) }

    private fun read(body: String) = SmsParser.parseAsBank(bank, body, 1_795_000_000_000L, SmsParser.UAE_ZONE)

    @Test fun cardDueWithoutYearIsIgnored() {
        for (due in listOf("28-DEC", "05-JAN", "7 Dec")) {
            val r = read("Covered Card ending with 1234 payment is due on $due,outstanding amount is AED 1,234.50, minimum payment due is AED 100.00, Ensure paying before the due date.")
            assertIs<ParseResult.Ignored>(r, "got $r")
            assertEquals(label, r.reason)
        }
    }

    @Test fun realMoneyIsNotHiddenByThisEntry() {
        for (body in listOf(
            "AED 250.00 was spent on your Credit Card ending 1234 at SOME SHOP on 05-12-2026. Available limit AED 9,000.00",
            "Payment of AED 100.00 received on your Credit Card ending 1234. Thank you.",
            "Your Card ending with 1234 payment is due on 28-12-2026, outstanding amount is AED 1,234.50, minimum payment due is AED 100.00",
        )) {
            val r = read(body)
            if (r is ParseResult.Ignored) assertNotEquals(label, r.reason, body)
        }
    }
}
