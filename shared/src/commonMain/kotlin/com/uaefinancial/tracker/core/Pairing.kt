package com.uaefinancial.tracker.core

import com.uaefinancial.tracker.parser.CardType
import com.uaefinancial.tracker.parser.TxnType

/**
 * 2.9.1 pairing decisions, pure logic (the app only stores and moves rows).
 *
 *  - "Which account?" / "Which card?": a bank reading whose message names no account or card is never filed under an unnamed or a
 *    guessed account. After pairing was tried it asks. A product the message names ("Tabby Card") counts as named.
 *  - Wallet texts are secondary: they never count on their own and never open an account. They join the bank's row when exactly one
 *    row fits; with no row they wait (unless the card digits name one certain card of yours); with several they wait and are never merged.
 */
object Pairing {
    /** Same money from another source must arrive within this time of the other message. */
    const val WINDOW_MS = 10 * 60 * 1000L

    enum class Ask { NONE, ACCOUNT, CARD }

    /**
     * Whether a reading must ask which account or card. [namedByMessage] is what the message itself names (digits); [hasProduct]
     * when the rule names a product; [isWallet] for a wallet or aggregator text (never asks); [alreadyFiled] when the message already
     * has a row from an earlier re-read (that row is left as it is).
     */
    fun ask(
        namedByMessage: Boolean, cardType: CardType, accountNotNamed: Boolean, type: TxnType,
        hasProduct: Boolean, isWallet: Boolean, alreadyFiled: Boolean, enabled: Boolean = true,
    ): Ask = when {
        !enabled || hasProduct || isWallet || alreadyFiled || namedByMessage -> Ask.NONE
        cardType == CardType.ACCOUNT -> Ask.ACCOUNT
        accountNotNamed -> Ask.CARD
        type == TxnType.PAYMENT && cardType == CardType.CREDIT -> Ask.CARD
        else -> Ask.NONE
    }

    /** Wallet texts are money out only (a purchase or a transfer out). */
    fun walletMoneyOut(type: TxnType): Boolean = type == TxnType.PURCHASE || type == TxnType.TRANSFER_OUT

    enum class WalletStep {
        /** Exactly one bank row fits: join it. */
        MERGE,
        /** More than one fits: nothing is merged and nothing is filed. */
        AMBIGUOUS,
        /** No bank row, and the card digits name one certain card of yours: file under that card. */
        FILE_ON_CARD,
        /** No bank row and no certain card: wait quietly, not counted. */
        WAIT,
    }

    fun walletStep(candidates: Int, certainCard: Boolean): WalletStep = when {
        candidates == 1 -> WalletStep.MERGE
        candidates > 1 -> WalletStep.AMBIGUOUS
        certainCard -> WalletStep.FILE_ON_CARD
        else -> WalletStep.WAIT
    }

    /** The note shown with a question: "Which account?" or "Which card?" (null when nothing is asked). */
    fun note(a: Ask): String? = when (a) { Ask.ACCOUNT -> "Which account?"; Ask.CARD -> "Which card?"; Ask.NONE -> null }

    /** Whether an old stored note is a question. */
    fun isQuestion(note: String?): Boolean = note == "Which account?" || note == "Which card?"
}
