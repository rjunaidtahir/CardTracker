package com.uaefinancial.tracker.learn

import com.uaefinancial.tracker.parser.ParseResult
import com.uaefinancial.tracker.parser.RulesPack
import com.uaefinancial.tracker.parser.SmsParser
import com.uaefinancial.tracker.parser.TxnType
import java.io.File
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

/**
 * 2 Dec 2026 (03:23 slot). Pack v54: 7 reading rules (Mashreq cashback credit that was wrongly hidden as an advert, SIB card payment,
 * Tabby "You sent", four ENBD account credits) and 1 ignore (Mashreq Score a Century advert), each with a look-alike that must stay unchanged.
 * Amounts, names and numbers below are invented.
 */
class ShippedPackV54Test {
    private val file = listOf(File("../rules/pack.json"), File("rules/pack.json")).first { it.exists() }
    private val zone = SmsParser.UAE_ZONE
    private val received = 1_795_000_000_000L

    @BeforeTest fun load() {
        val out = RulesPack.parse(file.readText(), currentVersion = 4)
        assertIs<RulesPack.Outcome.Ok>(out, (out as? RulesPack.Outcome.Rejected)?.reason)
        assertTrue(out.pack.extRejected == null, "ext rejected: ${out.pack.extRejected}")
        assertTrue(out.pack.version >= 54)
        RulesPack.apply(out.pack)
    }
    @AfterTest fun reset() { RulesPack.apply(null) }

    private fun read(bank: String, body: String) = SmsParser.parseAsBank(bank, body, received, zone)
    private fun txn(bank: String, body: String, id: String, type: TxnType, amount: String, cur: String, key: String?, merchant: String? = null): ParseResult.Transaction {
        val r = read(bank, body)
        assertIs<ParseResult.Transaction>(r, "got $r for $body")
        assertEquals("pack:$id", r.ruleId)
        assertEquals(type, r.txn.type); assertEquals(amount, r.txn.amount.toPlainString()); assertEquals(cur, r.txn.currency)
        assertEquals(key, r.txn.cardLast4)
        if (merchant != null) assertEquals(merchant, r.txn.merchant)
        return r
    }
    private fun notRule(r: ParseResult, idPart: String) = assertFalse(r is ParseResult.Transaction && r.ruleId.contains(idPart), "got $r")

    @Test fun mashreqCashbackCreditedAmountFirstIsARefundNotAnAdvert() {
        for (m in listOf("Feb'26", "Sept'26", "July'26")) {
            txn("Mashreq", "AED 12.50 cashback is credited to your credit card ending 1234 for $m e-commerce spends. Login to Mashreq Mobile App for details. T&C: https://x.y/z",
                "mashreq-cashback-credited-amount-first-20261202", TxnType.REFUND, "12.50", "AED", "1234", "Cashback")
        }
        // the older wording keeps its own rule; an offer that has not been credited is not read as money
        txn("Mashreq", "Cashback of AED 5.00 is credited to your Credit Card ending 1234 for Feb'26 e-commerce spends and will reflect in your next statement. T&C: https://x.y/z",
            "mashreq-cashback-credited-spends-20261122", TxnType.REFUND, "5.00", "AED", "1234")
        notRule(read("Mashreq", "AED 50.00 cashback will be credited to your credit card ending 1234 when you spend AED 500.00 on e-commerce. T&C: https://x.y/z"), "amount-first")
        notRule(read("Mashreq", "Get AED 50.00 cashback on your credit card ending 1234 for Feb'26 e-commerce spends. Apply now https://x.y/z"), "amount-first")
    }

    @Test fun sibCardPaymentIsAPaymentOnTheCard() {
        for (bal in listOf("AED +1,234.56.", "AED +85.10.", "AED +123.45")) {
            txn("Sharjah Islamic Bank", "Thank you for paying AED 500.00 against 459876XXXXXX1234. Available Balance is $bal",
                "sib-thank-you-paying-card-20261202", TxnType.PAYMENT, "500.00", "AED", "1234", "Card payment")
        }
        val purchase = read("Sharjah Islamic Bank", "A txn on your Card 1234 at LULU HYPERMARKET for AED 10.00 on 05/11/2026 at 10:15 is approved. Your available balance is 900.00")
        assertIs<ParseResult.Transaction>(purchase, "got $purchase"); assertEquals("pack:sib-card-txn-approved", purchase.ruleId)
        notRule(read("Sharjah Islamic Bank", "Thank you for paying your bill. Available Balance is AED +85.10."), "thank-you-paying")
    }

    @Test fun tabbySentIsATransferOut() {
        for (tail in listOf("For more, go to the Tabby app.", "For more details, go to the Tabby app.")) {
            val r = txn("Tabby", "You sent AED 25.00 to John Smith Your new balance is AED 10.00. $tail",
                "tabby-you-sent-balance-20261202", TxnType.TRANSFER_OUT, "25.00", "AED", null)
            assertTrue(r.txn.accountNotNamed)
        }
        notRule(read("Tabby", "Your transfer of AED 25.00 to John Smith was cancelled. For more, go to the Tabby app."), "you-sent")
        val added = read("Tabby", "You added AED 10.00 to your Tabby Cash account. Your Tabby Cash available balance is now AED 20.00")
        assertIs<ParseResult.Transaction>(added, "got $added"); assertEquals("pack:tabby-cash-added-account-20261130", added.ruleId)
    }

    @Test fun enbdAccountCreditsAreReadAsMoneyIn() {
        txn("Emirates NBD", "AED 1,500.00 has been credited to your account no. 1012345678901 SALARY REF EPHCOG1234B5QL6V 1234567890123456 BY ACME LLC. The available balance is AED 3,000.00.",
            "enbd-credited-to-account-no-20261202", TxnType.TRANSFER_IN, "1500.00", "AED", "8901", "Account credit")
        txn("Emirates NBD", "AED 100.00 has been credited to your account no. 1012345678901234 Initial deposit amount transaction. The available balance is AED 100.00.",
            "enbd-credited-to-account-no-20261202", TxnType.TRANSFER_IN, "100.00", "AED", "1234", "Account credit")
        txn("Emirates NBD", "AED 200.00 has been deposited to your account 1012345678901 through the deposit machine. The available balance of your account is AED 900.00.",
            "enbd-deposit-machine-20261202", TxnType.TRANSFER_IN, "200.00", "AED", "8901", "Cash deposit")
        txn("Emirates NBD", "AED 300.00 has been transferred to your account 1012345678901. The available balance is AED 900.00.",
            "enbd-transferred-to-your-account-20261202", TxnType.TRANSFER_IN, "300.00", "AED", "8901", "Transfer received")
        txn("Emirates NBD", "AED 400.00 has been credited to account 1012345678901. Current balance is AED 900.00. Credits post cut-offs will be available next day.",
            "enbd-credited-to-account-cutoff-20261202", TxnType.TRANSFER_IN, "400.00", "AED", "8901", "Account credit")
    }

    @Test fun enbdDebitsAndPromisesAreNotReadAsCredits() {
        val bodies = listOf(
            "AED 125.50 has been debited from your account no. 1012345678901 Dr. Tran for funding A/c 10123456789-01. The available balance is AED 5.00.",
            "AED 125.50 has been deducted from your account 1012345678901 for issuance of Telegraphic Transfer. The available balance is AED 5.00.",
            "AED 125.50 will be credited to your account no. 1012345678901 on 05/12/2026. The available balance is AED 5.00.",
            "AED 125.50 has been transferred from your account 1012345678901. The available balance is AED 5.00.",
        )
        for (b in bodies) notRule(read("Emirates NBD", b), "20261202")
    }

    @Test fun mashreqScoreACenturyAdvertIsHiddenButSpendOnSimilarNamesIsNot() {
        for (w in listOf("contest", "campaign")) {
            val r = read("Mashreq", "You are AED 50.00 away from winning an additional entry to the Score a Century $w. Use your entries to predict match winners and stand to win big prizes!")
            assertIs<ParseResult.Ignored>(r, "got $r")
        }
        val spend = read("Mashreq", "Thank you for using your Mashreq Debit Card ending 1234 for AED 50.00 at SCORE A CENTURY SPORTS on 05-11-2026. Available Balance: AED 900.00")
        assertFalse(spend is ParseResult.Ignored, "got $spend")
        val debit = read("Mashreq", "AED 50.00 debited from your Mashreq account 1234 on 05-11-2026. You are away from home? Contact us.")
        assertFalse(debit is ParseResult.Ignored && debit.reason.contains("Score a Century"), "got $debit")
    }
}
