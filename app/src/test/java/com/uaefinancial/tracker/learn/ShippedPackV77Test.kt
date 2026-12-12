package com.uaefinancial.tracker.learn

import com.uaefinancial.tracker.parser.ParseResult
import com.uaefinancial.tracker.parser.RulesPack
import com.uaefinancial.tracker.parser.SmsParser
import java.io.File
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** 13 Dec 2026. Pack v77: phone credit sent by another du number is not bank money (owner ruling). Values are invented. */
class ShippedPackV77Test {
    private val file = listOf(File("../rules/pack.json"), File("rules/pack.json")).first { it.exists() }

    @BeforeTest fun load() {
        val out = RulesPack.parse(file.readText(), currentVersion = 4)
        assertIs<RulesPack.Outcome.Ok>(out, (out as? RulesPack.Outcome.Rejected)?.reason)
        assertNull(out.pack.extRejected)
        RulesPack.apply(out.pack)
    }
    @AfterTest fun reset() { RulesPack.apply(null) }

    private fun read(bank: String, body: String) = SmsParser.parseAsBank(bank, body, 1_796_000_000_000L, SmsParser.UAE_ZONE)
    private fun notIgnoredByPack(body: String, bank: String = "Emirates NBD") {
        val r = read(bank, body)
        assertTrue(!(r is ParseResult.Ignored && r.fromPack), "pack ignore applied: $body $r")
    }

    @Test fun duCreditReceivedIsIgnored() {
        for (label in listOf("Other (DU.)", "Other")) {
            assertIs<ParseResult.Ignored>(read(label, "971500000000 has transferred AED 10 to you."), label)
            assertIs<ParseResult.Ignored>(read(label, "971500000000 has transferred AED 12.50 to you"), label)
        }
    }

    @Test fun nearbyMoneyMessagesAreNotHidden() {
        notIgnoredByPack("AED 500.00 has been transferred to your account 101XXX12345XX01. The available balance is AED 900.00.")
        notIgnoredByPack("JOHN SMITH has transferred AED 500.00 to you.")
        notIgnoredByPack("971500000000 has transferred AED 500.00 to your account 101XXX12345XX01.")
        notIgnoredByPack("971500000000 has transferred AED 500.00 to you. Your account 101XXX12345XX01 has been credited.")
        notIgnoredByPack("You have transferred AED 10 to 971500000000.", "Other (DU.)")
    }
}
