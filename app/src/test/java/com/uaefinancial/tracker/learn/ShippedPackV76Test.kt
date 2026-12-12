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

/** 12 Dec 2026 (11:23 loop). Pack v76: 24 shop-name category words. Names are shop names from the report (no personal data). */
class ShippedPackV76Test {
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
            "BIOHEALTH DIAGNOSTIC C" to "Health", "EASYJET" to "Travel", "TRIP DOT COM MENA TRAV, DUBAI" to "Travel",
            "LE ROYAL MERIDIEN" to "Travel", "ONE AND ONLY ROYAL MIR" to "Travel", "ST REGIS NATION TOWERS" to "Travel",
            "LOUVRE MUSEUM AD" to "Entertainment", "DUBAI MIRACLE GARDEN" to "Entertainment", "THE DUBAI BALLOON" to "Entertainment",
            "ESCAPE THE ROOM ELECTR" to "Entertainment", "BARBECUE PLUS, ABU DHABI" to "Dining & delivery", "TOSCANA PIZZERIA" to "Dining & delivery",
            "CHUAN CHINESE SEAFOOD" to "Dining & delivery", "ASADOR DE ARANDA ENTER" to "Dining & delivery", "TASHAS THE GALLERIA JU" to "Dining & delivery",
            "SALT KITE BEACH" to "Dining & delivery", "SPIRES TUTORING" to "Education", "FIRSTCRY RETAIL DWC LL" to "Shopping",
            "MYNTRA" to "Shopping", "JASMINE JEWELLERY, AL AIN" to "Shopping", "THE GIFT WRAP BOUTIQUE" to "Shopping",
            "BLINKIT" to "Groceries", "AL AIN CO-OP-AL AMERIA, AL AIN" to "Groceries", "NEW W MART AL FURJAN, DUBAI" to "Groceries",
        )
        for ((n, c) in want) assertEquals(id(c), cat(n), n)
    }

    /** Names the review left alone must still be Other (no word reaches them). */
    @Test fun unrelatedNamesStayOther() {
        for (n in listOf("MIRAGE RECREATIONAL SE", "SMILES FOOD", "TAMLEEK", "NATIONAL DAIRY LLC", "SAFA AUTOMOTIVE LLC DUBAI", "RUKN JEBAL TOURUS", "DIAL A TIRE LLC", "NOQODI ONLINE DUBAI"))
            assertEquals(CategoryRules.OTHER, cat(n), n)
    }
}
