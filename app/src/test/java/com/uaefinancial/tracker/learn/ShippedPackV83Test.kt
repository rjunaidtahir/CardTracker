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

/** 15 Dec 2026 (accuracy loop 23-23, v83). One Tabby raffle advert ignore. Values are invented. */
class ShippedPackV83Test {
    private val file = listOf(File("../rules/pack.json"), File("rules/pack.json")).first { it.exists() }

    @BeforeTest fun load() {
        val out = RulesPack.parse(file.readText(), currentVersion = 4)
        assertIs<RulesPack.Outcome.Ok>(out, (out as? RulesPack.Outcome.Rejected)?.reason)
        assertNull(out.pack.extRejected)
        RulesPack.apply(out.pack)
    }
    @AfterTest fun reset() { RulesPack.apply(null) }

    private fun read(bank: String, body: String) = SmsParser.parseAsBank(bank, body, 1_797_240_600_000L, SmsParser.UAE_ZONE)

    private fun raffle(month: String, cur: String, up: String, per: String, entries: String, closes: String) =
        "Join our $month raffle for a chance to win 20% cashback, up to $cur $up. Every $cur $per you spend with Cash Card " +
            "or send abroad adds $entries. Closes $closes: https://example.com/r1"

    @Test fun raffleAdvertIsIgnoredWhateverTheCurrencyAndMonth() {
        for ((cur, up) in listOf("AED" to "5,000", "SAR" to "1,000.00", "USD" to "200", "INR" to "10,00,000.00", "KWD" to "50.500")) {
            for (month in listOf("December", "January")) {
                val r = read("Tabby", raffle(month, cur, up, "100.00", "1 entry", "31 Dec"))
                assertIs<ParseResult.Ignored>(r, "$cur $month")
            }
        }
        assertIs<ParseResult.Ignored>(read("Tabby", raffle("February", "AED", "5,000", "50.00", "2 entries", "28 Feb 2027")))
    }

    @Test fun nearestTabbyTransactionsAreNotHidden() {
        val spent = "You spent AED 100.00 at CARREFOUR. Your available Tabby Card limit is now AED 900.00. You can split up to 4 months. For more, go to the Tabby app"
        assertIs<ParseResult.Transaction>(read("Tabby", spent))
        val sent = "You sent AED 100.00 to SAMPLE LLC. Your new balance is AED 900.00. For more details, go to the Tabby app."
        assertIs<ParseResult.Transaction>(read("Tabby", sent))
    }

    @Test fun advertWithARealSpendAppendedIsNotHidden() {
        val body = raffle("December", "AED", "5,000", "100.00", "1 entry", "31 Dec") +
            " You spent AED 55.00 at NOON. Your available Tabby Card limit is now AED 900.00. You can split up to 4 months."
        assertEquals(false, read("Tabby", body) is ParseResult.Ignored)
    }

    @Test fun otherBanksWithTheSameWordingAreUntouched() {
        assertEquals(false, read("Other", raffle("December", "AED", "5,000", "100.00", "1 entry", "31 Dec")) is ParseResult.Ignored)
    }
}
