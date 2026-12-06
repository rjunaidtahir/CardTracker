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

/** 6 Dec 2026. Pack v67: Emirates NBD "credited to your account no. ... LOCAL TRANSFER; LIV REF" is money in, not a card payment. Values are invented. */
class ShippedPackV67Test {
    private val file = listOf(File("../rules/pack.json"), File("rules/pack.json")).first { it.exists() }
    private val id = "pack:enbd-credited-local-transfer-20261206"

    @BeforeTest fun load() {
        val out = RulesPack.parse(file.readText(), currentVersion = 4)
        assertIs<RulesPack.Outcome.Ok>(out, (out as? RulesPack.Outcome.Rejected)?.reason)
        RulesPack.apply(out.pack)
    }
    @AfterTest fun reset() { RulesPack.apply(null) }

    private fun read(body: String) = SmsParser.parseAsBank("Emirates NBD", body, 1_795_000_000_000L, SmsParser.UAE_ZONE)

    @Test fun localTransferCreditIsMoneyInOnTheAccount() {
        for (note in listOf("MSG-CREDIT CARD PAYMENT", "MSG-RENT", "MSG-SALARY")) {
            val r = read("AED 1,500.00 has been credited to your account no. 101-12345-01 LOCAL TRANSFER; LIV REF .-TR12345678;$note")
            assertIs<ParseResult.Transaction>(r, "got $r")
            assertEquals("TRANSFER_IN", r.txn.type.name)
            assertEquals("1500.00", r.txn.amount.toString())
            assertEquals("4501", r.txn.cardLast4)
            assertEquals(id, r.ruleId)
        }
    }

    @Test fun lookAlikesAreNotChanged() {
        val card = read("Thank you for your payment of AED 1,500.00 towards your Emirates NBD credit card ending 1234")
        assertIs<ParseResult.Transaction>(card); assertEquals("PAYMENT", card.txn.type.name)
        val debit = read("AED 1,500.00 has been debited from your account no. 101-12345-01 LOCAL TRANSFER; LIV REF .-TR12345678;MSG-CREDIT CARD PAYMENT")
        if (debit is ParseResult.Transaction) assertEquals(false, debit.ruleId == id)
        val other = read("AED 1,500.00 has been credited to your account no. 101-12345-01 INTERNATIONAL TRANSFER. The available balance is AED 5,000.00")
        assertIs<ParseResult.Transaction>(other); assertEquals("TRANSFER_IN", other.txn.type.name)
    }
}
