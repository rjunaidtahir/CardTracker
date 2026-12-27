package com.uaefinancial.tracker.parser

import kotlin.test.Test
import kotlin.test.assertEquals

/** 3.0 task 5: the ways banks and wallets print a card number. All messages are invented. */
class CardFormTest {
    private val forms = listOf("1234", "XX1234", "*1234", "**** 1234", "•• 1234", "••1234", "··1234", "..1234", "-1234", "(1234)")

    @Test fun rules_file_card_token_reads_every_form() {
        val re = SmsParser.compile("card {CARD} was used")
        assertEquals(forms.associateWith { "1234" }, forms.associateWith { re.find("Your card $it was used")?.groups?.get("card")?.value })
    }

    @Test fun generic_reader_reads_every_form() {
        assertEquals(
            forms.associateWith { listOf("1234") },
            forms.associateWith { SmartParser.cardLast4s("Your card $it was used for AED 10.00 at CORNER SHOP") },
        )
    }

    @Test fun long_number_after_ending_with_gives_the_last_four() {
        assertEquals(listOf("1234"), SmartParser.cardLast4s("Your card ending with 45871234 was used for AED 10.00"))
    }

    @Test fun amounts_dates_and_codes_are_never_a_card() {
        for (text in listOf("AED 12.50 paid", "paid on 01..2026", "OTP-1234", "Dial *1234# for help", "card used 12.50")) {
            assertEquals(emptyList(), SmartParser.cardLast4s(text), text)
        }
        val re = SmsParser.compile("card {CARD}")
        for (text in listOf("card 12.50", "card 01..2026")) assertEquals(null, re.find(text)?.value, text)
    }
}
