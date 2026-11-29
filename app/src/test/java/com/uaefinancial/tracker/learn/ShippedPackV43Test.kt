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
import kotlin.test.assertIs
import kotlin.test.assertTrue

/**
 * 30 Nov 2026 (03:23 run). Pack v43: one reading rule and two narrow ignores. Wordings invented from loose-masked (2.8/e8) shapes.
 * - NBF "Aani Transfer Credit to <account> AED x. Your current balance is y." (TRANSFER_IN; ONE report, single-report rule).
 * - Ignore: Tabby "Your <biller> bill for AED x is now available to pay. You can pay this in full or split it ..." (2 reports).
 * - Ignore: Emirates Islamic "Refund Initiated Amount: AED x At: <merchant> ... Will be processed once validation has been completed" (5 reports since 25 Nov).
 */
class ShippedPackV43Test {
    private val file = listOf(File("../rules/pack.json"), File("rules/pack.json")).first { it.exists() }
    private val zone = SmsParser.UAE_ZONE
    private val received = 1_795_000_000_000L
    private val tabbyLabel = "Notice: Tabby bill available to pay"
    private val eiLabel = "Notice: EI refund initiated, pending"

    @BeforeTest fun load() {
        val out = RulesPack.parse(file.readText(), currentVersion = 4)
        assertIs<RulesPack.Outcome.Ok>(out, (out as? RulesPack.Outcome.Rejected)?.reason)
        assertTrue(out.pack.extRejected == null, "ext rejected: ${out.pack.extRejected}")
        assertTrue(out.pack.version >= 43)
        RulesPack.apply(out.pack)
    }
    @AfterTest fun reset() { RulesPack.apply(null) }

    private fun read(bank: String, body: String) = SmsParser.parseAsBank(bank, body, received, zone)

    private fun entry(label: String): Regex {
        val out = RulesPack.parse(file.readText(), currentVersion = 4)
        assertIs<RulesPack.Outcome.Ok>(out)
        val e = out.pack.ignore.first { it.label == label }
        assertTrue(e.label.length <= 40)
        return Regex(e.pattern, RegexOption.IGNORE_CASE)
    }

    private fun txn(bank: String, body: String, id: String): com.uaefinancial.tracker.parser.ParsedTransaction {
        val r = read(bank, body)
        assertIs<ParseResult.Transaction>(r, "got $r for $body")
        assertEquals("pack:$id", r.ruleId, "got $r")
        return r.txn
    }

    @Test fun nbfAaniCreditIsReadAsTransferIn() {
        for ((body, amount, last4) in listOf(
            Triple("Aani Transfer Credit to 123XXXXX4567 AED 250.00. Your current balance is 1,234.56.", "250.00", "4567"),
            Triple("Aani Transfer Credit to 987XXXXX0021 AED 1,250.50. Your current balance is 12,034.56", "1250.50", "0021"),
        )) {
            val t = txn("NBF", body, "nbf-aani-credit-20261130")
            assertEquals(TxnType.TRANSFER_IN, t.type); assertEquals(amount, t.amount.toPlainString()); assertEquals("AED", t.currency)
            assertEquals(last4, t.cardLast4); assertEquals("Aani transfer received", t.merchant)
        }
    }

    @Test fun nbfLookAlikesAreNotReadByTheNewRule() {
        // a debit wording, extra words after the balance, and another bank: not read by the new rule
        for ((bank, body) in listOf(
            "NBF" to "Aani Transfer Debit from 123XXXXX4567 AED 250.00. Your current balance is 1,234.56.",
            "NBF" to "Aani Transfer Credit to 123XXXXX4567 AED 250.00. Your current balance is 1,234.56. Win a prize today",
            "Mashreq" to "Aani Transfer Credit to 123XXXXX4567 AED 250.00. Your current balance is 1,234.56.",
        )) {
            val r = read(bank, body)
            assertTrue(!(r is ParseResult.Transaction && r.ruleId.endsWith("nbf-aani-credit-20261130")), "got $r for $body")
        }
        // an NBF online-banking debit keeps its reading
        val debit = read("NBF", "AED 85.00 has been deducted from your account 123456789012 for ETISALAT through Online Banking. Your current balance is 1,234.56.")
        assertTrue(debit is ParseResult.Transaction && debit.txn.type == TxnType.PURCHASE && debit.ruleId == "auto-purchase", "got $debit")
    }

    @Test fun newNoticesAreIgnored() {
        val cases = listOf(
            Triple("Tabby", "Your Etisalat bill for AED 150.00 is now available to pay. You can pay this in full or split it into smaller payments.", tabbyLabel),
            Triple("Tabby", "Your du bill for AED 99.50 is now available to pay. You can pay this in full or split it into smaller payments.", tabbyLabel),
            Triple("Emirates Islamic", "Refund Initiated Amount: AED 35.00 At: TALABAT PRO, dubai Date: 29/11/2026, 14:03Will be processed once validation has been completed.", eiLabel),
            Triple("Emirates Islamic", "Refund Initiated Amount: AED 19.99 At: Amazon Prime Subscript, Dubai Date: 29/11/2026, 14:03Will be processed once validation has been completed.", eiLabel),
        )
        for ((bank, body, label) in cases) {
            assertTrue(entry(label).containsMatchIn(body), body)
            val r = read(bank, body)
            assertIs<ParseResult.Ignored>(r, "got $r for $body")
            assertEquals(label, r.reason)
        }
    }

    @Test fun lookAlikesAreNotIgnored() {
        val bodies = listOf(
            "Tabby" to "Your Etisalat bill for AED 150.00 is due. You can pay this in full or split it into smaller payments.",
            "Tabby" to "You spent AED 150.00 at ETISALAT. Your available Tabby Card limit is now AED 1,000.00.",
            "Tabby" to "Your Etisalat bill for AED 150.00 has been paid. Thank you.",
            "Emirates Islamic" to "Refund Processed Amount: AED 35.00 At: TALABAT PRO, dubai Date: 29/11/2026, 14:03",
            "Emirates Islamic" to "Purchase Reversed Amount: AED 35.00 Credit Card Ending: 1234 At: Careem, Dubai Date: 29/11/2026, 14:03Available Limit: AED 5,000.00",
            "Emirates Islamic" to "Credit Card Purchase Card Ending: 1234 At: Amazon Now, Dubai Amount: AED 35.00 Date: 29/11/2026, 14:03Available Limit: AED 5,000.00",
        )
        for ((bank, body) in bodies) {
            for (l in listOf(tabbyLabel, eiLabel)) assertTrue(!entry(l).containsMatchIn(body), "$l matched $body")
            val r = read(bank, body)
            if (r is ParseResult.Ignored) assertTrue(r.reason != tabbyLabel && r.reason != eiLabel, body)
        }
        val card = read("Emirates Islamic", "Credit Card Purchase Card Ending: 1234 At: Amazon Now, Dubai Amount: AED 35.00 Date: 29/11/2026, 14:03Available Limit: AED 5,000.00")
        assertTrue(card is ParseResult.Transaction && card.txn.type == TxnType.PURCHASE && card.txn.cardLast4 == "1234", "got $card")
        val rev = read("Emirates Islamic", "Purchase Reversed Amount: AED 35.00 Credit Card Ending: 1234 At: Careem, Dubai Date: 29/11/2026, 14:03Available Limit: AED 5,000.00")
        assertTrue(rev is ParseResult.Transaction && rev.txn.type == TxnType.REFUND, "got $rev")
    }

    @Test fun packCountsAfterV43() {
        val out = RulesPack.parse(file.readText(), currentVersion = 4)
        assertIs<RulesPack.Outcome.Ok>(out, (out as? RulesPack.Outcome.Rejected)?.reason)
        assertTrue(out.pack.version >= 43)
        assertTrue(out.pack.ignore.size >= 66)
        assertTrue(out.pack.rules.any { it.rule.id.endsWith("nbf-aani-credit-20261130") })
    }
}
