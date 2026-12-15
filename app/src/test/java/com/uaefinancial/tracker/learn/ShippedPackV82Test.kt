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
import kotlin.test.assertNotEquals

/** 15 Dec 2026 (accuracy loop, v82): 25 shop-name category words. Names are shop names only, no personal data. */
class ShippedPackV82Test {
    private val file = listOf(File("../rules/pack.json"), File("rules/pack.json")).first { it.exists() }

    @BeforeTest fun load() {
        val out = RulesPack.parse(file.readText(), currentVersion = 4)
        assertIs<RulesPack.Outcome.Ok>(out, (out as? RulesPack.Outcome.Rejected)?.reason)
        RulesPack.apply(out.pack)
    }
    @AfterTest fun reset() { RulesPack.apply(null) }

    private fun id(cat: String) = CategoryRules.defaults.first { it.name == cat }.id
    private fun guess(n: String) = CategoryRules.guess(n, TxnType.PURCHASE)

    @Test fun newWordsFileWhereChosen() {
        assertEquals(id("Shopping"), guess("MIU MIU ROMA BABUINO, ROME"))
        assertEquals(id("Shopping"), guess("DYSON.AE, DUBAI"))
        assertEquals(id("Travel"), guess("MARRIOTT GROSVENOR SQU, LONDON"))
        assertEquals(id("Travel"), guess("THE JUMEIRAH BEACH HOT, DUBAI"))
        assertEquals(id("Health"), guess("ANATOMY REHAB LLC, DUBAI"))
        assertEquals(id("Government & fees"), guess("DUBAI DIGITAL AUTHORITY"))
        assertEquals(id("Insurance"), guess("AIG EUROPE LIMITED, LONDON"))
        assertEquals(id("Entertainment"), guess("ART DUBAI FAIR FZ LLC, DUBAI"))
        assertEquals(id("Dining & delivery"), guess("MANGAL STEAK HOUSE, BAKI"))
    }

    @Test fun lookAlikesAreNotMoved() {
        // a tea lounge in a hotel is not filed as Travel by a word for the hotel names
        assertNotEquals(id("Travel"), guess("JW MARRIOTT TEA LOUNGE"))
        // built-in keywords still win
        assertEquals(id("Groceries"), guess("CARREFOUR CITY"))
        assertEquals(id("Dining & delivery"), guess("NOON FOOD"))
    }
}
