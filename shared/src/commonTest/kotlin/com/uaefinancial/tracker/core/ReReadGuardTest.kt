package com.uaefinancial.tracker.core

import com.uaefinancial.tracker.core.ReReadGuard.By
import com.uaefinancial.tracker.core.ReReadGuard.CardInfo
import com.uaefinancial.tracker.core.ReReadGuard.CardOp
import com.uaefinancial.tracker.core.ReReadGuard.Context
import com.uaefinancial.tracker.core.ReReadGuard.Decision
import com.uaefinancial.tracker.core.ReReadGuard.Move
import com.uaefinancial.tracker.core.ReReadGuard.Reason
import com.uaefinancial.tracker.core.ReReadGuard.Row
import com.uaefinancial.tracker.parser.BankRules
import com.uaefinancial.tracker.parser.GlobalBanks
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.test.fail

/**
 * 2.9.1 items 2, 3, 4, 6, 12: the re-read guard compares the old and new reading field by field and applies only proven cases.
 * Every case runs for EVERY bank the app knows (built-in and directory), so no bank is special-cased. Invented values only.
 */
class ReReadGuardTest {
    private val names: List<String> = (BankRules.banks.map { it.name } + GlobalBanks.banks.map { it.name }).distinct()
    private val known: Set<String> = names.map { it.trim().lowercase() }.toSet()
    private val knownBank: (String) -> Boolean = { it.trim().lowercase() in known }
    private val t0 = 1_796_000_000_000L

    private fun row(bank: String, key: String, last4: String = CardKeys.last4Of(key).orEmpty(), type: String = "PURCHASE", amount: Long = 12_550,
                    currency: String = "AED", merchant: String = "Carrefour", ts: Long = t0, cardType: String = if (key.isBlank()) "" else "CREDIT", counted: Boolean = true) =
        Row("TXN", type, amount, currency, ts, bank, key, last4, merchant, cardType, counted)

    private fun ctx(newCardType: String = "CREDIT", vararg keys: String, verified: Boolean = false, assumed: Boolean = false, messages: Int = 1,
                    keyChangeBank: Boolean = false, policy: String? = null, softNew: Boolean = false) =
        Context(knownBank, messages, verified, assumed, newCardType, keys.toSet(), keyChangeBank, { policy }, softNew)

    private fun decide(b: Row, a: Row, c: Context = ctx()) = ReReadGuard.decide(listOf(b), listOf(a), c)

    private fun assertHeld(d: Decision, reason: String, bank: String) {
        val k = d as? Decision.Keep ?: fail("$bank: expected held $reason, got $d")
        assertEquals(reason, k.reason, bank)
        assertTrue(k.review, "$bank: a held change shows a review card")
    }

    private fun assertApplied(d: Decision, by: String, bank: String): Decision.Apply {
        val a = d as? Decision.Apply ?: fail("$bank: expected applied by $by, got $d")
        assertEquals(by, a.by, bank)
        return a
    }

    private fun forEveryBank(block: (String) -> Unit) { assertTrue(names.size > 20); for (b in names) block(b) }

    // --- information added: applied, for every bank

    @Test fun blankCardBecomingACardIsApplied() = forEveryBank { b ->
        val a = assertApplied(decide(row(b, ""), row(b, "$b ·1234")), By.INFO_ADDED, b)
        assertTrue(a.moves.isEmpty(), "nothing to move"); assertTrue(a.keepOldTime)
    }

    @Test fun blankCardBecomingACardTheAppAssumedIsHeld() = forEveryBank { b ->
        assertHeld(decide(row(b, ""), row(b, "$b ·1234", cardType = "ACCOUNT"), ctx("ACCOUNT", assumed = true)), Reason.ASSUMED, b)
    }

    @Test fun blankCardBecomingANotNamedAccountIsHeld() = forEveryBank { b ->
        assertHeld(decide(row(b, ""), row(b, "$b ·????", cardType = "ACCOUNT"), ctx("ACCOUNT")), Reason.NOT_NAMED, b)
    }

    @Test fun notNamedAccountBecomingANamedOneIsApplied() = forEveryBank { b ->
        assertApplied(decide(row(b, "$b ·????", cardType = "ACCOUNT"), row(b, "$b ·1234", cardType = "ACCOUNT"), ctx("ACCOUNT")), By.INFO_ADDED, b)
    }

    @Test fun unknownBankBecomingKnownWithTheSameDigitsIsApplied() = forEveryBank { b ->
        for (old in listOf("Other", "", "My card I named")) {
            val oldKey = if (old.isBlank()) " ·1234" else "$old ·1234"
            val a = assertApplied(decide(row(old, oldKey, "1234"), row(b, "$b ·1234")), By.INFO_ADDED, "$old->$b")
            assertEquals(listOf(Move(oldKey, "$b ·1234", CardOp.RETIRE_IF_EMPTY)), a.moves)
        }
    }

    @Test fun unknownBankBecomingKnownWithOtherDigitsIsHeld() = forEveryBank { b ->
        assertHeld(decide(row("Other", "Other ·1234"), row(b, "$b ·5678")), Reason.KEY_CHANGED, b)
    }

    @Test fun aKnownBankNeverBecomesAnotherKnownBank() = forEveryBank { b ->
        val other = names.first { it != b }
        assertHeld(decide(row(other, "$other ·1234"), row(b, "$b ·1234")), Reason.BANK, b)
    }

    @Test fun genericMerchantBecomingARealOneIsAppliedAndTheDateIsKept() = forEveryBank { b ->
        val a = assertApplied(decide(row(b, "$b ·1234", merchant = "Account debit"), row(b, "$b ·1234", merchant = "THE TAP HOUSE", ts = t0 + 60_000)), By.MERCHANT, b)
        assertTrue(a.keepOldTime)
    }

    // --- known values: held

    @Test fun aKnownCardTurningBlankStaysHeldWhateverTheRulesFileSays() = forEveryBank { b ->
        for (c in listOf(ctx(), ctx(keyChangeBank = true), ctx(policy = "apply"), ctx(verified = true))) {
            assertHeld(decide(row(b, "$b ·1234"), row(b, "")), Reason.KEY_REMOVED, b)
            assertHeld(decide(row(b, "$b ·1234"), row(b, "$b ·????"), c), Reason.KEY_REMOVED, b)
            assertHeld(decide(row(b, "$b ·Tabby Card"), row(b, "")), Reason.KEY_REMOVED, b)
        }
    }

    @Test fun aKnownAccountChangingToADifferentKnownAccountIsHeld() = forEveryBank { b ->
        assertHeld(decide(row(b, "$b ·1234"), row(b, "$b ·5678")), Reason.KEY_CHANGED, b)
        assertHeld(decide(row(b, "$b ·1234"), row(b, "$b ·Tabby Card")), Reason.KEY_CHANGED, b)
    }

    @Test fun theRulesFileLeversStillApplyAKeyChange() = forEveryBank { b ->
        val viaLever = assertApplied(decide(row(b, "$b ·1234"), row(b, "$b ·5678"), ctx(keyChangeBank = true)), By.KEY_CHANGE_LEVER, b)
        assertEquals(listOf(Move("$b ·1234", "$b ·5678", CardOp.MERGE)), viaLever.moves)
        val viaPolicy = assertApplied(decide(row(b, "$b ·1234"), row(b, "$b ·5678"), ctx(policy = "apply")), By.HELD_POLICY, b)
        assertEquals(listOf(Move("$b ·1234", "$b ·5678", CardOp.MERGE)), viaPolicy.moves)
        val kept = decide(row(b, "$b ·1234"), row(b, "$b ·5678"), ctx(policy = "keep"))
        assertIs<Decision.Keep>(kept); assertFalse(kept.review)
    }

    // --- money: held, whatever is set

    @Test fun moneyChangesAreAlwaysHeld() = forEveryBank { b ->
        val all = ctx(verified = true, keyChangeBank = true, policy = "apply", softNew = true)
        assertHeld(decide(row(b, "$b ·1234"), row(b, "$b ·1234", amount = 100), all), Reason.AMOUNT, b)
        assertHeld(decide(row(b, "$b ·1234"), row(b, "$b ·1234", currency = "USD"), all), Reason.CURRENCY, b)
        assertHeld(decide(row(b, ""), row(b, "$b ·1234", amount = 1), all), Reason.AMOUNT, b)
        assertHeld(decide(row(b, "$b ·1234"), row(b, "$b ·1234").copy(kind = "STATEMENT"), all), Reason.KIND, b)
    }

    @Test fun typeOrDirectionChangesNeedAVerifiedRule() = forEveryBank { b ->
        assertHeld(decide(row(b, "$b ·1234"), row(b, "$b ·1234", type = "TRANSFER_OUT")), Reason.TYPE, b)
        assertHeld(decide(row(b, "$b ·1234"), row(b, "$b ·1234", type = "REFUND")), Reason.DIRECTION, b)
        assertHeld(decide(row(b, "$b ·1234"), row(b, "$b ·1234", type = "REFUND"), ctx(keyChangeBank = true, policy = "apply")), Reason.DIRECTION, b)
        val v = assertApplied(decide(row(b, "$b ·1234"), row(b, "$b ·1234", type = "REFUND"), ctx(verified = true)), By.VERIFIED_RULE, b)
        assertTrue(v.allowCountedChange); assertTrue(v.keepOldTime)
        assertApplied(decide(row(b, ""), row(b, "$b ·1234", type = "TRANSFER_OUT", cardType = "ACCOUNT"), ctx("ACCOUNT", verified = true)), By.VERIFIED_RULE, b)
        // A verified rule never moves money to another bank.
        assertHeld(decide(row("Other", "Other ·1234"), row(b, "$b ·1234", type = "REFUND"), ctx(verified = true)), Reason.DIRECTION, b)
    }

    // --- ambiguity: held

    @Test fun moreThanOneReadingOrMessageIsHeld() = forEveryBank { b ->
        val x = row(b, "$b ·1234")
        val d1 = ReReadGuard.decide(listOf(x), listOf(x.copy(cardKey = "$b ·5678", last4 = "5678"), x.copy(amountMinor = 5)), ctx(keyChangeBank = true, policy = "apply"))
        assertHeld(d1, Reason.SEVERAL, b)
        assertHeld(decide(row(b, ""), row(b, "$b ·1234"), ctx(messages = 2, keyChangeBank = true, policy = "apply")), Reason.PAIRED, b)
    }

    @Test fun aRemovedReadingKeepsYoursSilently() = forEveryBank { b ->
        val d = ReReadGuard.decide(listOf(row(b, "$b ·1234")), emptyList(), ctx(policy = "apply"))
        assertIs<Decision.Keep>(d); assertEquals(Reason.READING_REMOVED, d.reason); assertFalse(d.review)
    }

    // --- soft changes as before 2.9.1

    @Test fun dateOrRealMerchantOnlyKeepsYoursSilently() = forEveryBank { b ->
        val d = decide(row(b, "$b ·1234"), row(b, "$b ·1234", ts = t0 + 3_600_000, merchant = "Lulu"))
        assertIs<Decision.Keep>(d); assertEquals(Reason.SOFT, d.reason); assertFalse(d.review)
        assertApplied(decide(row(b, "$b ·1234"), row(b, "$b ·1234", merchant = "Lulu"), ctx(softNew = true)), By.SOFT_NEW, b)
        val p = decide(row(b, "$b ·1234"), row(b, "$b ·1234", merchant = "Lulu"), ctx(policy = "keep"))
        assertIs<Decision.Keep>(p); assertEquals(Reason.POLICY_KEEP, p.reason)
    }

    @Test fun anUnchangedReadingIsUnchanged() = forEveryBank { b ->
        assertEquals(Decision.Unchanged, decide(row(b, "$b ·1234"), row(b, "$b ·1234")))
    }

    // --- item 6: masked account forms and card types

    @Test fun twoFormsOfOneAccountAreAliased() = forEveryBank { b ->
        val keys = arrayOf("$b ·789", "$b ·6XXX789")
        val a = assertApplied(decide(row(b, "$b ·789", cardType = "ACCOUNT"), row(b, "$b ·6XXX789", cardType = "ACCOUNT"), ctx("ACCOUNT", *keys)), By.INFO_ADDED, b)
        assertEquals(listOf(Move("$b ·789", "$b ·6XXX789", CardOp.ALIAS)), a.moves)
    }

    @Test fun anAliasWithMoreThanOneCandidateIsHeld() = forEveryBank { b ->
        val keys = arrayOf("$b ·789", "$b ·6XXX789", "$b ·1XXX789")
        assertHeld(decide(row(b, "$b ·789", cardType = "ACCOUNT"), row(b, "$b ·6XXX789", cardType = "ACCOUNT"), ctx("ACCOUNT", *keys)), Reason.ALIAS_AMBIGUOUS, b)
        // The new key itself must be known to the check (an empty list proves nothing).
        assertHeld(decide(row(b, "$b ·789", cardType = "ACCOUNT"), row(b, "$b ·6XXX789", cardType = "ACCOUNT"), ctx("ACCOUNT")), Reason.ALIAS_AMBIGUOUS, b)
    }

    @Test fun anAliasThatAlsoChangesTheCardTypeNeedsAVerifiedRule() = forEveryBank { b ->
        val keys = arrayOf("$b ·789", "$b ·6XXX789")
        assertHeld(decide(row(b, "$b ·789", cardType = "CREDIT"), row(b, "$b ·6XXX789", cardType = "ACCOUNT"), ctx("ACCOUNT", *keys)), Reason.CARD_TYPE, b)
        assertApplied(decide(row(b, "$b ·789", cardType = "CREDIT"), row(b, "$b ·6XXX789", cardType = "ACCOUNT"), ctx("ACCOUNT", *keys, verified = true)), By.INFO_ADDED, b)
    }

    @Test fun aVerifiedRuleCorrectsTheCardTypeOfTheSameCard() = forEveryBank { b ->
        // CBD debit card purchase saved under the same digits as ACCOUNT, merchant "Account debit".
        val old = row(b, "$b ·4567", cardType = "ACCOUNT", merchant = "Account debit", counted = false)
        val new = row(b, "$b ·4567", cardType = "ACCOUNT", merchant = "THE TAP HOUSE", counted = false)
        val vc = ctx("DEBIT", verified = true)
        val v = assertApplied(decide(old, new, vc), By.MERCHANT, b)
        val tm = ReReadGuard.TypeMove("$b ·4567", "ACCOUNT", "DEBIT")
        assertEquals(tm, ReReadGuard.typeMoveOf(listOf(old), listOf(new), vc, v))
        assertEquals(Decision.Unchanged, decide(old, old.copy(), vc))
        assertEquals(tm, ReReadGuard.typeMoveOf(listOf(old), listOf(old), vc, Decision.Unchanged))
        assertNull(ReReadGuard.typeMoveOf(listOf(old), listOf(old), ctx("DEBIT"), Decision.Unchanged), "without a verified rule nothing moves")
        assertNull(ReReadGuard.typeMoveOf(listOf(old), listOf(old.copy(amountMinor = 1)), vc, Decision.Keep(Reason.AMOUNT, true)), "never with a held change")
        assertNull(ReReadGuard.typeMoveOf(listOf(old), listOf(new.copy(cardKey = "$b ·9999")), vc, v), "never across keys")
    }

    // --- item 12: product keys

    @Test fun aNotNamedKeySplitsIntoAProductOfTheSameBank() = forEveryBank { b ->
        val a = assertApplied(decide(row(b, "$b ·????", cardType = "ACCOUNT"), row(b, CardKeys.ofProduct(b, "Tabby Card"))), By.INFO_ADDED, b)
        assertTrue(a.moves.isEmpty(), "split: the old card keeps its other rows")
        assertApplied(decide(row(b, ""), row(b, CardKeys.ofProduct(b, "Tabby Card"))), By.INFO_ADDED, b)
        val other = names.first { it != b }
        assertHeld(decide(row(other, "$other ·????", cardType = "ACCOUNT"), row(b, CardKeys.ofProduct(b, "Tabby Card"))), Reason.BANK, b)
        assertHeld(decide(row(b, CardKeys.ofProduct(b, "Tabby Cash")), row(b, CardKeys.ofProduct(b, "Tabby Card"))), Reason.KEY_CHANGED, b)
    }

    // --- named cases from the reports (invented values)

    @Test fun reportedCases() {
        // Emirates NBD Arabic purchase: no card before the 30 Nov rule, card now.
        assertApplied(decide(row("Emirates NBD", "", merchant = "Card purchase"), row("Emirates NBD", "Emirates NBD ·1234", merchant = "SHOP")), By.INFO_ADDED, "ENBD")
        // Emirates Islamic: bank Other and generic merchant before, bank and merchant now, same card digits.
        assertApplied(decide(row("Other", "Other ·1234", merchant = "Card purchase"), row("Emirates Islamic", "Emirates Islamic ·1234", merchant = "E AND MONEY")), By.INFO_ADDED, "EI")
        // HSBC UK: generic key 789, rule key 6XXX789.
        val h = decide(row("HSBC UK", "HSBC UK ·789", cardType = "ACCOUNT"), row("HSBC UK", "HSBC UK ·6XXX789", type = "TRANSFER_OUT", cardType = "ACCOUNT"),
            ctx("ACCOUNT", "HSBC UK ·789", "HSBC UK ·6XXX789", verified = true))
        assertEquals(listOf(Move("HSBC UK ·789", "HSBC UK ·6XXX789", CardOp.ALIAS)), assertApplied(h, By.VERIFIED_RULE, "HSBC").moves)
        // ENBD Arabic card dues: credit card purchase with no card before, account transfer out now (verified rule).
        assertApplied(decide(row("Emirates NBD", ""), row("Emirates NBD", "Emirates NBD ·4501", type = "TRANSFER_OUT", cardType = "ACCOUNT"), ctx("ACCOUNT", verified = true)), By.VERIFIED_RULE, "ENBD dues")
        assertHeld(decide(row("Emirates NBD", ""), row("Emirates NBD", "Emirates NBD ·4501", type = "TRANSFER_OUT", cardType = "ACCOUNT"), ctx("ACCOUNT")), Reason.TYPE, "ENBD dues")
        // ADCB direct debit: no account in the message; never filed under an unnamed or assumed account.
        assertHeld(decide(row("ADCB", ""), row("ADCB", "ADCB ·????", cardType = "ACCOUNT"), ctx("ACCOUNT", verified = true)), Reason.NOT_NAMED, "ADCB")
        assertHeld(decide(row("ADCB", ""), row("ADCB", "ADCB ·1234", cardType = "ACCOUNT"), ctx("ACCOUNT", verified = true, assumed = true)), Reason.ASSUMED, "ADCB")
        // PNB: a known account changing to a different known account stays with the owner.
        assertHeld(decide(row("Punjab National Bank", "Punjab National Bank ·2345"), row("Punjab National Bank", "Punjab National Bank ·5678")), Reason.KEY_CHANGED, "PNB")
    }

    // --- item 3: the self-check

    private fun applyOf(d: Decision) = d as Decision.Apply

    @Test fun verifyPassesACorrectApply() {
        val b = listOf(row("CBD", "", merchant = "Card purchase"))
        val e = listOf(row("CBD", "CBD ·1234"))
        val d = applyOf(ReReadGuard.decide(b, e, ctx()))
        assertNull(ReReadGuard.verify(b, e, d, e) { true })
    }

    @Test fun verifyCatchesEveryKindOfFailure() {
        val b = listOf(row("CBD", ""))
        val e = listOf(row("CBD", "CBD ·1234"))
        val d = applyOf(ReReadGuard.decide(b, e, ctx()))
        val s = e.single()
        assertEquals("duplicate", ReReadGuard.verify(b, e + e, d, e) { true })
        assertEquals("missing", ReReadGuard.verify(b, emptyList(), d, e) { true })
        assertEquals("amount", ReReadGuard.verify(b, listOf(s.copy(amountMinor = 1)), d, e) { true })
        assertEquals("currency", ReReadGuard.verify(b, listOf(s.copy(currency = "USD")), d, e) { true })
        assertEquals("type", ReReadGuard.verify(b, listOf(s.copy(type = "REFUND")), d, e) { true })
        assertEquals("date", ReReadGuard.verify(b, listOf(s.copy(timestamp = t0 + 1)), d, e) { true })
        assertEquals("key", ReReadGuard.verify(b, listOf(s.copy(cardKey = "CBD ·9999")), d, e) { true })
        assertEquals("bank", ReReadGuard.verify(b, listOf(s.copy(bank = "ADCB")), d, e) { true })
        assertEquals("orphan", ReReadGuard.verify(b, e, d, e) { false })
        assertEquals("totals", ReReadGuard.verify(b, listOf(s.copy(counted = false)), d, listOf(s.copy(counted = false))) { true })
    }

    @Test fun aVerifiedRuleMayChangeTypeAndTotalsButNothingElse() {
        val b = listOf(row("Tabby", "Tabby ·????", cardType = "ACCOUNT", counted = false))
        val e = listOf(row("Tabby", "Tabby ·Tabby Card", cardType = "CREDIT", counted = true))
        assertEquals("totals", ReReadGuard.verify(b, e, applyOf(ReReadGuard.decide(b, e, ctx())), e) { true }, "a split that changes totals needs the verified flag")
        val v = applyOf(ReReadGuard.decide(b, e, ctx(verified = true)))
        assertNull(ReReadGuard.verify(b, e, v, e) { true })
        assertEquals("amount", ReReadGuard.verify(b, listOf(e.single().copy(amountMinor = 7)), v, e) { true })
    }

    @Test fun cardStepsRetireOnlyAnEmptyOldCard() {
        val m = Move("Other ·1234", "CBD ·1234", CardOp.RETIRE_IF_EMPTY)
        val empty = ReReadGuard.planCardSteps(listOf(m), mapOf("Other ·1234" to CardInfo(true, false, 0, "CREDIT"), "CBD ·1234" to CardInfo(false, true, 1, "CREDIT")))
        assertEquals(listOf(m), empty.steps); assertEquals(false, empty.counted["CBD ·1234"], "your setting moves to the card this re-read created")
        val busy = ReReadGuard.planCardSteps(listOf(m), mapOf("Other ·1234" to CardInfo(true, false, 2, "CREDIT"), "CBD ·1234" to CardInfo(false, true, 1, "CREDIT")))
        assertTrue(busy.steps.isEmpty()); assertTrue(busy.refused.isEmpty()); assertEquals(true, busy.counted["CBD ·1234"])
    }

    @Test fun cardStepsNeverMergeCardsCountedDifferently() {
        val m = Move("HSBC UK ·789", "HSBC UK ·6XXX789", CardOp.ALIAS)
        val diff = ReReadGuard.planCardSteps(listOf(m), mapOf("HSBC UK ·789" to CardInfo(true, false, 3, "ACCOUNT"), "HSBC UK ·6XXX789" to CardInfo(true, true, 1, "ACCOUNT")))
        assertEquals(setOf(m), diff.refused)
        val same = ReReadGuard.planCardSteps(listOf(m), mapOf("HSBC UK ·789" to CardInfo(true, false, 3, "ACCOUNT"), "HSBC UK ·6XXX789" to CardInfo(false, false, 1, "ACCOUNT")))
        assertEquals(listOf(m), same.steps)
        val two = ReReadGuard.planCardSteps(listOf(m, m.copy(to = "HSBC UK ·1XXX789")), mapOf("HSBC UK ·789" to CardInfo(true, false, 3, "ACCOUNT"),
            "HSBC UK ·6XXX789" to CardInfo(false, false, 1, "ACCOUNT"), "HSBC UK ·1XXX789" to CardInfo(false, false, 1, "ACCOUNT")))
        assertTrue(two.steps.isEmpty(), "one old key, two targets: never merged"); assertEquals(2, two.refused.size)
        val missing = ReReadGuard.planCardSteps(listOf(m), mapOf("HSBC UK ·789" to CardInfo(true, false, 3, "ACCOUNT")))
        assertEquals(setOf(m), missing.refused)
    }

    // --- item 4: reports carry the masked old and new state, never digits or amounts

    @Test fun reportsCarryOldAndNewStateWithoutDigitsOrAmounts() = forEveryBank { b ->
        val keys = arrayOf("$b ·789", "$b ·6XXX789")
        val before = listOf(row(b, "$b ·789", cardType = "ACCOUNT", amount = 98_765, merchant = "Card purchase"))
        val after = listOf(row(b, "$b ·6XXX789", cardType = "ACCOUNT", amount = 98_765, merchant = "SHOP 42"))
        val c = ctx("ACCOUNT", *keys)
        val d = ReReadGuard.decide(before, after, c)
        val f = ReReadGuard.reportFields(before, after, d, c, aliasTarget = true, source = "SMS", rule = "pack:x-20261206").toMap()
        for ((k, v) in f) if (k != "nr") assertFalse(v.orEmpty().any { it.isDigit() }, "$b: $k=$v carries a digit")
        assertEquals("ddd", f["ok"]); assertEquals("dXXXddd", f["nk"]); assertEquals("same", f["bk"]); assertEquals("same-end", f["l4"])
        assertEquals("alias,alias-target", f["mg"]); assertEquals(By.INFO_ADDED, f["by"]); assertEquals("eq", f["am"]); assertEquals("generic-named", f["mc"])
        assertEquals("cleared:verified", ReReadGuard.outcomeKind(d))
        assertEquals("held:verify-totals", ReReadGuard.outcomeKind(d, "totals"))
    }

    @Test fun heldReportsNameTheReason() {
        val d = decide(row("FAB", "FAB ·1234"), row("FAB", "FAB ·5678"))
        assertEquals("held:key-changed", ReReadGuard.outcomeKind(d))
        val f = ReReadGuard.reportFields(listOf(row("FAB", "FAB ·1234")), listOf(row("FAB", "FAB ·5678")), d, ctx()).toMap()
        assertEquals("held", f["by"]); assertEquals("different", f["l4"]); assertEquals("card-or-account,card-digits", f["ch"])
    }
}
