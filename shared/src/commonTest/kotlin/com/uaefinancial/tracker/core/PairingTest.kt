package com.uaefinancial.tracker.core

import com.uaefinancial.tracker.core.Pairing.Ask
import com.uaefinancial.tracker.core.Pairing.WalletStep
import com.uaefinancial.tracker.parser.CardType
import com.uaefinancial.tracker.parser.TxnType
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** 2.9.1 items 5 and 9: when money asks "Which account?" and what a wallet text does. Invented values only. */
class PairingTest {
    private fun ask(
        named: Boolean = false, card: CardType = CardType.ACCOUNT, notNamed: Boolean = true, type: TxnType = TxnType.TRANSFER_OUT,
        product: Boolean = false, wallet: Boolean = false, filed: Boolean = false, enabled: Boolean = true,
    ) = Pairing.ask(named, card, notNamed, type, product, wallet, filed, enabled)

    @Test fun anAccountMoneyMessageWithNoAccountAsksWhichAccount() {
        assertEquals(Ask.ACCOUNT, ask())
        assertEquals("Which account?", Pairing.note(Ask.ACCOUNT))
        // Money in or out, the bank-account type with no digits asks even when the rule did not set the flag.
        assertEquals(Ask.ACCOUNT, ask(notNamed = false, type = TxnType.TRANSFER_IN))
    }

    @Test fun aNamedAccountNeverAsks() {
        assertEquals(Ask.NONE, ask(named = true))
    }

    @Test fun aNotNamedCardOrAReceiptWithNoCardAsksWhichCard() {
        assertEquals(Ask.CARD, ask(card = CardType.CREDIT, notNamed = true, type = TxnType.PURCHASE))
        assertEquals(Ask.CARD, ask(card = CardType.CREDIT, notNamed = false, type = TxnType.PAYMENT))
        assertEquals("Which card?", Pairing.note(Ask.CARD))
    }

    @Test fun aPurchaseOnACardThatNeverNamesOneIsNotAsked() {
        // Not a bank-account money message and not flagged: filed with no card, as before.
        assertEquals(Ask.NONE, ask(card = CardType.CREDIT, notNamed = false, type = TxnType.PURCHASE))
        assertEquals(Ask.NONE, ask(card = CardType.DEBIT, notNamed = false, type = TxnType.PURCHASE))
    }

    @Test fun aProductTheMessageNamesCountsAsNamed() {
        assertEquals(Ask.NONE, ask(card = CardType.CREDIT, type = TxnType.PURCHASE, product = true))
    }

    @Test fun aWalletTextNeverAsks() {
        assertEquals(Ask.NONE, ask(wallet = true))
    }

    @Test fun aRowAReReadAlreadyHasIsLeftAlone() {
        assertEquals(Ask.NONE, ask(filed = true))
    }

    @Test fun theSwitchTurnsItOff() {
        assertEquals(Ask.NONE, ask(enabled = false))
    }

    @Test fun onlyAQuestionNoteIsAQuestion() {
        assertTrue(Pairing.isQuestion("Which account?")); assertTrue(Pairing.isQuestion("Which card?"))
        assertFalse(Pairing.isQuestion(null)); assertFalse(Pairing.isQuestion("Which bank?"))
        assertNull(Pairing.note(Ask.NONE))
    }

    @Test fun walletTextsAreMoneyOutOnly() {
        assertTrue(Pairing.walletMoneyOut(TxnType.PURCHASE)); assertTrue(Pairing.walletMoneyOut(TxnType.TRANSFER_OUT))
        assertFalse(Pairing.walletMoneyOut(TxnType.REFUND)); assertFalse(Pairing.walletMoneyOut(TxnType.TRANSFER_IN))
        assertFalse(Pairing.walletMoneyOut(TxnType.PAYMENT))
    }

    @Test fun oneCandidateMergesNeverMoreAndNeverGuesses() {
        assertEquals(WalletStep.MERGE, Pairing.walletStep(1, certainCard = false))
        assertEquals(WalletStep.MERGE, Pairing.walletStep(1, certainCard = true))
        assertEquals(WalletStep.AMBIGUOUS, Pairing.walletStep(2, certainCard = false))
        assertEquals(WalletStep.AMBIGUOUS, Pairing.walletStep(3, certainCard = true), "several candidates: even a certain card does not file it")
    }

    @Test fun noCandidateFilesOnlyOnACertainCardElseWaits() {
        assertEquals(WalletStep.FILE_ON_CARD, Pairing.walletStep(0, certainCard = true))
        assertEquals(WalletStep.WAIT, Pairing.walletStep(0, certainCard = false))
    }
}
