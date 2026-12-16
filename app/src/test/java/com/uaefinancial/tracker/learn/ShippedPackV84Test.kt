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
import kotlin.test.assertNull

/** 16 Dec 2026 (accuracy loop 11-23, v84). Deem overdue reminder ignore. Values are invented. */
class ShippedPackV84Test {
    private val file = listOf(File("../rules/pack.json"), File("rules/pack.json")).first { it.exists() }

    @BeforeTest fun load() {
        val out = RulesPack.parse(file.readText(), currentVersion = 4)
        assertIs<RulesPack.Outcome.Ok>(out, (out as? RulesPack.Outcome.Rejected)?.reason)
        assertNull(out.pack.extRejected)
        RulesPack.apply(out.pack)
    }
    @AfterTest fun reset() { RulesPack.apply(null) }

    private fun read(bank: String, body: String) = SmsParser.parseAsBank(bank, body, 1_797_240_600_000L, SmsParser.UAE_ZONE)

    private fun overdue(cur: String, due: String, min: String) =
        "Dear Customer, a payment of $cur $due is overdue on you Deem credit card. Min amt due $cur $min.Late fee apply. Pay now. TCA"

    @Test fun overdueReminderIsIgnoredWhateverTheCurrency() {
        for ((cur, v) in listOf("AED" to "1,234.50", "SAR" to "100.00", "USD" to "20", "INR" to "1,00,000.00", "KWD" to "50.500")) {
            assertIs<ParseResult.Ignored>(read("Deem", overdue(cur, v, "100.00")), cur)
            assertIs<ParseResult.Ignored>(SmsParser.parse("DEEM", overdue(cur, v, "100.00"), 1_797_240_600_000L, SmsParser.UAE_ZONE), cur)
        }
    }

    @Test fun nearestDeemTransactionIsNotHidden() {
        val spent = "Your Deem Credit card ending 1234 was used for AED 100.00 at CARREFOUR. Available limit AED 900.00"
        assertEquals(false, read("Deem", spent) is ParseResult.Ignored)
    }

    @Test fun reminderWithARealPurchaseAppendedIsNotHidden() {
        val body = overdue("AED", "1,234.50", "100.00") + " Your card was used for AED 55.00 at NOON."
        assertEquals(false, read("Deem", body) is ParseResult.Ignored)
    }

    @Test fun otherBanksWithTheSameWordingAreUntouched() {
        assertEquals(false, read("Other", overdue("AED", "1,234.50", "100.00")) is ParseResult.Ignored)
    }
}
