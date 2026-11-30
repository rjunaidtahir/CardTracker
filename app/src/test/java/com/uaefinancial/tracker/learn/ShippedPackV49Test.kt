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
import kotlin.test.assertTrue

/** 30 Nov 2026. Pack v49: 5 narrow ignores (notices) and 4 account readings (cheque debits, Kotak and HSBC transfers) for shapes stuck on newer phones. */
class ShippedPackV49Test {
    private val file = listOf(File("../rules/pack.json"), File("rules/pack.json")).first { it.exists() }
    private val zone = SmsParser.UAE_ZONE
    private val received = 1_795_000_000_000L

    @BeforeTest fun load() {
        val out = RulesPack.parse(file.readText(), currentVersion = 4)
        assertIs<RulesPack.Outcome.Ok>(out, (out as? RulesPack.Outcome.Rejected)?.reason)
        assertTrue(out.pack.extRejected == null, "ext rejected: ${out.pack.extRejected}")
        assertTrue(out.pack.version >= 49)
        RulesPack.apply(out.pack)
    }
    @AfterTest fun reset() { RulesPack.apply(null) }

    private fun read(bank: String, body: String) = SmsParser.parseAsBank(bank, body, received, zone)

    @Test fun noticesAreHidden() {
        val notices = listOf(
            "Other" to "Dear Ali, You have recharged your number successfully using Google Pay Mobile number:971501234567 Amount: AED 50.00 Transaction type: Topup Transaction ID: 123456789012 When: 29-Nov-2026 10:15 Enjoy your services!",
            "Other" to "You have successfully set the limit to AED 500.00. You can change the limit time by sending change your-limit to 1234.",
            "Other" to "The transaction you are trying to make is above your spend limit. Your monthly limit is AED 100.00 and you have spent AED 90.00. To change your monthly limit, send LIMIT to 1234.",
            "Other" to "You have successfully activated to Make Your calls on with 123 international minutes to Pakistan , for AED 25.00 (incl 5% VAT) as a one-time pack and valid for 30 days. To check your usage, please dial *123# or visit www.example.com",
            "ADCB" to "Dear Customer, Your request number 12345678901 for 123456 Cash Update Contact details has been completed for you on 29-Nov-2026 10:15. Fee AED 0.00 Regards ADCB Cash Service",
            "ADCB" to "Your cheque number 123456 for AED 500.00 has been returned. For assistance please call ADCB Contact Centre on 600501010.",
        )
        for ((bank, body) in notices) assertIs<ParseResult.Ignored>(read(bank, body), "got ${read(bank, body)} for $body")
    }

    @Test fun accountDebitsAreRead() {
        val cases = listOf(
            Triple("Emirates NBD", "Dear Customer, the cheque number 307418 for AED 125.50 has been cleared from account 123-12345-30 on 29-Nov-2026 10:15.Available Balance AED 1,000.00", "pack:enbd-cheque-cleared-20261130"),
            Triple("ADIB", "Dear Customer, Cheque no. 307418 for AED 125.50 was cleared from your a/c 12345678. An", "pack:adib-cheque-from-account-20261130"),
            Triple("HSBC", "From HSBC: 29-Nov-2026 Online Money Transfer from 307418***-AED 125.50 3,307.30- Your available balance is AED 2,000.00", "pack:hsbc-online-transfer-20261130"),
        )
        for ((bank, body, id) in cases) {
            val r = read(bank, body)
            assertIs<ParseResult.Transaction>(r, "got $r for $body")
            assertEquals(id, r.ruleId); assertEquals("125.50", r.txn.amount.toPlainString()); assertEquals("AED", r.txn.currency)
        }
    }
}
