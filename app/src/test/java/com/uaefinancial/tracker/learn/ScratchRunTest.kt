package com.uaefinancial.tracker.learn

import com.uaefinancial.tracker.parser.ParseResult
import com.uaefinancial.tracker.parser.RulesPack
import com.uaefinancial.tracker.parser.SmsParser
import java.io.File
import kotlin.test.Test

class ScratchRunTest {
    @Test fun run() {
        val file = listOf(File("../rules/pack.json"), File("rules/pack.json")).first { it.exists() }
        val out = RulesPack.parse(file.readText(), currentVersion = 4) as RulesPack.Outcome.Ok
        RulesPack.apply(out.pack)
        val z = SmsParser.UAE_ZONE
        val t = listOf(
          "Dubai Islamic Bank" to "AED 3.15 has been drawn from A/C No. 123-123456XXXX-01 as OUTWARD UAE FUNDS TRANS IPI. Available balance is 1,234.56",
          "Dubai Islamic Bank" to "AED 3.15 has been drawn from A/C No. 123-123456XXXX-01 as OUTWARD UAE FUNDS TRF CHGS IPI. Available balance is 1,234.56",
          "Dubai Islamic Bank" to "AED 3.15 has been drawn from A/C No. 123-123456XXXX-01 as OWN ACCOUNT TRNSFER. Available balance is 1,234.56",
          "Dubai Islamic Bank" to "AED 3.15 has been drawn from A/C No. 123-123456XXXX-01 as OWN ACCOUNT TRNSFER. Available balance is 234.56",
          "Dubai Islamic Bank" to "AED 3.15 has been drawn from A/C No. 123-123456XXXX-01 as PROCESSING FEES. Available balance is 12,345.56",
          "Dubai Islamic Bank" to "AED 3.15 has been drawn from A/C No. 123-123456XXXX-01 as PYMT OF CUST LIAB UNDER LS. Available balance is 1.56",
          "RAKBANK" to "Hello. AED 120.00 to DEWA for consumer number 123456789012 from 123456 has been processed. Your available balance is AED .",
          "RAKBANK" to "Hello. AED 120.00 to ETISALAT /DU for consumer number 123456789 from 123456 has been processed. Your available balance is AED .",
          "Punjab National Bank" to "Thanks for depositing an amount of Rs 1,000.00 against your Loan Ac 1234. Register for e-statement,if not done.-PNB",
        )
        val sb = StringBuilder()
        for ((b, s) in t) { val r = SmsParser.parseAsBank(b, s, 1_795_000_000_000L, z)
          sb.append(" ;; RES|$b|${s.take(60)}|" + (if (r is ParseResult.Transaction) "TXN ${r.ruleId} ${r.txn.type} ${r.txn.amount} ${r.txn.merchant} card=${r.txn.cardLast4 ?: ""}" else r.toString().take(80))) }
            kotlin.test.assertTrue(false, sb.toString())
    }
}
