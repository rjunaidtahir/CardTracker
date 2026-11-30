package com.uaefinancial.tracker.learn

import com.uaefinancial.tracker.core.ReadingGuard
import com.uaefinancial.tracker.core.ReadingGuard.Line
import com.uaefinancial.tracker.parser.ReadingPolicy
import com.uaefinancial.tracker.parser.RulesPack
import java.io.File
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * 30 Nov 2026. Pack v44: turns on the `keyChange` lever for Wio only (`readingPolicy.applyKeyChangeFor`).
 * Cause: once a Wio account number (e.g. 2407) is known, every older Wio message that does not name an account re-reads to
 * "Wio 2407" instead of "Wio ????"; the app held each of those as "card or account, card digits" in Needs review.
 * With the lever, a re-read that changes ONLY the card or account key is applied (old key moved to the new one).
 */
class ShippedPackV44Test {
    private val file = listOf(File("../rules/pack.json"), File("rules/pack.json")).first { it.exists() }

    @BeforeTest fun load() {
        val out = RulesPack.parse(file.readText(), currentVersion = 4)
        assertIs<RulesPack.Outcome.Ok>(out, (out as? RulesPack.Outcome.Rejected)?.reason)
        assertTrue(out.pack.extRejected == null, "ext rejected: ${out.pack.extRejected}")
        assertTrue(out.pack.version >= 44)
        RulesPack.apply(out.pack)
    }
    @AfterTest fun reset() { RulesPack.apply(null) }

    @Test fun keyChangeBanksAreListed() {
        assertEquals(setOf("wio", "adcb", "emirates nbd", "cbd", "emirates islamic", "fab", "tabby", "icici bank", "kotak mahindra bank"), ReadingPolicy.keyChangeBanks)
    }

    private val before = Line("TXN", "TRANSFER_IN", 3_375, "AED", 1_795_000_000_000, "Wio", "Wio ·????", "", "Interest")

    @Test fun unnamedAccountResolvingToTheKnownAccountIsAKeyChange() {
        val after = before.copy(cardKey = "Wio ·2407", last4 = "2407")
        assertEquals(listOf("Wio ·????" to "Wio ·2407"), ReadingGuard.keyChanges(listOf(before), listOf(after)))
    }

    @Test fun anyMoneyChangeIsStillHeld() {
        val key = before.copy(cardKey = "Wio ·2407", last4 = "2407")
        assertNull(ReadingGuard.keyChanges(listOf(before), listOf(key.copy(amountMinor = 3_000))))
        assertNull(ReadingGuard.keyChanges(listOf(before), listOf(key.copy(type = "TRANSFER_OUT"))))
        assertNull(ReadingGuard.keyChanges(listOf(before), listOf(key.copy(currency = "USD"))))
        assertNull(ReadingGuard.keyChanges(listOf(before), listOf(key.copy(bank = "ADCB"))))
        assertNull(ReadingGuard.keyChanges(listOf(before), emptyList()))
    }
}
