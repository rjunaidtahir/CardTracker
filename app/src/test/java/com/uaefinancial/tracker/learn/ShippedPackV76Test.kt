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
import kotlin.test.assertNull

/** 11 Dec 2026 (owner-directed v76). Account debit with a Ref code (SIB) and HSBC account transfers. Values are invented. */
class ShippedPackV76Test {
    private val file = listOf(File("../rules/pack.json"), File("rules/pack.json")).first { it.exists() }

    @BeforeTest fun load() {
        val out = RulesPack.parse(file.readText(), currentVersion = 4)
        assertIs<RulesPack.Outcome.Ok>(out, (out as? RulesPack.Outcome.Rejected)?.reason)
        assertNull(out.pack.extRejected)
        RulesPack.apply(out.pack)
    }
    @AfterTest fun reset() { RulesPack.apply(null) }

    private fun read(bank: String, body: String) = SmsParser.parseAsBank(bank, body, 1_796_000_000_000L, SmsParser.UAE_ZONE)
    private fun txn(bank: String, body: String) = (read(bank, body) as? ParseResult.Transaction ?: error("not read: $body -> ${read(bank, body)}")).txn

    private fun sib(cur: String, amt: String, bal: String = "1,000.00") =
        "A/C 1234567890123 has been debited $cur -$amt. Available Balance is $cur +$bal Ref. FTAB12CD34"
    private fun hs(kind: String, dir: String, cur: String, amt: String, sign: String, bal: String = "5,000.00") =
        "From HSBC: 10DEC26 $kind $dir 123456***-789 $cur $amt$sign Your available balance is $cur $bal"

    @Test fun sibAccountDebitIsMoneyOutUnderEveryCurrency() {
        for ((cur, amt, want) in listOf(
            Triple("AED", "150.50", "150.50"), Triple("SAR", "150.50", "150.50"), Triple("USD", "1,150.50", "1150.50"),
            Triple("EUR", "150.50", "150.50"), Triple("GBP", "150.50", "150.50"), Triple("PKR", "150.50", "150.50"),
            Triple("QAR", "150.50", "150.50"), Triple("INR", "1,50,000.00", "150000.00"))) {
            val t = txn("Sharjah Islamic Bank", sib(cur, amt))
            assertEquals(TxnType.TRANSFER_OUT, t.type); assertEquals(cur, t.currency); assertEquals(want, t.amount.toString())
            assertEquals("0123", t.cardLast4); assertEquals("Account debit", t.merchant)
        }
    }

    @Test fun hsbcDebitFromAccountIsMoneyOut() {
        for (kind in listOf("Internet Banking TT Payment", "Internet Banking Online Money Transfer", "Internet Banking Transfer", "Online Money Transfer")) for (cur in listOf("AED", "GBP", "USD", "EUR", "SAR", "PKR")) {
            val t = txn("HSBC", hs(kind, "from", cur, "250.00", "-"))
            assertEquals(TxnType.TRANSFER_OUT, t.type, "$kind $cur"); assertEquals(cur, t.currency); assertEquals("250.00", t.amount.toString())
            assertEquals("Account debit", t.merchant)
        }
        assertEquals("250.00", txn("HSBC", "10DEC2026 Transfer from 123456***-789 AED 250.00- Your available balance is AED 5,000.00").amount.toString())
    }

    @Test fun hsbcCreditToAccountIsMoneyIn() {
        for (cur in listOf("AED", "EUR", "GBP", "USD")) {
            val t = txn("HSBC", hs("Internet Banking Online Money Transfer", "to", cur, "1,250.00", "+"))
            assertEquals(TxnType.TRANSFER_IN, t.type); assertEquals(cur, t.currency); assertEquals("1250.00", t.amount.toString())
            assertEquals("Transfer received", t.merchant)
        }
    }

    @Test fun hsbcCardPaymentFromAccount() {
        val t = txn("HSBC", "From HSBC: 10DEC26 Transfer from 123456***-789 AED 2,000.00- to your Credit Card ending with 1234 as per your instruction. Your available balance is AED 5,000.00")
        assertEquals(TxnType.TRANSFER_OUT, t.type); assertEquals("2000.00", t.amount.toString()); assertEquals("Credit card payment", t.merchant)
    }

    @Test fun lookAlikesAreNotRead() {
        // sign contradicts the preposition: no rule applies
        for (b in listOf(hs("Transfer", "from", "AED", "250.00", "+"), hs("Transfer", "to", "AED", "250.00", "-"))) {
            val r = read("HSBC", b)
            assert(!(r is ParseResult.Transaction && r.txn.merchant in setOf("Account debit", "Transfer received"))) { "read $b -> $r" }
        }
        // other labels
        for (bank in listOf("HSBC UK", "Other")) {
            val r = read(bank, hs("Transfer", "from", "AED", "250.00", "-"))
            assert(!(r is ParseResult.Transaction && r.txn.merchant == "Account debit")) { "$bank -> $r" }
        }
        // appended text after the SIB notice and after the HSBC notice: anchored rules do not apply
        assert(read("Sharjah Islamic Bank", sib("AED", "10.00") + " Your card ending 1234 was used at SHOP.").let { it !is ParseResult.Transaction || it.txn.merchant != "Account debit" })
        assert(read("HSBC", hs("Transfer", "from", "AED", "250.00", "-") + " Thanks.").let { it !is ParseResult.Transaction || it.txn.merchant != "Account debit" })
        // credit-looking SIB wording (credited) is not turned into a debit
        val c = read("Sharjah Islamic Bank", "A/C 1234567890123 has been credited AED +150.50. Available Balance is AED +1,000.00 Ref. FTAB12CD34")
        assert(!(c is ParseResult.Transaction && c.txn.type == TxnType.TRANSFER_OUT)) { "$c" }
    }

    private fun gma(kind: String, cur: String, amt: String) =
        "From HSBC: 10DEC2026 $kind HSBC Global Money Account $cur $amt. Your available balance is $cur 1,420.75."

    @Test fun globalMoneyAccountCreditAndDebitAreReadWithNoAccountNamed() {
        for (cur in listOf("AED", "SAR", "USD", "EUR", "GBP", "PKR", "QAR")) {
            val c = txn("HSBC", gma("Add Money Credit to", cur, "1,120.50"))
            assertEquals(TxnType.TRANSFER_IN, c.type); assertEquals(cur, c.currency); assertEquals("1120.50", c.amount.toString())
            assertNull(c.cardLast4); assertEquals("Money added", c.merchant)
            val d = txn("HSBC", gma("online money transfer Debit from", cur, "80.00"))
            assertEquals(TxnType.TRANSFER_OUT, d.type); assertEquals(cur, d.currency); assertEquals("80.00", d.amount.toString())
            assertNull(d.cardLast4); assertEquals("Account debit", d.merchant)
        }
    }

    @Test fun globalMoneyAccountLookAlikesAreNotRead() {
        for ((bank, body) in listOf(
            "HSBC" to gma("Add Money Credit to", "EUR", "5.00") + " Thanks",
            "HSBC" to gma("Add Money Debit to", "EUR", "5.00"),
            "HSBC" to gma("online money transfer Credit from", "EUR", "5.00"),
            "HSBC UK" to gma("Add Money Credit to", "EUR", "5.00"),
            "HSBC" to "From HSBC: 10DEC2026 Add Money Credit to HSBC Savings Account EUR 5.00. Your available balance is EUR 9.00.")) {
            val r = read(bank, body)
            assert(!(r is ParseResult.Transaction && r.txn.merchant in setOf("Money added", "Account debit"))) { "$bank $body -> $r" }
        }
    }

    private val day = 86_400_000L
    private val at = 1_796_000_000_000L
    private fun cheque(a: String, b: String, cur: String = "AED") =
        "Cheque number 123456 of amount $cur $a has been cleared. The available balance on your account 1234567890123 is $cur $b."
    private fun chequeWith(known: Pair<Long, Long>?, body: String, bank: String = "Liv"): ParseResult {
        SmsParser.lastBalance = { _, l, c, before -> if (l == "0123" && c == "AED") known?.takeIf { it.second <= before } else null }
        return read(bank, body)
    }

    @Test fun chequeClearedDirectionIsProvenFromTheBalanceOnly() {
        try {
            val out = chequeWith(100_000L to at - day, cheque("250.00", "750.00"))
            assertIs<ParseResult.Transaction>(out)
            assertEquals(TxnType.TRANSFER_OUT, out.txn.type); assertEquals("250.00", out.txn.amount.toString()); assertEquals("0123", out.txn.cardLast4)
            val inn = chequeWith(100_000L to at - day, cheque("250.00", "1,250.00"))
            assertIs<ParseResult.Transaction>(inn)
            assertEquals(TxnType.TRANSFER_IN, inn.txn.type)
            // cannot be proven: stays unread
            for (r in listOf(
                chequeWith(100_000L to at - day, cheque("250.00", "800.00")),
                chequeWith(100_000L to at - day, cheque("0.00", "1,000.00")),
                chequeWith(null, cheque("250.00", "750.00")),
                chequeWith(100_000L to at - 31 * day, cheque("250.00", "750.00")),
                chequeWith(100_000L to at - day, cheque("250.00", "750.00", "SAR")),
                chequeWith(100_000L to at - day, cheque("250.00", "750.00") + " Thanks"),
                chequeWith(100_000L to at - day, cheque("250.00", "750.00"), "HSBC"))) {
                assert(r !is ParseResult.Transaction) { "read without proof: $r" }
            }
            SmsParser.lastBalance = null
            assert(read("Liv", cheque("250.00", "750.00")) !is ParseResult.Transaction)
        } finally { SmsParser.lastBalance = null }
    }
}
