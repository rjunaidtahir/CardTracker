package com.uaefinancial.tracker.core

import com.uaefinancial.tracker.core.ReReadGuard.CardOp
import com.uaefinancial.tracker.core.ReReadGuard.Context
import com.uaefinancial.tracker.core.ReReadGuard.Decision
import com.uaefinancial.tracker.core.ReReadGuard.Row
import com.uaefinancial.tracker.parser.BankRules
import com.uaefinancial.tracker.parser.CardType
import com.uaefinancial.tracker.parser.GlobalBanks
import com.uaefinancial.tracker.parser.Money
import com.uaefinancial.tracker.parser.ParseResult
import com.uaefinancial.tracker.parser.RulesPack
import com.uaefinancial.tracker.parser.SmsParser
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull

/**
 * 2.9.1 re-read guard with the REAL parser and a rules file: the old reading comes from one rules file, the new one from the
 * next, the key is made the way the app makes it (CardKeys.forReading), and the guard decides. Invented wordings and values.
 */
class ReReadGuardReplayTest {
    @AfterTest fun reset() = RulesPack.apply(null)

    private val known = (BankRules.banks.map { it.name } + GlobalBanks.banks.map { it.name }).map { it.lowercase() }.toSet()
    private val t0 = 1_796_000_000_000L

    private fun rule(bank: String, id: String, p: String, type: String, ct: String, extra: String = "") =
        """{"bank":"$bank","id":"$id","kind":"TRANSACTION","type":"$type","cardType":"$ct","pattern":"${p.replace("\\", "\\\\")}"$extra}"""

    private fun pack(vararg rules: String) {
        val json = """{"version":40,"minEngine":5,"banks":[],"rules":[],"ext":{"levers":{"acctToken":true},"rules":[${rules.joinToString(",")}]}}"""
        val out = RulesPack.parse(json)
        assertIs<RulesPack.Outcome.Ok>(out)
        RulesPack.apply(out.pack)
    }

    /** One message read as the app files it (no fill-in from your other cards: those are marked assumed by the app). */
    private fun read(sender: String, body: String): Pair<Row, String> {
        val r = assertIs<ParseResult.Transaction>(SmsParser.parse(sender, body, t0))
        val t = r.txn
        val product = SmsParser.packRuleById(r.ruleId)?.productName
        val key = CardKeys.forReading(t.bank, t.cardLast4, product, t.accountNotNamed || t.cardType == CardType.ACCOUNT).orEmpty()
        return Row("TXN", t.type.name, Money.toMinor(t.amount), t.currency, t.timestamp, t.bank, key, t.cardLast4.orEmpty(), t.merchant, t.cardType.name) to t.cardType.name
    }

    private fun ctx(newType: String, verified: Boolean = false, vararg keys: String) =
        Context({ it.trim().lowercase() in known }, 1, verified, false, newType, keys.toSet())

    private val noCard = rule("CBD", "r-nocard", """Card purchase of {CUR} {AMOUNT} at {MERCHANT}\. Thank you""", "PURCHASE", "CREDIT")
    private val withCard = rule("CBD", "r-card", """Card {CARD} used for {CUR} {AMOUNT} at {MERCHANT}\.""", "PURCHASE", "CREDIT")

    @Test fun blankToCardWithTheRealParser() {
        pack(noCard, withCard)
        val (old, _) = read("CBD", "Card purchase of AED 250.00 at SOME SHOP. Thank you")
        val (new, type) = read("CBD", "Card XXXX4321 used for AED 250.00 at SOME SHOP.")
        assertEquals("", old.cardKey); assertEquals("CBD ·4321", new.cardKey)
        val d = assertIs<Decision.Apply>(ReReadGuard.decide(listOf(old), listOf(new), ctx(type)))
        assertEquals(ReReadGuard.By.INFO_ADDED, d.by)
        // and back: a card turning blank is held
        val back = assertIs<Decision.Keep>(ReReadGuard.decide(listOf(new), listOf(old), ctx("CREDIT")))
        assertEquals(ReReadGuard.Reason.KEY_REMOVED, back.reason)
    }

    @Test fun maskedAccountFormsWithTheRealParser() {
        pack(rule("CBD", "r-acct", """{CUR} {AMOUNT} debited from A/c {ACCT} for {MERCHANT}\.""", "PURCHASE", "ACCOUNT"))
        val (old, _) = read("CBD", "AED 99.00 debited from A/c XXX789 for RENT CO.")
        val (new, type) = read("CBD", "AED 99.00 debited from A/c 6XXX789 for RENT CO.")
        assertEquals("CBD ·789", old.cardKey); assertEquals("CBD ·6XXX789", new.cardKey)
        val d = assertIs<Decision.Apply>(ReReadGuard.decide(listOf(old), listOf(new), ctx(type, false, old.cardKey, new.cardKey)))
        assertEquals(CardOp.ALIAS, d.moves.single().op)
        val (other, _) = read("CBD", "AED 15.00 debited from A/c 1XXX789 for RENT CO.")
        val held = assertIs<Decision.Keep>(ReReadGuard.decide(listOf(old), listOf(new), ctx(type, false, old.cardKey, new.cardKey, other.cardKey)))
        assertEquals(ReReadGuard.Reason.ALIAS_AMBIGUOUS, held.reason)
    }

    private val cash = rule("Tabby", "r-cash", """Cash of {CUR} {AMOUNT} added to your Tabby Cash""", "TRANSFER_IN", "ACCOUNT", ""","accountNotNamed":true,"fixedMerchant":"Tabby Cash top-up"""")
    private fun spend(extra: String) = rule("Tabby", "r-spend", """You spent {CUR} {AMOUNT} at {MERCHANT}\. Your Tabby Card limit""", "PURCHASE", "CREDIT", ""","accountNotNamed":true$extra""")
    private val spendBody = "You spent AED 30.00 at NOON. Your Tabby Card limit is now AED 970.00"

    @Test fun tabbyCardAndTabbyCashNeverShareAKey() {
        pack(cash, spend(""))
        val (cashRow, _) = read("Tabby", "Cash of AED 50.00 added to your Tabby Cash")
        val (oldSpend, _) = read("Tabby", spendBody)
        assertEquals(cashRow.cardKey, oldSpend.cardKey, "without a product both land on one key (the 2.9 collision)")
        pack(cash, spend(""","productName":"Tabby Card","verifiedCorrection":true"""))
        val (cashAfter, _) = read("Tabby", "Cash of AED 50.00 added to your Tabby Cash")
        val (newSpend, type) = read("Tabby", spendBody)
        assertEquals("Tabby ·????", cashAfter.cardKey, "the one not-named product keeps its key")
        assertEquals("Tabby ·Tabby Card", newSpend.cardKey)
        val v = SmsParser.packRuleById("pack:r-spend")
        assertNotNull(v); assertEquals(true, v.verifiedCorrection)
        val d = assertIs<Decision.Apply>(ReReadGuard.decide(listOf(oldSpend.copy(cardType = "ACCOUNT", counted = false)), listOf(newSpend), ctx(type, true)))
        assertEquals(true, d.allowCountedChange)
        assertEquals(null, ReReadGuard.verify(listOf(oldSpend.copy(cardType = "ACCOUNT", counted = false)), listOf(newSpend), d, listOf(newSpend)) { true })
    }
}
