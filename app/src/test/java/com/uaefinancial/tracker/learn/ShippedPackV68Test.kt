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
import kotlin.test.assertNotEquals

/** 6 Dec 2026. Pack v68: HDFC Bank "We have remitted Rs .. to <payee> with <bank> vide your ref .." is money out, source account not named. Values are invented. */
class ShippedPackV68Test {
    private val file = listOf(File("../rules/pack.json"), File("rules/pack.json")).first { it.exists() }
    private val id = "pack:hdfc-remitted-to-beneficiary-20261206"

    @BeforeTest fun load() {
        val out = RulesPack.parse(file.readText(), currentVersion = 4)
        assertIs<RulesPack.Outcome.Ok>(out, (out as? RulesPack.Outcome.Rejected)?.reason)
        RulesPack.apply(out.pack)
    }
    @AfterTest fun reset() { RulesPack.apply(null) }

    private fun read(body: String) = SmsParser.parseAsBank("HDFC Bank", body, 1_795_000_000_000L, SmsParser.UAE_ZONE)

    @Test fun remittanceIsMoneyOutOfTheAccount() {
        for ((amount, payee) in listOf("12345.50" to "JOHN DOE XXXX1234", "5.25" to "SAMPLE PAYEE 4821", "800.00" to "A B 1111")) {
            val r = read("We have remitted Rs $amount to $payee with PUNJAB NATIONAL BAN vide your ref 123456789 HDFC BANK")
            assertIs<ParseResult.Transaction>(r, "got $r")
            assertEquals("TRANSFER_OUT", r.txn.type.name)
            assertEquals("INR", r.txn.currency)
            assertEquals(amount, r.txn.amount.toString())
            assertEquals(true, r.txn.accountNotNamed)
            assertEquals(id, r.ruleId)
        }
    }

    @Test fun otherHdfcMessagesAreNotChanged() {
        val credit = read("Rs 500.00 credited to your HDFC Bank account XX1234 on 05-12-2026 from JOHN DOE")
        assertIs<ParseResult.Transaction>(credit); assertEquals("TRANSFER_IN", credit.txn.type.name)
        val other = read("Thanks for paying HDFC Bank Card 1234 for Rs 450.00 at SHOP on 05-12-2026 10:00")
        if (other is ParseResult.Transaction) assertNotEquals(id, other.ruleId)
    }
}
