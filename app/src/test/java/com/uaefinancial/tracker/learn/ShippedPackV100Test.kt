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

/** 30 Dec 2026 (accuracy loop 11-23, v100). Five notices and adverts that stayed in Needs review. All values are invented. */
class ShippedPackV100Test {
    private val file = listOf(File("../rules/pack.json"), File("rules/pack.json")).first { it.exists() }

    @BeforeTest fun load() {
        val out = RulesPack.parse(file.readText(), currentVersion = 4)
        assertIs<RulesPack.Outcome.Ok>(out, (out as? RulesPack.Outcome.Rejected)?.reason)
        assertNull(out.pack.extRejected)
        RulesPack.apply(out.pack)
    }
    @AfterTest fun reset() { RulesPack.apply(null) }

    private fun read(bank: String, body: String) = SmsParser.parseAsBank(bank, body, 1_797_240_600_000L, SmsParser.UAE_ZONE)
    private fun label(bank: String, body: String) = (read(bank, body) as? ParseResult.Ignored)?.reason
    private fun hidden(bank: String, body: String, want: String) = assertEquals(want, label(bank, body), body)
    private fun notHiddenByUs(bank: String, body: String) {
        val l = label(bank, body)
        assert(l == null || !(l.startsWith("Advert: iMobile") || l.startsWith("Advert: ADCB Shukran") || l.startsWith("Notice: HSBC card spend") || l.startsWith("Notice: FAB card limit"))) { "$bank: $body -> $l" }
    }

    private val curs = listOf("AED", "SAR", "USD", "EUR", "GBP", "INR", "PKR", "KWD")

    @Test fun iMobilePinLessAdvertsAreHidden() {
        for (b in listOf("IMOBILE", "Other")) for (c in curs + listOf("Rs.", "\u20B9")) {
            hidden(b, "PIN-less payments are here. Pay up to ${c}5,000 with biometric authentication on iMobile", "Advert: iMobile PIN-less UPI")
            hidden(b, "PIN-less payments are here. Pay up to $c 25,000.00 with biometric authentication on iMobile app", "Advert: iMobile PIN-less UPI")
            hidden(b, "Grocery runs, now made quicker. PIN-less UPI payments up to ${c}2,000 on iMobile", "Advert: iMobile PIN-less UPI")
            hidden(b, "Bill on the table? Pay in seconds.. PIN-less UPI payments up to ${c}2,000 on iMobile", "Advert: iMobile PIN-less UPI")
            hidden(b, "Buying gifts made faster & merrier. Use fingerprint / Face ID for UPI payments up to ${c}5,000", "Advert: iMobile fingerprint UPI")
        }
    }

    @Test fun iMobileLookAlikesAreNotHidden() {
        notHiddenByUs("IMOBILE", "PIN-less payments are here. Pay up to Rs 5,000 with biometric authentication on iMobile. Rs 500.00 debited from your A/c XX1234 on 21-09-26 Avl bal Rs 2,000.00")
        notHiddenByUs("IMOBILE", "Your payment of Rs 500.00 to SHOP via UPI is successful. PIN-less UPI payments up to Rs 5000 on iMobile")
        notHiddenByUs("ICICI Bank", "ICICI Bank Acct XX1234 debited for Rs 1,500.00 on 21-Sep-26; PIN-less UPI payments up to Rs 5000 on iMobile")
        assertIs<ParseResult.Transaction>(read("ICICI Bank", "Rs 500.00 debited from A/c XX1234 on 21-09-26 and credited to VPA shop@okicici UPI Ref 123456789012. Call 18002662 for dispute."))
    }

    @Test fun adcbShukranAdvert() {
        for (c in curs) hidden("ADCB", "Time for an upgrade? Get up to $c 500 bonus & 10% back as Shukrans on latest gadgets at Emax with Shukran ADCB Islamic Card. Apply- https://adcb.ae/x", "Advert: ADCB Shukran Emax offer")
        notHiddenByUs("Mashreq", "Time for an upgrade? Get up to AED 500 bonus & 10% back as Shukrans on latest gadgets at Emax with Shukran ADCB Islamic Card. Apply- https://adcb.ae/x")
        val t = "Time for an upgrade? Get up to AED 500 bonus & 10% back as Shukrans on latest gadgets at Emax with Shukran ADCB Islamic Card. Apply- https://adcb.ae/x Credit Card 1234 was used for AED 55.00 on 21/09/2026 12:30 at NOON, Dubai-AE. Available limit AED 1,000.00"
        notHiddenByUs("ADCB", t)
        assertIs<ParseResult.Transaction>(read("ADCB", "Credit Card 1234 was used for AED 55.00 on 21/09/2026 12:30 at EMAX, Dubai-AE. Available limit AED 1,000.00"))
    }

    @Test fun hsbcLimitReducedNotice() {
        for (c in curs) hidden("HSBC", "As requested, we've reduced the spend limit on your HSBC credit card ending 1234 from $c 20,000.00 to $c 15,000.00. If you need anything else, call the number on the back of your card.", "Notice: HSBC card spend limit reduced")
        notHiddenByUs("HSBC UK", "As requested, we've reduced the spend limit on your HSBC credit card ending 1234 from AED 20,000.00 to AED 15,000.00. If you need anything else, call the number on the back of your card.")
        notHiddenByUs("HSBC", "As requested, we've reduced the spend limit on your HSBC credit card ending 1234 from AED 20,000.00 to AED 15,000.00. If you need anything else, call the number on the back of your card. Purchase of AED 55.00 at NOON on card ending 1234.")
        assertIs<ParseResult.Transaction>(read("HSBC", "Your HSBC credit card ending 1234 was used for AED 55.00 at NOON on 21/09/2026. Available limit AED 1,000.00"))
    }

    @Test fun fabLimitDecreaseNotice() {
        for (ref in listOf("12345678", "SR 1234567", "AED 123")) for (d in listOf("21/09/2026", "21-Sep-2026"))
            hidden("FAB", "Dear Customer, Your request for a credit card limit decrease with the reference number $ref dated $d has been processed.", "Notice: FAB card limit decrease done")
        notHiddenByUs("FAB", "Dear Customer, Your request for a credit card limit decrease with the reference number 12345678 dated 21/09/2026 has been processed. Credit Card Purchase Card No XXXX1234 AED 55.00 NOON Dubai ARE 21/09/2026 12:30 Avl Bal AED 1,000.00")
        notHiddenByUs("FAB", "Dear Customer, Your payment instructions of AED 100.00 to home internet for consumer number 123456789 has been processed on 21/09/2026 12:30")
        assertIs<ParseResult.Transaction>(read("FAB", "Credit Card Purchase Card No XXXX1234 AED 55.00 NOON Dubai ARE 21/09/2026 12:30 Avl Bal AED 1,000.00"))
    }
}
