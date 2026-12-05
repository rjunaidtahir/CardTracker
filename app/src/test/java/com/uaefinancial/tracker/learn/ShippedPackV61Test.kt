package com.uaefinancial.tracker.learn

import com.uaefinancial.tracker.parser.RulesPack
import com.uaefinancial.tracker.parser.SmsParser
import java.io.File
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull

/** 5 Dec 2026. Pack v61: five more bank apps; their notifications are filed under the same bank as the bank's SMS. */
class ShippedPackV61Test {
    private val file = listOf(File("../rules/pack.json"), File("rules/pack.json")).first { it.exists() }

    @AfterTest fun reset() { RulesPack.apply(null) }

    @Test fun bankAppsMapToKnownBanks() {
        val out = RulesPack.parse(file.readText(), currentVersion = 4)
        assertIs<RulesPack.Outcome.Ok>(out, (out as? RulesPack.Outcome.Rejected)?.reason)
        RulesPack.apply(out.pack)
        for ((pkg, bank) in listOf(
        "com.emiratesnbd.android" to "Emirates NBD",
        "com.fab.personalbanking" to "FAB",
        "com.adcb.bank" to "ADCB",
        "com.adcb.nexgen" to "ADCB",
        "com.vipera.ts.starter.MashreqAE" to "Mashreq",
        "com.adib.mobile" to "ADIB",
        "com.emiratesislamic.android" to "Emirates Islamic",
        "ae.hsbc.hsbcuae" to "HSBC",
        "com.rak" to "RAKBANK",
        "io.wio.retail" to "Wio",
        "me.livx.android" to "Liv",
        "com.sib.retail" to "Sharjah Islamic Bank",
        "com.cbd.mobile" to "CBD",
        )) {
            assertEquals(bank, RulesPack.notificationBankFor(pkg, "title")?.bank, pkg)
            assertNotNull(SmsParser.bankFor(bank), bank)
            assertEquals(bank, SmsParser.bankFor(bank)?.name, bank)
        }
    }
}
