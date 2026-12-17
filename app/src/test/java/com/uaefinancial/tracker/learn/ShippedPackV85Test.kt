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

/** 17 Dec 2026 (accuracy loop 11-23, v85). Four notices that move no money. All values are invented. */
class ShippedPackV85Test {
    private val file = listOf(File("../rules/pack.json"), File("rules/pack.json")).first { it.exists() }

    @BeforeTest fun load() {
        val out = RulesPack.parse(file.readText(), currentVersion = 4)
        assertIs<RulesPack.Outcome.Ok>(out, (out as? RulesPack.Outcome.Rejected)?.reason)
        assertNull(out.pack.extRejected)
        RulesPack.apply(out.pack)
    }
    @AfterTest fun reset() { RulesPack.apply(null) }

    private fun read(bank: String, body: String) = SmsParser.parseAsBank(bank, body, 1_797_240_600_000L, SmsParser.UAE_ZONE)
    private fun ignored(bank: String, body: String) = read(bank, body) is ParseResult.Ignored

    private val notices = listOf(
        "Other" to "DATA and Outgoing services will be BARRED soon! Your bill dated 01-DEC-26 is overdue since 15-DEC-26. Jio Number : 9000000000 Total amount payable : Rs. 47.20. Please make bill payment immediately to avoid disruption of service, click https://example.com/x Please ignore, if already paid or registered for JioAutoPay.",
        "Other" to "BILL DUE DATE ALERT : Your bill dated 01-DEC-26 is due for payment TODAY. Jio Number : 9000000000 Total amount payable : Rs. 47.20. Please pay immediately to enjoy uninterrupted services. To pay your bill through MyJio app, click https://example.com/x Overdue charges will be applicable, in case of delay in payment. Kindly ignore, if already paid.",
        "Other" to "Your Online Claim Form-19 ( DSNHP123456789012 ) is Settled for Rs. 123456/- Ä after TDS Rs. 12345 Ñ on 16-12-26 and will be credited within 3 working days in bank A/c ending with 1234.",
        "HSBC UK" to "SamplePayeeCorporation has requested money from you on your HSBC Mobile Banking app. On approving the request, INR 12345.67 will be debited from your account.",
    )

    @Test fun noticesAreHidden() {
        for ((bank, body) in notices) assertIs<ParseResult.Ignored>(read(bank, body), body)
    }

    @Test fun noticeWithAPurchaseAppendedIsNotHidden() {
        for ((bank, body) in notices) {
            assertEquals(false, ignored(bank, "$body Your card 1234 was used for AED 55.00 at NOON."), body)
        }
    }

    @Test fun nearestMoneyMessagesAreNotHidden() {
        for ((bank, body) in listOf(
            "Other" to "We have received your payment of Rs. 47.20 for Jio Number : 9000000000. Thank you.",
            "Other" to "Your A/c XX1234 is credited with Rs. 123456 on 16-12-26 by EPFO. Available balance Rs. 200000.00",
            "HSBC UK" to "Your HSBC A/c 123-456***-789 has been debited with INR 12345.67 as per your request.",
            "HSBC UK" to "INR 12345.67 has been debited from your account on approving the request from SamplePayee.",
        )) assertEquals(false, ignored(bank, body), body)
    }
}
