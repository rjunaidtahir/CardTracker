package com.uaefinancial.tracker.learn

import com.uaefinancial.tracker.parser.RulesPack
import com.uaefinancial.tracker.parser.SmsParser
import java.io.File
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs

/** 5 Dec 2026. Pack v63: four more apps; the mapped name only has to lead to the right bank. */
class ShippedPackV63Test {
    private val file = listOf(File("../rules/pack.json"), File("rules/pack.json")).first { it.exists() }

    @AfterTest fun reset() { RulesPack.apply(null) }

    @Test fun appNamesLeadToTheRightBank() {
        val out = RulesPack.parse(file.readText(), currentVersion = 4)
        assertIs<RulesPack.Outcome.Ok>(out, (out as? RulesPack.Outcome.Rejected)?.reason)
        RulesPack.apply(out.pack)
        for ((pkg, label, bank) in listOf(
            Triple("com.ebos.ebos", "Bank of Sharjah", "Bank of Sharjah"),
            Triple("ae.almasraf.mobileapp", "Al Masraf", "Al Masraf"),
            Triple("com.bankfab.pbg.ae.dubaifirst", "Dubai First", "Dubai First"),
            Triple("app.tabby.client", "Tabby", "Tabby"),
        )) {
            assertEquals(label, RulesPack.notificationBankFor(pkg, "title")?.bank, pkg)
            assertEquals(bank, SmsParser.bankFor(label)?.name, label)
        }
    }
}
