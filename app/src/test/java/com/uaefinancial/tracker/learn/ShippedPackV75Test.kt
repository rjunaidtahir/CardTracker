package com.uaefinancial.tracker.learn

import com.uaefinancial.tracker.parser.CategoryRules
import com.uaefinancial.tracker.parser.RulesPack
import com.uaefinancial.tracker.parser.TxnType
import java.io.File
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull

/** 11 Dec 2026 (11:23 loop). Pack v75: 13 shop-name category words. Names are shop names from the report (no personal data). */
class ShippedPackV75Test {
    private val file = listOf(File("../rules/pack.json"), File("rules/pack.json")).first { it.exists() }

    @BeforeTest fun load() {
        val out = RulesPack.parse(file.readText(), currentVersion = 4)
        assertIs<RulesPack.Outcome.Ok>(out, (out as? RulesPack.Outcome.Rejected)?.reason)
        assertNull(out.pack.extRejected)
        RulesPack.apply(out.pack)
    }
    @AfterTest fun reset() { RulesPack.apply(null) }

    private fun cat(name: String) = CategoryRules.guess(name, TxnType.PURCHASE)
    private fun id(name: String) = CategoryRules.defaults.first { it.name == name }.id

    @Test fun newWordsFileUnderTheChosenCategory() {
        val want = mapOf(
            "FALAFIL AL ASTORAH C" to "Dining & delivery", "EXPRESS EAT AND DRINK" to "Dining & delivery", "THE WOODEN SPOON RES DUBAI" to "Dining & delivery",
            "SHARJAH CO-OP HALWAN" to "Groceries", "MULTI MART SPKT" to "Groceries", "TARMEEM ORTHOPEDIC, ABUDHABI" to "Health",
            "DUBAI GEM PRIVATE SCHO" to "Education", "UNIVERSAL TRVL&TOURIS" to "Travel", "KIDDOS FOR RECREATIONA DUBAI" to "Entertainment",
            "CREEK PARK DUBAI" to "Entertainment", "SAIF ZONE AUTHORITY" to "Government & fees", "ABU DHABI DISTRIBUTION" to "Utilities & bills",
            "LANDMARK RETAIL INVEST" to "Shopping", "IPHIX MOBILE PHONES AN" to "Shopping",
        )
        for ((n, c) in want) assertEquals(id(c), cat(n), n)
    }

    /** Names the review left alone must still be Other (no word reaches them). */
    @Test fun unrelatedNamesStayOther() {
        for (n in listOf("MIRAGE RECREATIONAL SE", "SMILES FOOD", "TAMLEEK", "NATIONAL DAIRY LLC", "SAFA AUTOMOTIVE LLC DUBAI", "RUKN JEBAL TOURUS", "DIAL A TIRE LLC", "NOQODI ONLINE DUBAI"))
            assertEquals(CategoryRules.OTHER, cat(n), n)
    }
}
