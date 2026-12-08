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
import kotlin.test.assertTrue

/** 8 Dec 2026 (11:23 loop). Pack v71: two notice ignores, gated ask entries, category words. Values are invented. */
class ShippedPackV71Test {
    private val file = listOf(File("../rules/pack.json"), File("rules/pack.json")).first { it.exists() }

    @BeforeTest fun load() {
        val out = RulesPack.parse(file.readText(), currentVersion = 4)
        assertIs<RulesPack.Outcome.Ok>(out, (out as? RulesPack.Outcome.Rejected)?.reason)
        assertNull(out.pack.extRejected)
        RulesPack.apply(out.pack)
    }
    @AfterTest fun reset() { RulesPack.apply(null) }

    private fun read(bank: String, body: String) = SmsParser.parseAsBank(bank, body, 1_796_000_000_000L, SmsParser.UAE_ZONE)
    private fun txn(bank: String, body: String): com.uaefinancial.tracker.parser.ParsedTransaction {
        val r = read(bank, body); assertIs<ParseResult.Transaction>(r, "got $r"); return r.txn
    }
    private fun ruleOf(bank: String, body: String): String? = (read(bank, body) as? ParseResult.Transaction)?.ruleId

    @Test fun noticesAreIgnored() {
        assertIs<ParseResult.Ignored>(read("Other", "Dear Customer, due to a technical issue, you may have received an incorrect SMS from the Bank regarding an overdue payment of AED 150.00 on your Credit Card. Please disregard the message and we apologize for the inconvenience."))
        assertIs<ParseResult.Ignored>(read("Other", "The payment of your Emirates Islamic card starting with 123456* is overdue. Please pay the minimum amount of AED 250.00 or more to regularize your card payment. Thank you."))
    }

    @Test fun nearestRealMessagesAreNotHidden() {
        assertTrue(read("Other", "Dear Customer, due to a technical issue, you may have received an incorrect SMS from the Bank regarding an overdue payment of AED 150.00 on your Credit Card. Please disregard the message and we apologize for the inconvenience. Your card ending 1234 was debited AED 50.00 at SHOP.") !is ParseResult.Ignored)
        assertTrue(read("Other", "The payment of your Emirates Islamic card starting with 123456* is overdue. Please pay the minimum amount of AED 250.00 or more to regularize your card payment. Thank you. Your card ending 1234 was debited AED 50.00 at SHOP.") !is ParseResult.Ignored)
        assertTrue(read("Emirates Islamic", "Dear Customer, your credit card ending 1234 was used for AED 45.50 at NOON on 07-12-2026. Available limit AED 9,000.00") !is ParseResult.Ignored)
        assertTrue(read("Emirates Islamic", "Payment of AED 500.00 received on your card ending 1234. Thank you.") !is ParseResult.Ignored)
    }

    @Test fun gatedAskEntriesAreLoadedAndOlderFieldsUnchanged() {
        val fields = RulesPack.ask.flatMap { it.fields }.toSet()
        assertTrue(fields.containsAll(listOf("fullerWords", "layout", "currency", "dateShape", "accountForm", "senderId", "localEvidence")), fields.toString())
    }
}
