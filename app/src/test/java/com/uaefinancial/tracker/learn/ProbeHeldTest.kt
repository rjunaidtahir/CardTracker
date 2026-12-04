package com.uaefinancial.tracker.learn

import com.uaefinancial.tracker.parser.ParseResult
import com.uaefinancial.tracker.parser.RulesPack
import com.uaefinancial.tracker.parser.SmsParser
import java.io.File
import kotlin.test.Test

/** Throwaway probe, never merged: prints how made-up samples of held wordings read, with and without the pack. */
class ProbeHeldTest {
    @Test fun p0() = run(0)
    @Test fun p1() = run(1)
    @Test fun p2() = run(2)
    @Test fun p3() = run(3)
    @Test fun p4() = run(4)
    @Test fun p5() = run(5)
    @Test fun p6() = run(6)

    private fun run(i: Int) {
        val file = listOf(File("../rules/pack.json"), File("rules/pack.json")).first { it.exists() }
        val pack = (RulesPack.parse(file.readText(), currentVersion = 4) as RulesPack.Outcome.Ok).pack
        val samples = listOf(
            "CBD" to "A transaction of AED 25.00 debited from your CC 4321 at Amazon Prime. Your balance is AED 1,000.00. Please refer to monthly statement for exact amount.",
            "CBD" to "A transaction of AED 25.00 has been debited from your CC 4321 at BUVETTE. Your balance is AED 1,000.00. Please refer to monthly statement for exact amount.",
            "ADIB" to "Dear Customer, AED 100.00 was debited from your account XX4321. Your available account balance is AED 5,000.00",
            "ADIB" to "Transaction of AED 50.00 debited from your a/c XX4321 at noon Food(Noon ECommerc12345678 AE. Avl Bal is AED 900.00",
            "Emirates NBD" to "تمت عملية شراء في AED 25.00 ARABIA TAXI,DUBAI على البطاقة 4321 الائتمان المتوفر AED 1,000.00",
            "Other" to "Credit Card Purchase Card Ending: 4321 At: Deliveroo, Dubai Amount: AED 25.00 Date: 01/12/2026, 10:00Available Limit: AED 1,000.00",
            "Emirates Islamic" to "Credit Card Purchase Card Ending: 4321 At: Deliveroo, Dubai Amount: AED 25.00 Date: 01/12/2026, 10:00Available Limit: AED 1,000.00",
        )
        val (bank, body) = samples[i]
        val out = StringBuilder("PROBE$i")
        for ((label, p) in listOf("N" to null, "P" to pack)) {
            RulesPack.apply(p)
            for ((how, r) in listOf("as" to SmsParser.parseAsBank(bank, body, 1796300000000L), "snd" to SmsParser.parse(bank, body, 1796300000000L))) {
                val s = if (r is ParseResult.Transaction) r.txn.let { "${it.bank},${it.type},${it.cardType},${it.cardLast4},nn=${it.accountNotNamed},${r.ruleId}" } else r.toString().take(40)
                out.append(" ;; $label $how $s")
            }
        }
        RulesPack.apply(null)
        kotlin.test.fail(out.toString())
    }
}
