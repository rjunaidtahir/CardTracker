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
        val sib = "A txn on your Card 5123XXXXXXXX1234 at TABBY FZ LLC for AED 120.00 on 03/12/2026at 14:05 is approved. Your available balance is 9000.00"
        val cr = "Dear Customer, Amount of AED 120.00 from SOME SHOP has been credited to your card ending 1234. Available Limit is AED 9,000.00."
        val out = listOf("Sharjah Islamic Bank" to sib, "Other" to cr, "Emirates Islamic" to cr).joinToString(" ## ") { (b, t) ->
            "PROBE $b: ${SmsParser.parseAsBank(b, t, 1_796_300_000_000L, SmsParser.UAE_ZONE)}"
        }
        RulesPack.apply(null)
        fail(out)
    }
}
