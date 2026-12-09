package com.uaefinancial.tracker.learn

import com.uaefinancial.tracker.parser.ParseResult
import com.uaefinancial.tracker.parser.RulesPack
import com.uaefinancial.tracker.parser.SmsParser
import java.io.File
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** 9 Dec 2026 (late loop). Pack v74: four notice ignores (three ADCB, one Emirates NBD). Values are invented. */
class ShippedPackV74Test {
    private val file = listOf(File("../rules/pack.json"), File("rules/pack.json")).first { it.exists() }

    @BeforeTest fun load() {
        val out = RulesPack.parse(file.readText(), currentVersion = 4)
        assertIs<RulesPack.Outcome.Ok>(out, (out as? RulesPack.Outcome.Rejected)?.reason)
        assertNull(out.pack.extRejected)
        RulesPack.apply(out.pack)
    }
    @AfterTest fun reset() { RulesPack.apply(null) }

    private fun read(bank: String, body: String) = SmsParser.parseAsBank(bank, body, 1_796_000_000_000L, SmsParser.UAE_ZONE)
    /** Another bank's label may still be hidden by a built-in "no amount" ignore; what matters is that THIS pack entry (fromPack) does not apply. */
    private fun notIgnoredByPack(r: ParseResult, why: String = "") =
        assertTrue(!(r is ParseResult.Ignored && r.fromPack), "pack ignore applied: $why $r")
    private fun notIgnored(r: ParseResult, why: String = "") = assertTrue(r !is ParseResult.Ignored, "was ignored: $why $r")

    @Test fun adcbPayeeNoticeIsIgnored() {
        assertIs<ParseResult.Ignored>(read("ADCB", "Addition/change of Money Transfer payee - JOHN SMITH 1234 on ADCB Personal Internet Banking / Mobile App confirmed on 09/12/2026 18:25:07.You may now transfer funds to the payee."))
        assertIs<ParseResult.Ignored>(read("ADCB", "Addition/change of Money Transfer payee - ACME TRADING ADCB BIL 5678 on ADCB Personal Internet Banking / Mobile App confirmed on 9/12/2026 08:25.You may now transfer funds to the payee."))
    }
    @Test fun adcbPayeeNoticeLookAlikes() {
        val txt = "Addition/change of Money Transfer payee - JOHN SMITH 1234 on ADCB Personal Internet Banking / Mobile App confirmed on 09/12/2026 18:25:07.You may now transfer funds to the payee."
        notIgnoredByPack(read("Emirates NBD", txt), "other bank")
        notIgnored(read("ADCB", "$txt AED 500.00 transferred via ADCB Personal Internet Banking / Mobile App from acc. no. 123456789 on 09/12/2026 18:30. Avl. bal. AED 900.00."), "appended")
        notIgnored(read("ADCB", "AED 500.00 transferred via ADCB Personal Internet Banking / Mobile App from acc. no. 123456789 on 09/12/2026 18:30. Avl. bal. AED 900.00."), "real transfer")
    }

    @Test fun adcbWpsAndPaymentFileNoticesAreIgnored() {
        assertIs<ParseResult.Ignored>(read("ADCB", "Dear Customer, WPS file has been successfully uploaded: Batch No: 1234567890123 Initiation date: 09-DEC-2026 WPS File name: 12345678901234567890123.SIF.txt Total Records: 3 Total Amount: 12500.00. Regards, ADCB Cash Management"))
        assertIs<ParseResult.Ignored>(read("ADCB", "Dear ACME LLC, WPS file has been successfully uploaded: Batch No: 1234567890123 Initiation date: 09-DEC-2026 WPS File name: 12345678901234567890123.SIF.txt Total Records: 1 Total Amount: 100.50. Regards, ADCB Cash Management"))
        assertIs<ParseResult.Ignored>(read("ADCB", "Dear Customer, A payment file / transaction has been uploaded / initiated by USER1234SOW having batch no. 1234567890123 with total amount of 1.20 and total records of 1. Please proceed by login to ADCB Cash Management portal. Regards ADCB Cash Management"))
    }
    @Test fun adcbWpsLookAlikes() {
        val wps = "Dear Customer, WPS file has been successfully uploaded: Batch No: 1234567890123 Initiation date: 09-DEC-2026 WPS File name: 12345678901234567890123.SIF.txt Total Records: 3 Total Amount: 12500.00. Regards, ADCB Cash Management"
        notIgnoredByPack(read("Emirates NBD", wps), "other bank")
        notIgnored(read("ADCB", "$wps AED 12,500.00 has been debited from your account no. 123456789 on 09/12/2026."), "appended debit")
        notIgnored(read("ADCB", "A Dr. transaction of AED 12,500.00 on your account no. 123456789 was successful.Available balance is AED 900.00."), "real debit")
    }

    @Test fun enbdOverdueReminderIsIgnored() {
        for (cur in listOf("AED", "SAR", "USD", "EUR", "GBP", "INR", "PKR", "QAR")) {
            assertIs<ParseResult.Ignored>(read("Emirates NBD", "Payment on Emirates NBD card ending 1234 is overdue with a balance of $cur 12345.67. Please pay $cur 123.45 immediately and confirm on 600540000."), cur)
        }
    }
    @Test fun enbdOverdueLookAlikes() {
        val txt = "Payment on Emirates NBD card ending 1234 is overdue with a balance of AED 12345.67. Please pay AED 123.45 immediately and confirm on 600540000."
        notIgnoredByPack(read("ADCB", txt), "other bank")
        notIgnored(read("Emirates NBD", "$txt Purchase of AED 75.00 at DIGITAL RUPEE STORE, DUBAI with card ending 1234. Avl Cr. Limit AED 5,000.00"), "appended purchase")
        notIgnored(read("Emirates NBD", "Purchase of AED 75.00 at DIGITAL RUPEE STORE, DUBAI with card ending 1234. Avl Cr. Limit AED 5,000.00"), "real purchase")
        notIgnored(read("Emirates NBD", "AED 1,500.00 has been credited to your account no. 101-12345-01 INTERNATIONAL TRANSFER. The available balance is AED 5,000.00"), "credit")
    }
}
