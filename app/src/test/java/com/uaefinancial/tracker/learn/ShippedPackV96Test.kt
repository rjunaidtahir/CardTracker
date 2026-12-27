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

/**
 * 27 Dec 2026 (v96). HSBC account numbers written with a dash or space inside ("123-456***-789"). The mask writes this and
 * "123456***-789" the same way, so the v76 rules passed their tests and never matched on phones. Values are invented.
 */
class ShippedPackV96Test {
    private val file = listOf(File("../rules/pack.json"), File("rules/pack.json")).first { it.exists() }

    @BeforeTest fun load() {
        val out = RulesPack.parse(file.readText(), currentVersion = 4)
        assertIs<RulesPack.Outcome.Ok>(out, (out as? RulesPack.Outcome.Rejected)?.reason)
        assertNull(out.pack.extRejected)
        RulesPack.apply(out.pack)
    }
    @AfterTest fun reset() { RulesPack.apply(null) }

    private fun read(body: String) = SmsParser.parse("HSBC-UAE", body, 1_796_000_000_000L)

    private val accounts = listOf("123-456***-789", "123 456***-789", "123456***-789")

    @Test fun debitCreditAndCardPaymentReadForEveryAccountForm() {
        for (a in accounts) {
            for ((body, type, merchant) in listOf(
                Triple("From HSBC: 10DEC26 Internet Banking TT Payment from $a AED 250.00- Your available balance is AED 5,000.00", TxnType.TRANSFER_OUT, "Account debit"),
                Triple("From HSBC: 10DEC26 TT Payment to $a AED 250.00+ Your available balance is AED 5,000.00", TxnType.TRANSFER_IN, "Transfer received"),
                Triple("From HSBC: 10DEC26 Transfer from $a AED 250.00- to your Credit Card ending with 1234 as per your instruction. Your available balance is AED 5,000.00", TxnType.TRANSFER_OUT, "Credit card payment"))) {
                val t = (read(body) as? ParseResult.Transaction ?: error("not read: $body -> ${read(body)}")).txn
                assertEquals(type, t.type, body); assertEquals("250.00", t.amount.toString()); assertEquals(merchant, t.merchant); assertEquals("789", t.cardLast4)
            }
        }
    }

    @Test fun signAgainstTheWordingIsStillNotRead() {
        for (a in accounts) for ((dir, sign) in listOf("from" to "+", "to" to "-")) {
            val r = read("From HSBC: 10DEC26 Transfer $dir $a AED 250.00$sign Your available balance is AED 5,000.00")
            assert(!(r is ParseResult.Transaction && r.txn.merchant in setOf("Account debit", "Transfer received"))) { "$r" }
        }
    }
}
