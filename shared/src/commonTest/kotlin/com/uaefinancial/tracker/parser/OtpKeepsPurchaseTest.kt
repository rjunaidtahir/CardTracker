package com.uaefinancial.tracker.parser

import com.uaefinancial.tracker.core.DateTime
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

/** 3.0 task 7: a finished purchase with a "never share your PIN" footer is kept; a real code is still dropped. Invented messages. */
class OtpKeepsPurchaseTest {
    private val at = DateTime.of(2026, 12, 20, 12, 0).toEpochMillis(SmsParser.UAE_ZONE)

    @Test fun purchase_with_a_warning_footer_is_read() {
        for (word in listOf("PIN", "OTP")) {
            val r = SmsParser.parse("DIB", "Purchase of AED 60.00 with card ending 1234 at STORE 123456. Never share your $word", at)
            assertIs<ParseResult.Transaction>(r, "$word: $r")
            assertEquals("60.00", r.txn.amount.toString())
            assertEquals(TxnType.PURCHASE, r.txn.type)
        }
    }

    @Test fun codes_are_still_dropped_and_never_stored() {
        for (text in listOf(
            "123456 is your OTP for a purchase of AED 60.00",
            "123456 is your code for purchase of AED 60.00 with card ending 1234. Never share your PIN",
            "Purchase of AED 60.00 with card ending 1234 at STORE. Code 123456. Never share your OTP",
            "Use 123456 to approve purchase of AED 60.00 with card ending 1234. Never share your OTP",
            "Purchase of AED 60.00 with card ending 1234 at STORE. OTP: 123456. Never share your OTP",
            "Purchase of AED 60.00 with card ending 1234. Never share your OTP 123456",
            "482913 for purchase of AED 60.00 with card ending 1234 at STORE. Do not share your OTP with anyone",
            "482913. Purchase of AED 60.00 with card ending 1234 at STORE. Never share your PIN",
            "Purchase of AED 60.00 with card ending 1234 at STORE: 482913. Never share your OTP",
            "Dear customer, 482913 for purchase of AED 60.00 with card ending 1234. Never share your OTP",
            "Dear customer: 482913. Purchase of AED 60.00 with card ending 1234 at STORE. Never share your PIN",
            "Your card 1234 was used for AED 60.00? Enter 123456 to confirm. Do not share your PIN",
        )) {
            val r = SmsParser.parse("DIB", text, at)
            assertIs<ParseResult.Ignored>(r, "$text -> $r")
            assertFalse(r.store, text)
            assertTrue(SmsParser.isOtp(text), text)
        }
    }
}
