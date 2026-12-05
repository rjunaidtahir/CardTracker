package com.uaefinancial.tracker.learn

import com.uaefinancial.tracker.parser.RulesPack
import com.uaefinancial.tracker.parser.SmsParser
import java.io.File
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

/** 5 Dec 2026. Pack v62: more bank apps and phone wallets; the mapped name only has to lead to the right bank. */
class ShippedPackV62Test {
    private val file = listOf(File("../rules/pack.json"), File("rules/pack.json")).first { it.exists() }

    @AfterTest fun reset() { RulesPack.apply(null) }

    @Test fun appNamesLeadToTheRightBank() {
        val out = RulesPack.parse(file.readText(), currentVersion = 4)
        assertIs<RulesPack.Outcome.Ok>(out, (out as? RulesPack.Outcome.Rejected)?.reason)
        RulesPack.apply(out.pack)
        for ((pkg, label, bank) in listOf(
            Triple("com.dib.app", "DubaiIslamic", "Dubai Islamic Bank"),
            Triple("com.sib.retail", "SharjahIslamic", "Sharjah Islamic Bank"),
            Triple("com.vipera.nbf", "NBF", "NBF"),
            Triple("com.silverlake.cbimobileretail", "CBI", "CBI"),
            Triple("com.citibank.mobile.citiuaePAT", "Citibank", "Citibank"),
            Triple("com.scb.ae.bmw", "Standard Chartered", "Standard Chartered"),
            Triple("com.cbt.ajmandigital", "Ajman Bank", "Ajman Bank"),
            Triple("com.uab.personal", "UAB", "UAB"),
            Triple("com.invest.digiapp", "InvestBank", "InvestBank"),
            Triple("com.arabbank.arabiplc", "Arab Bank", "Arab Bank"),
            Triple("com.mbankuae.amcb", "MBank", "Emirates Post / Al Maryah"),
            Triple("com.ruya.bank", "Ruya", "Ruya"),
            Triple("com.google.android.apps.walletnfcrel", "Wallet", "Wallet"),
            Triple("com.samsung.android.spay", "Wallet", "Wallet"),
        )) {
            assertEquals(label, RulesPack.notificationBankFor(pkg, "title")?.bank, pkg)
            assertEquals(bank, SmsParser.bankFor(label)?.name, label)
        }
        assertTrue("wallet" in SmsParser.aggregatorBanks)
    }
}
