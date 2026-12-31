package com.uaefinancial.tracker.core

import com.uaefinancial.tracker.core.AccountTwins.Msg
import com.uaefinancial.tracker.core.AccountTwins.Twin
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull

/** Which two FAB messages are certainly one payment, and what the re-read guard does with them. Invented values. */
class AccountTwinsTest {
    private fun m(id: Long, minute: Int, last4: String?, amount: Long = 25_000, source: String = "SMS", currency: String = "AED") =
        Msg(id, minute * 60_000L, source, "FAB", amount, currency, last4)

    @Test fun oneOfEachIsAPairInEitherOrder() {
        assertEquals(listOf(Twin(1, 2, "4455")), AccountTwins.match(listOf(m(1, 0, null), m(2, 1, "4455"))))
        assertEquals(listOf(Twin(2, 1, "4455")), AccountTwins.match(listOf(m(1, 0, "4455"), m(2, 1, null))))
    }

    @Test fun anythingUnclearIsNotPaired() {
        assertEquals(emptyList(), AccountTwins.match(listOf(m(1, 0, null), m(2, 6, "4455"))), "too far apart")
        assertEquals(emptyList(), AccountTwins.match(listOf(m(1, 0, null), m(2, 1, "4455", amount = 25_001))), "another amount")
        assertEquals(emptyList(), AccountTwins.match(listOf(m(1, 0, null), m(2, 1, "4455", currency = "USD"))), "another currency")
        assertEquals(emptyList(), AccountTwins.match(listOf(m(1, 0, null), m(2, 1, "4455"), m(3, 2, "6677"))), "two accounts")
        assertEquals(emptyList(), AccountTwins.match(listOf(m(1, 0, null), m(2, 1, null), m(3, 2, "4455"))), "two bills, one debit")
        assertEquals(emptyList(), AccountTwins.match(listOf(m(1, 0, null), m(2, 1, "4455", source = "NOTIF"))), "an app notification")
    }

    @Test fun twoEqualBillsPaidFromOneAccountPairInOrder() {
        assertEquals(listOf(Twin(1, 2, "4455"), Twin(3, 4, "4455")), AccountTwins.match(listOf(m(1, 0, null), m(2, 1, "4455"), m(3, 2, null), m(4, 3, "4455"))))
    }

    @Test fun onlyBillsAndCardPaymentsAndTheirDebits() {
        assertEquals(true, AccountTwins.lacksAccount("fab-bill-payment"))
        assertEquals(true, AccountTwins.lacksAccount("fab-card-payment"))
        assertEquals(false, AccountTwins.lacksAccount("fab-outward-remittance"))
        assertEquals(false, AccountTwins.lacksAccount("fab-account-debit"))
        for (id in listOf("fab-standing-instruction", "fab-funds-transfer", "fab-purchase", null)) assertNull(AccountTwins.lacksAccount(id), "$id")
    }

    private fun row(type: String, key: String, amount: Long = 25_000) = ReReadGuard.Row("TXN", type, amount, "AED", bank = "FAB", cardKey = key, last4 = key.takeLast(4))
    private val bill = row("PURCHASE", "FAB ·6677"); private val debit = row("TRANSFER_OUT", "FAB ·4455"); private val joined = row("PURCHASE", "FAB ·4455")
    private val ctx = ReReadGuard.Context(messages = 2, accountTwins = true)

    @Test fun twoEntriesBecomeOneOnlyForACertainPairOfTheSameMoney() {
        val d = assertIs<ReReadGuard.Decision.Apply>(ReReadGuard.decide(listOf(bill, debit), listOf(joined), ctx))
        assertNull(ReReadGuard.verify(listOf(bill, debit), listOf(joined), d, listOf(joined)) { true })
        assertEquals("duplicate", ReReadGuard.verify(listOf(bill, debit), listOf(joined, debit), d, listOf(joined)) { true })
        assertEquals("amount", ReReadGuard.verify(listOf(bill, debit), listOf(joined.copy(amountMinor = 1)), d, listOf(joined)) { true })
        assertIs<ReReadGuard.Decision.Keep>(ReReadGuard.decide(listOf(bill, debit), listOf(joined), ctx.copy(accountTwins = false)))
        assertIs<ReReadGuard.Decision.Keep>(ReReadGuard.decide(listOf(bill, debit), listOf(joined.copy(amountMinor = 26_000)), ctx))
        assertIs<ReReadGuard.Decision.Keep>(ReReadGuard.decide(listOf(bill, debit), listOf(row("PURCHASE", "FAB ·????")), ctx))
    }
}
