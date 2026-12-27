package com.uaefinancial.tracker.parser

import com.uaefinancial.tracker.core.CardKeys
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** 3.0 task 6: the end of an account number is never the amount, and one account has one key. Invented messages. */
class AmountNotAccountTest {
    private fun amounts(text: String) = SmartParser.amountMentions(text).map { it.amount.toString() }

    @Test fun masked_account_suffix_before_a_currency_is_not_an_amount() {
        assertEquals(listOf("250.00"), amounts("ATM Withdrawal from 123456***-789 AED 250.00-"))
        assertEquals(listOf("250.00"), amounts("ATM Withdrawal from 123 456***-789 AED 250.00-"))
        assertEquals(listOf("250.00"), amounts("Paid from XXXX-789 AED 250.00"))
    }

    @Test fun amount_before_its_currency_still_reads() {
        assertEquals(listOf("789"), amounts("Paid 789 AED at SHOP"))
        assertEquals(listOf("-789"), amounts("Paid -789 AED at SHOP"))
    }

    @Test fun short_and_long_forms_of_one_account_match() {
        assertEquals("6XXX789", CardKeys.sameAccount("789", listOf("6XXX789", "1234")))
        assertEquals("789", CardKeys.sameAccount("6XXX789", listOf("789", "1234")))
    }

    @Test fun two_possible_accounts_never_match() {
        assertNull(CardKeys.sameAccount("789", listOf("6XXX789", "5XXX789")))
        assertNull(CardKeys.sameAccount("6XXX789", listOf("5XXX789")))
        assertNull(CardKeys.sameAccount("1789", listOf("6XXX789")))
        assertNull(CardKeys.sameAccount("6789", listOf("789")))
    }
}
