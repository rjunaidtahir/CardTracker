package com.uaefinancial.tracker.learn

import com.uaefinancial.tracker.parser.ParseResult
import com.uaefinancial.tracker.parser.RulesPack
import com.uaefinancial.tracker.parser.SmsParser
import java.io.File
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertIs
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** 1 Dec 2026. Pack v51: one narrow ignore, the HDFC AutoPay reminder (future card-bill deduction notice, 2 reports in different months). */
class ShippedPackV51Test {
    private val file = listOf(File("../rules/pack.json"), File("rules/pack.json")).first { it.exists() }
    private val zone = SmsParser.UAE_ZONE
    private val received = 1_795_000_000_000L

    @BeforeTest fun load() {
        val out = RulesPack.parse(file.readText(), currentVersion = 4)
        assertIs<RulesPack.Outcome.Ok>(out, (out as? RulesPack.Outcome.Rejected)?.reason)
        assertTrue(out.pack.extRejected == null, "ext rejected: ${out.pack.extRejected}")
        assertTrue(out.pack.version >= 51)
        RulesPack.apply(out.pack)
    }
    @AfterTest fun reset() { RulesPack.apply(null) }

    private fun read(bank: String, body: String) = SmsParser.parseAsBank(bank, body, received, zone)

    @Test fun autoPayReminderIsHidden() {
        for (m in listOf("JUN", "MAR")) {
            val body = "AutoPay Reminder: Rs.1,250.00 will be deducted from HDFC Bank A/c XX1234 on 05/$m/2027 for Credit Card 5678 bill. For Query: Ask EVA https://example.com/x"
            assertIs<ParseResult.Ignored>(read("HDFC Bank", body), "got ${read("HDFC Bank", body)}")
        }
    }

    @Test fun realDebitLookAlikesAreNotIgnored() {
        val bodies = listOf(
            "Rs.1,250.00 has been debited from HDFC Bank A/c XX1234 on 05/JUN/2027 for Credit Card 5678 bill. For Query: Ask EVA https://example.com/x",
            "Rs.1,250.00 deducted from HDFC Bank A/c XX1234 on 05-06-27 for Credit Card 5678 bill payment. Avl Bal Rs.9,000.00",
            "Payment of Rs.1,250.00 received towards your HDFC Bank Credit Card 5678 on 05/JUN/2027",
        )
        for (b in bodies) assertFalse(read("HDFC Bank", b) is ParseResult.Ignored, "ignored: $b")
    }
}
