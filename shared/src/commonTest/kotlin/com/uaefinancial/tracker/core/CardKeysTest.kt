package com.uaefinancial.tracker.core

import com.uaefinancial.tracker.core.CardKeys.Form
import com.uaefinancial.tracker.parser.RulesPack
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** 2.9.1 item 12 (product keys) and item 6 (masked account forms). Invented values only. */
class CardKeysTest {
    @Test fun keysOfDigitsAndNotNamedAreUnchanged() {
        assertEquals("FAB ·1234", CardKeys.of("FAB", "1234"))
        assertEquals("Tabby ·????", CardKeys.of("Tabby", null))
    }

    @Test fun aProductKeyDiffersFromTheSharedNotNamedKeyAndFromAnotherProduct() {
        val card = CardKeys.ofProduct("Tabby", "Tabby Card")
        val cash = CardKeys.ofProduct("Tabby", "Tabby Cash")
        assertEquals("Tabby ·Tabby Card", card)
        assertNotEquals(card, cash)
        assertNotEquals(card, CardKeys.of("Tabby", null))
        assertNotEquals(cash, CardKeys.of("Tabby", null))
        assertEquals(Form.PRODUCT, CardKeys.formOf(card))
        assertNull(CardKeys.last4Of(card), "a product key has no card digits")
        assertEquals("Tabby", CardKeys.bankOf(card))
    }

    @Test fun formsOfKeys() {
        assertEquals(Form.BLANK, CardKeys.formOf(null))
        assertEquals(Form.BLANK, CardKeys.formOf(""))
        assertEquals(Form.NOT_NAMED, CardKeys.formOf("ADCB ·????"))
        assertEquals(Form.DIGITS, CardKeys.formOf("HSBC UK ·789"))
        assertEquals(Form.DIGITS, CardKeys.formOf("HSBC UK ·6XXX789"))
        assertEquals("6XXX789", CardKeys.last4Of("HSBC UK ·6XXX789"))
        assertNull(CardKeys.last4Of("ADCB ·????"))
        assertEquals("HSBC UK", CardKeys.bankOf("HSBC UK ·6XXX789"))
    }

    @Test fun maskedFormCarriesNoDigit() {
        assertEquals("dXXXddd", CardKeys.maskedForm("HSBC UK ·6XXX789"))
        assertEquals("ddd", CardKeys.maskedForm("HSBC UK ·789"))
        assertEquals("blank", CardKeys.maskedForm(null))
        assertEquals("not-named", CardKeys.maskedForm("Tabby ·????"))
        assertEquals("product", CardKeys.maskedForm("Tabby ·Tabby Card"))
        for (k in listOf("A ·1234", "A ·12XXXX5678", "A ·45XXX67")) assertFalse(CardKeys.maskedForm(k).any { it.isDigit() }, k)
    }

    @Test fun digitFormsOfOneAccountAgree() {
        assertTrue(CardKeys.digitsAgree("789", "6XXX789"))
        assertTrue(CardKeys.digitsAgree("6XXX789", "789"))
        assertTrue(CardKeys.digitsAgree("1234", "XX1234"))
        assertTrue(CardKeys.digitsAgree("4567", "123XXX4567"))
    }

    @Test fun differentAccountsNeverAgree() {
        assertFalse(CardKeys.digitsAgree("789", "6XXX788"), "last digit differs")
        assertFalse(CardKeys.digitsAgree("1234", "5678"))
        assertFalse(CardKeys.digitsAgree("789", "789"), "equal forms are not an alias")
        assertFalse(CardKeys.digitsAgree("89", "6XXX789"), "fewer than three digits compared")
        assertFalse(CardKeys.digitsAgree("45XXX67", "67"), "two digits only")
        assertFalse(CardKeys.digitsAgree("1234", "1234X"), "a number never ends hidden")
        assertFalse(CardKeys.digitsAgree("????", "1234"))
        assertFalse(CardKeys.digitsAgree(null, "1234"))
        assertFalse(CardKeys.digitsAgree("Tabby Card", "1234"))
    }

    @Test fun productNamesThatCouldLookLikeANumberAreRefused() {
        assertEquals("Tabby Card", CardKeys.cleanProduct("  Tabby   Card "))
        assertNull(CardKeys.cleanProduct("1234"))
        assertNull(CardKeys.cleanProduct("XXXX"))
        assertNull(CardKeys.cleanProduct("????"))
        assertNull(CardKeys.cleanProduct("Card 12"))
        assertNull(CardKeys.cleanProduct("A"))
        assertNull(CardKeys.cleanProduct("x".repeat(41)))
        assertNull(CardKeys.cleanProduct(null))
    }

    private fun pack(extra: String): RulesPack.Pack? {
        val rule = """{"bank":"Tabby","id":"t-card","kind":"TRANSACTION","type":"PURCHASE","cardType":"CREDIT","accountNotNamed":true,""" +
            """"pattern":"You spent\\s+{CUR}\\s*{AMOUNT}\\s+at\\s+{MERCHANT}\\.\\s*Your Tabby Card limit"$extra}"""
        val json = """{"version":40,"minEngine":5,"banks":[],"rules":[],"ext":{"levers":{},"rules":[$rule]}}"""
        val out = RulesPack.parse(json)
        return (out as? RulesPack.Outcome.Ok)?.pack
    }

    @Test fun aRulesFileRuleCarriesItsProductAndItsVerifiedFlag() {
        val p = assertNotNull(pack(""","productName":"Tabby Card","verifiedCorrection":true"""))
        assertNull(p.extRejected)
        val r = p.ext!!.rules.single().rule
        assertEquals("Tabby Card", r.productName)
        assertTrue(r.verifiedCorrection)
    }

    @Test fun aRuleWithoutTheFieldsHasNone() {
        val p = assertNotNull(pack(""))
        val r = p.ext!!.rules.single().rule
        assertNull(r.productName)
        assertFalse(r.verifiedCorrection)
    }

    @Test fun aBadProductNameRejectsTheRulesFilePart() {
        val p = pack(""","productName":"1234"""")
        assertTrue(p == null || p.extRejected != null, "a digit product is refused")
    }
}
