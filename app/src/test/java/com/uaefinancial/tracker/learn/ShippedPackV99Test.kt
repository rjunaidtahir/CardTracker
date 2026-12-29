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

/** 29 Dec 2026 (accuracy loop 23-23, v99). Wio instalment advert that was recorded as a purchase. All values are invented. */
class ShippedPackV99Test {
    private val file = listOf(File("../rules/pack.json"), File("rules/pack.json")).first { it.exists() }

    @BeforeTest fun load() {
        val out = RulesPack.parse(file.readText(), currentVersion = 4)
        assertIs<RulesPack.Outcome.Ok>(out, (out as? RulesPack.Outcome.Rejected)?.reason)
        assertNull(out.pack.extRejected)
        RulesPack.apply(out.pack)
    }
    @AfterTest fun reset() { RulesPack.apply(null) }

    private fun read(bank: String, body: String) = SmsParser.parseAsBank(bank, body, 1_797_240_600_000L, SmsParser.UAE_ZONE)

    private fun advert(cur: String, a: String, b: String, n: Int, rate: Int) =
        "\uD83E\uDD14 Pay back as low as $cur $a monthly. Split your recent purchase of $cur $b over $n months. Or go $rate% interest over $n months. Your call."

    @Test fun advertIsHiddenForEveryCurrency() {
        for (cur in listOf("AED", "SAR", "USD", "EUR", "GBP", "INR", "PKR", "KWD"))
            for (text in listOf(advert(cur, "123.45", "1,234.00", 6, 0), advert(cur, "50", "300.50", 12, 3).removePrefix("\uD83E\uDD14 ")))
                assertIs<ParseResult.Ignored>(read("Wio", text), text)
    }

    @Test fun advertWithATransactionAppendedIsNotHidden() {
        val t = advert("AED", "123.45", "1,234.00", 6, 0) + " Payment of AED 55.00 was done at Noon using your Wio Personal card 1234 with Own AED funds"
        assert(read("Wio", t) !is ParseResult.Ignored) { "${read("Wio", t)}" }
    }

    @Test fun nearestRealWioMessagesAreNotHidden() {
        for (body in listOf(
            "Payment of AED 55.00 was done at Noon using your Wio Personal card 1234 with Own AED funds",
            "Payment of AED 55.00 was done at Jazz Lounge Spa using your Wio Personal card 1234 with Own AED funds",
            "AED 500.00 added to your Wio account.",
            "Payment of AED 25.00 (AED 25.00) at Uber was cancelled and the amount has been credited back to your Wio Personal card ending with 1234.",
        )) assert(read("Wio", body) !is ParseResult.Ignored) { "$body -> ${read("Wio", body)}" }
    }

    @Test fun otherBanksAreNotAffected() {
        assert(read("Mashreq", advert("AED", "123.45", "1,234.00", 6, 0)) !is ParseResult.Ignored)
    }
}
