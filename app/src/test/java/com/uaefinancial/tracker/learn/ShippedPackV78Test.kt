package com.uaefinancial.tracker.learn

import com.uaefinancial.tracker.parser.ParseResult
import com.uaefinancial.tracker.parser.RulesPack
import com.uaefinancial.tracker.parser.SmsParser
import com.uaefinancial.tracker.parser.TxnType
import java.io.File
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull

/** 13 Dec 2026 (owner-directed v78, drafted 11 Dec). Account debit with a Ref code (SIB) and HSBC account transfers. Values are invented. */
class ShippedPackV78Test {
    private val file = listOf(File("../rules/pack.json"), File("rules/pack.json")).first { it.exists() }

    @BeforeTest fun load() {
        val out = RulesPack.parse(file.readText(), currentVersion = 4)
        assertIs<RulesPack.Outcome.Ok>(out, (out as? RulesPack.Outcome.Rejected)?.reason)
        assertNull(out.pack.extRejected)
        RulesPack.apply(out.pack)
    }
    @AfterTest fun reset() { RulesPack.apply(null) }

    private fun read(bank: String, body: String) = SmsParser.parseAsBank(bank, body, 1_796_000_000_000L, SmsParser.UAE_ZONE)
    private fun txn(bank: String, body: String) = (read(bank, body) as? ParseResult.Transaction ?: error("not read: $body -> ${read(bank, body)}")).txn

    private fun sib(cur: String, amt: String, bal: String = "1,000.00") =
        "A/C 1234567890123 has been debited $cur -$amt. Available Balance is $cur +$bal Ref. FTAB12CD34"
    private fun hs(kind: String, dir: String, cur: String, amt: String, sign: String, bal: String = "5,000.00") =
        "From HSBC: 10DEC26 $kind $dir 123456***-789 $cur $amt$sign Your available balance is $cur $bal"

    @Test fun sibAccountDebitIsMoneyOutUnderEveryCurrency() {
        for ((cur, amt, want) in listOf(
            Triple("AED", "150.50", "150.50"), Triple("SAR", "150.50", "150.50"), Triple("USD", "1,150.50", "1150.50"),
            Triple("EUR", "150.50", "150.50"), Triple("GBP", "150.50", "150.50"), Triple("PKR", "150.50", "150.50"),
            Triple("QAR", "150.50", "150.50"), Triple("INR", "1,50,000.00", "150000.00"))) {
            val t = txn("Sharjah Islamic Bank", sib(cur, amt))
            assertEquals(TxnType.TRANSFER_OUT, t.type); assertEquals(cur, t.currency); assertEquals(want, t.amount.toString())
            assertEquals("0123", t.cardLast4); assertEquals("Account debit", t.merchant)
        }
    }

    @Test fun hsbcDebitFromAccountIsMoneyOut() {
        for (kind in listOf("Internet Banking TT Payment", "Internet Banking Online Money Transfer", "Internet Banking Transfer", "Online Money Transfer")) for (cur in listOf("AED", "GBP", "USD", "EUR", "SAR", "PKR")) {
            val t = txn("HSBC", hs(kind, "from", cur, "250.00", "-"))
            assertEquals(TxnType.TRANSFER_OUT, t.type, "$kind $cur"); assertEquals(cur, t.currency); assertEquals("250.00", t.amount.toString())
            assertEquals("Account debit", t.merchant)
        }
        assertEquals("250.00", txn("HSBC", "10DEC2026 Transfer from 123456***-789 AED 250.00- Your available balance is AED 5,000.00").amount.toString())
    }

    @Test fun hsbcCreditToAccountIsMoneyIn() {
        for (cur in listOf("AED", "EUR", "GBP", "USD")) {
            val t = txn("HSBC", hs("Internet Banking Online Money Transfer", "to", cur, "1,250.00", "+"))
            assertEquals(TxnType.TRANSFER_IN, t.type); assertEquals(cur, t.currency); assertEquals("1250.00", t.amount.toString())
            assertEquals("Transfer received", t.merchant)
        }
    }

    /** Keyed by the last 3 digits, like the app's own reading of the same account, so one account is never shown as two. */
    @Test fun hsbcAccountKeyMatchesTheBuiltInReader() {
        for (body in listOf(hs("Transfer", "from", "AED", "250.00", "-"), hs("Transfer", "to", "AED", "250.00", "+"),
            "From HSBC: 10DEC26 Transfer from 123456***-789 AED 2,000.00- to your Credit Card ending with 1234 as per your instruction. Your available balance is AED 5,000.00"))
            assertEquals("789", txn("HSBC", body).cardLast4)
        assertEquals("789", txn("HSBC", hs("Salary credit", "to", "AED", "250.00", "+")).cardLast4)
    }

    @Test fun hsbcCardPaymentFromAccount() {
        val t = txn("HSBC", "From HSBC: 10DEC26 Transfer from 123456***-789 AED 2,000.00- to your Credit Card ending with 1234 as per your instruction. Your available balance is AED 5,000.00")
        assertEquals(TxnType.TRANSFER_OUT, t.type); assertEquals("2000.00", t.amount.toString()); assertEquals("Credit card payment", t.merchant)
    }

    @Test fun lookAlikesAreNotRead() {
        // sign contradicts the preposition: no rule applies
        for (b in listOf(hs("Transfer", "from", "AED", "250.00", "+"), hs("Transfer", "to", "AED", "250.00", "-"))) {
            val r = read("HSBC", b)
            assert(!(r is ParseResult.Transaction && r.txn.merchant in setOf("Account debit", "Transfer received"))) { "read $b -> $r" }
        }
        // other labels
        for (bank in listOf("HSBC UK", "Other")) {
            val r = read(bank, hs("Transfer", "from", "AED", "250.00", "-"))
            assert(!(r is ParseResult.Transaction && r.txn.merchant == "Account debit")) { "$bank -> $r" }
        }
        // appended text after the SIB notice and after the HSBC notice: anchored rules do not apply
        assert(read("Sharjah Islamic Bank", sib("AED", "10.00") + " Your card ending 1234 was used at SHOP.").let { it !is ParseResult.Transaction || it.txn.merchant != "Account debit" })
        assert(read("HSBC", hs("Transfer", "from", "AED", "250.00", "-") + " Thanks.").let { it !is ParseResult.Transaction || it.txn.merchant != "Account debit" })
        // credit-looking SIB wording (credited) is not turned into a debit
        val c = read("Sharjah Islamic Bank", "A/C 1234567890123 has been credited AED +150.50. Available Balance is AED +1,000.00 Ref. FTAB12CD34")
        assert(!(c is ParseResult.Transaction && c.txn.type == TxnType.TRANSFER_OUT)) { "$c" }
    }

    private fun gma(kind: String, cur: String, amt: String) =
        "From HSBC: 10DEC2026 $kind HSBC Global Money Account $cur $amt. Your available balance is $cur 1,420.75."

    @Test fun globalMoneyAccountCreditAndDebitAreReadWithNoAccountNamed() {
        for (cur in listOf("AED", "SAR", "USD", "EUR", "GBP", "PKR", "QAR")) {
            val c = txn("HSBC", gma("Add Money Credit to", cur, "1,120.50"))
            assertEquals(TxnType.TRANSFER_IN, c.type); assertEquals(cur, c.currency); assertEquals("1120.50", c.amount.toString())
            assertNull(c.cardLast4); assertEquals("Money added", c.merchant)
            val d = txn("HSBC", gma("online money transfer Debit from", cur, "80.00"))
            assertEquals(TxnType.TRANSFER_OUT, d.type); assertEquals(cur, d.currency); assertEquals("80.00", d.amount.toString())
            assertNull(d.cardLast4); assertEquals("Account debit", d.merchant)
        }
    }

    @Test fun globalMoneyAccountLookAlikesAreNotRead() {
        for ((bank, body) in listOf(
            "HSBC" to gma("Add Money Credit to", "EUR", "5.00") + " Thanks",
            "HSBC" to gma("Add Money Debit to", "EUR", "5.00"),
            "HSBC" to gma("online money transfer Credit from", "EUR", "5.00"),
            "HSBC UK" to gma("Add Money Credit to", "EUR", "5.00"),
            "HSBC" to "From HSBC: 10DEC2026 Add Money Credit to HSBC Savings Account EUR 5.00. Your available balance is EUR 9.00.")) {
            val r = read(bank, body)
            assert(!(r is ParseResult.Transaction && r.txn.merchant in setOf("Money added", "Account debit"))) { "$bank $body -> $r" }
        }
    }

    private fun cheque(a: String, b: String, cur: String = "AED") =
        "Cheque number 123456 of amount $cur $a has been cleared. The available balance on your account 1234567890123 is $cur $b."

    @Test fun livChequeClearedIsMoneyOutUnderEveryCurrency() {
        for ((cur, amt, want) in listOf(
            Triple("AED", "1,250.00", "1250.00"), Triple("SAR", "250.00", "250.00"), Triple("USD", "250.00", "250.00"),
            Triple("EUR", "250.00", "250.00"), Triple("GBP", "250.00", "250.00"), Triple("PKR", "250.00", "250.00"),
            Triple("INR", "1,50,000.00", "150000.00"))) {
            val t = txn("Liv", cheque(amt, "9,999.99", cur))
            assertEquals(TxnType.TRANSFER_OUT, t.type); assertEquals(cur, t.currency); assertEquals(want, t.amount.toString())
            assertEquals("0123", t.cardLast4); assertEquals("Cheque cleared", t.merchant)
        }
    }

    @Test fun livChequeLookAlikesAreNotRead() {
        for ((bank, body) in listOf(
            "Liv" to cheque("250.00", "750.00") + " Thanks",
            "Liv" to cheque("250.00", "750.00").replace("has been cleared", "has been deposited"),
            "Liv" to cheque("250.00", "750.00").replace("has been cleared", "has been returned"),
            "HSBC" to cheque("250.00", "750.00"))) {
            val r = read(bank, body)
            assert(!(r is ParseResult.Transaction && r.txn.merchant == "Cheque cleared")) { "$bank $body -> $r" }
        }
    }

    private fun assertHidden(bank: String, body: String) = assertIs<ParseResult.Ignored>(read(bank, body), "not hidden: $body")
    private fun assertNotRead(bank: String, body: String, merchants: Set<String>) {
        val r = read(bank, body)
        assert(!(r is ParseResult.Transaction && r.txn.merchant in merchants)) { "read $bank $body -> $r" }
    }

    @Test fun easyCashIsMoneyInWithNoAccountNamed() {
        for (cur in listOf("AED", "SAR", "USD", "EUR", "GBP", "PKR", "QAR")) {
            for (body in listOf(
                "Your EASY CASH request of $cur 5,000.00 on Card ending with 12345678 has been completed successfully for 12 months.",
                "Your EASY CASH request of $cur 5,000.00 on Card ending with 12345678 has been completed successfully for (12) months. Ref: IBM12345678901234567")) {
                val t = txn("Sharjah Islamic Bank", body)
                assertEquals(TxnType.TRANSFER_IN, t.type); assertEquals(cur, t.currency); assertEquals("5000.00", t.amount.toString())
                assertNull(t.cardLast4); assertEquals("Easy Cash", t.merchant)
            }
        }
        assertNotRead("Sharjah Islamic Bank", "Your EASY CASH request of AED 5,000.00 on Card ending with 12345678 has been completed successfully for 12 months. Thanks", setOf("Easy Cash"))
        assertNotRead("Sharjah Islamic Bank", "Your EASY CASH request of AED 5,000.00 on Card ending with 12345678 has been declined.", setOf("Easy Cash"))
        assertNotRead("HSBC", "Your EASY CASH request of AED 5,000.00 on Card ending with 12345678 has been completed successfully for 12 months.", setOf("Easy Cash"))
    }

    @Test fun transferOnItsWayAndRemittedAreMoneyOutWithNoAccountNamed() {
        for (cur in listOf("INR", "AED", "USD", "EUR", "GBP", "PKR")) {
            val t = txn("CBD", "Your transfer of $cur 25,000.00 is now on its way and will reach SOME PERSON shortly. Thank you")
            assertEquals(TxnType.TRANSFER_OUT, t.type); assertEquals(cur, t.currency); assertEquals("25000.00", t.amount.toString())
            assertNull(t.cardLast4); assertEquals("Outward remittance", t.merchant)
        }
        val h = txn("HDFC Bank", "We have remitted Rs 48,273.40 to SOME PERSON 1234 with PUNJAB NATIONAL BANK vide your ref 123456789 HDFC BANK")
        assertEquals(TxnType.TRANSFER_OUT, h.type); assertEquals("INR", h.currency); assertEquals("48273.40", h.amount.toString()); assertNull(h.cardLast4)
        assertNotRead("CBD", "Your transfer of INR 25,000.00 is now on its way and will reach SOME PERSON shortly. Thank you. Ref 1", setOf("Outward remittance"))
        assertNotRead("CBD", "Your transfer of INR 25,000.00 has failed and will not reach SOME PERSON.", setOf("Outward remittance"))
        assertNotRead("HDFC Bank", "We have remitted Rs 48,273.40 to SOME PERSON 1234 with PUNJAB NATIONAL BANK vide your ref 123456789 HDFC BANK Thanks", setOf("Outward remittance"))
        assertNotRead("HSBC", "Your transfer of INR 25,000.00 is now on its way and will reach SOME PERSON shortly. Thank you", setOf("Outward remittance"))
    }

    @Test fun noticesThatMoveNoMoneyAreHidden() {
        assertHidden("CBD", "CBD ALERTS: Your VISA Card ending with 1234 is temporarily blocked due to a suspicious transaction authorized at PAYPAL *SHOP for AED 12345.67 on 10/12/2026. Please call us on 600500000 to confirm the transaction and/or unblock the card.")
        assertHidden("Tabby", "Your transfer of AED 250.00 to SOME PERSON was cancelled. For more, go to the Tabby app.")
        for (tp in listOf("TPs 1000, equivalent to AED 10.00", "TPs 120, equivalent to AED .50"))
            assertHidden("ADCB", "Your request to redeem $tp, at SOME SHOP SHA was successful on 10-DEC-26. TPs balance:12345")
        assertHidden("Emirates NBD", "Dear Customer, the cheque number 123456 for AED 1250.00 deposited to account 123-12345-01 has been rejected due to this reason: Amount Differs in Words & Figures on 10-12-2026 14:30. For more information, you can WhatsApp our support team on 800123456.")
        assertHidden("Liv", "Dear SOME PERSON request received from for the amount of AED 250.00 has expired.")
        assertHidden("Sharjah Islamic Bank", "Your query with reference SR12345678901234567890, has been resolved. Thank you for banking with us. Kindly rate your experience www.example.com/rate")
        assertHidden("Other", "Dear Customer, the available balance for your account number 1234567890123 is AED 12345.67.")
        assertHidden("Other", "The available balance for your Savings Account number ending with 1234 is AED 123.45")
    }

    @Test fun nearestMoneyMessagesAreNotHidden() {
        // a real debit keeps reading
        assertIs<ParseResult.Transaction>(read("Liv", "AED 250.00 has been debited from your account no. 1234567890123 TO SOME PERSON WITH SPEND SAVE. The available balance is AED 750.00."))
        // a balance notice with extra wording about a debit is not hidden by the balance-only ignore
        assert(read("Other", "Dear Customer, AED 250.00 has been debited from your account number 1234567890123. The available balance for your account number 1234567890123 is AED 750.00.") !is ParseResult.Ignored)
    }
}
