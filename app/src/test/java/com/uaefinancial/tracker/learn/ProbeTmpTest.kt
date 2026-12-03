package com.uaefinancial.tracker.learn

import com.uaefinancial.tracker.parser.RulesPack
import com.uaefinancial.tracker.parser.SmsParser
import java.io.File
import kotlin.test.Test
import kotlin.test.fail

/** Temporary read-only probe (invented values). Fails on purpose to print the readings. Never merge. */
class ProbeTmpTest {
    @Test fun probe() {
        val f = listOf(File("../rules/pack.json"), File("rules/pack.json")).first { it.exists() }
        RulesPack.apply((RulesPack.parse(f.readText(), currentVersion = 4) as RulesPack.Outcome.Ok).pack)
        val reminder = "Dear Customer, as promised please deposit the overdue payment of AED 1,250.00 for your Credit Card ending with by 05/12/2026. Please call 800123456 for assistance. To view your statement online, login to https://example.com/a. Thank you."
        val moved = "AED 1,250.00 has been transferred to your account 101XXXXXXXX01. The available balance is AED 9,000.00."
        val out = listOf("Emirates NBD" to reminder, "Emirates NBD" to moved).joinToString("\n") { (b, t) ->
            "PROBE ${SmsParser.parseAsBank(b, t, 1_796_300_000_000L, SmsParser.UAE_ZONE)}"
        }
        RulesPack.apply(null)
        fail(out)
    }
}
