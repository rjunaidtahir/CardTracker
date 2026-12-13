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
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** 13 Dec 2026 (accuracy loop, v79). SIB year-less card due statement and four notices. Values are invented. */
class ShippedPackV79Test {
    private val file = listOf(File("../rules/pack.json"), File("rules/pack.json")).first { it.exists() }

    @BeforeTest fun load() {
        val out = RulesPack.parse(file.readText(), currentVersion = 4)
        assertIs<RulesPack.Outcome.Ok>(out, (out as? RulesPack.Outcome.Rejected)?.reason)
        assertNull(out.pack.extRejected)
        RulesPack.apply(out.pack)
    }
    @AfterTest fun reset() { RulesPack.apply(null) }

    private fun read(bank: String, body: String) = SmsParser.parseAsBank(bank, body, 1_796_000_000_000L, SmsParser.UAE_ZONE)

    private fun due(card: String, total: String, min: String, day: String) =
        "Covered Card ending with $card payment is due on $day,outstanding amount is AED $total, minimum payment due is AED $min. " +
            "Ensure paying before ${day}to avoid deducting any amount under commitment to donate clause. Total Cashback points is 12"

    @Test fun sibYearlessCardDueIsAStatement() {
        val r = read("Sharjah Islamic Bank", due("XXXX1234", "2,150.75", "1100.00", "20-DEC"))
        assertIs<ParseResult.Statement>(r)
        val s = r.statement
        assertEquals("1234", s.cardLast4)
        assertEquals("AED", s.currency)
        assertEquals("2150.75", s.statementBalance.toPlainString())
        assertEquals("1100.00", s.minimumDue?.toPlainString())
        assertEquals("2026-12-20", s.dueDate.toString())
    }

    @Test fun sibOtherWordingsAreNotStatements() {
        assertTrue(read("Sharjah Islamic Bank", "A txn on your Card 1234 at ANSAR MALL for AED 50.00 on 24/11/2026 at 14:30 is approved. Your available balance is 900.00") is ParseResult.Transaction)
        assertTrue(read("Sharjah Islamic Bank", "Your EASY CASH request of AED 500.00 on Card ending with 1234 has been completed successfully for (12) months.") is ParseResult.Transaction)
    }

    @Test fun noticesAreIgnored() {
        val cases = listOf(
            "Tabby" to "Open Tabby to confirm. Approve your Tabby Card payment at Oracle Ireland for EUR 21.00 within 5 minutes",
            "Tabby" to "Open Tabby to confirm. Approve your Tabby Cash Card payment at Oracle Ireland for EUR 21.00 within 5 minutes",
            "Emirates NBD" to "Dear Customer, your Aani money request to SAMPLE NAME for the amount of AED 75.00 has expired.",
            "Other" to "5GB مجانية فقط من أجلك! قُم بتبعئة رصيدك عبر تطبيق du بقيمة 30 درهم و أكثر وتمتّع بـ 5GB بيانات مجانية صالحة لمدة 7 أيام. ماذا تنتظر؟ قُم بالتبعئة الآن على <www.example.com ولمدة محدودة فقط، احصل على 5GB بيانات مجانية كل 30 يوماً مع أول عملية تعبئة بقيمة 30 درهم و أكثر.",
            "Tabby" to "Send money to India with Tabby and get AED 25.00 cashback. Open free Cash account and make your first AED 500.00+ transfer by 31 Dec to claim: www.example.com",
        )
        for ((bank, body) in cases) assertIs<ParseResult.Ignored>(read(bank, body), body)
    }

    @Test fun realTransactionsAreNotHidden() {
        val cases = listOf(
            "Tabby" to "You spent AED 21.00 at Oracle Ireland. Your Tabby Card limit is now AED 900.00. You can split up to 12 months. For more, go to the Tabby app.",
            "Emirates NBD" to "Purchase of AED 75.00 with Credit Card ending 1234 at SAMPLE SHOP, DUBAI. Avl Cr. Limit is AED 900.00",
        )
        for ((bank, body) in cases) {
            val r = read(bank, body)
            assertTrue(r is ParseResult.Transaction, "$body -> $r")
        }
    }
}
