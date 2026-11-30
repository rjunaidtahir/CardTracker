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
import kotlin.test.assertTrue

/**
 * 29 Nov 2026 (09:xx run). Pack v42: two reading rules and two narrow ignores. Wordings invented from loose-masked (2.8/e8) shapes.
 * - DIB "has been drawn from A/C No. ... as OWN ACCOUNT TRNSFER" (TRANSFER_OUT, many reports since 22 Nov).
 * - Wallet notification "<merchant>. AED x with FAB <name> Credit Card 1234" (ONE report; single-report rule).
 * - Ignore: e& money "in cash rewards will expire tomorrow" (reports 22, 23, 25 and 27 Nov); Mashreq Arabic low-credit-limit notice (2 reports, 26 and 27 Nov).
 */
class ShippedPackV42Test {
    private val file = listOf(File("../rules/pack.json"), File("rules/pack.json")).first { it.exists() }
    private val zone = SmsParser.UAE_ZONE
    private val received = 1_795_000_000_000L
    private val dib = "Dubai Islamic Bank"
    private val labels = listOf("Notice: e& cash rewards expire tomorrow", "Notice: Mashreq low limit (Arabic)")

    @BeforeTest fun load() {
        val out = RulesPack.parse(file.readText(), currentVersion = 4)
        assertIs<RulesPack.Outcome.Ok>(out, (out as? RulesPack.Outcome.Rejected)?.reason)
        assertTrue(out.pack.extRejected == null, "ext rejected: ${out.pack.extRejected}")
        assertTrue(out.pack.version >= 42)
        RulesPack.apply(out.pack)
    }
    @AfterTest fun reset() { RulesPack.apply(null) }

    private fun read(bank: String, body: String) = SmsParser.parseAsBank(bank, body, received, zone)

    private fun entry(label: String): Regex {
        val out = RulesPack.parse(file.readText(), currentVersion = 4)
        assertIs<RulesPack.Outcome.Ok>(out)
        val e = out.pack.ignore.first { it.label == label }
        assertTrue(e.label.length <= 40)
        return Regex(e.pattern, RegexOption.IGNORE_CASE)
    }

    private fun txn(bank: String, body: String, id: String): com.uaefinancial.tracker.parser.ParsedTransaction {
        val r = read(bank, body)
        assertIs<ParseResult.Transaction>(r, "got $r for $body")
        assertEquals("pack:$id", r.ruleId, "got $r")
        return r.txn
    }

    @Test fun dibOwnAccountTransferIsReadAsTransferOut() {
        for (reason in listOf("OWN ACCOUNT TRNSFER", "OWN ACCOUNT TRANSFER")) {
            val t = txn(dib, "AED 1,500.00 has been drawn from A/C No. 123-654321XXXX-02 as $reason. Available balance is 34.56", "dib-drawn-own-transfer-20261129")
            assertEquals(TxnType.TRANSFER_OUT, t.type); assertEquals("1500.00", t.amount.toPlainString()); assertEquals("AED", t.currency)
            assertEquals("21XXXX02", t.cardLast4); assertEquals("Own account transfer", t.merchant)
        }
    }

    @Test fun dibLookAlikesKeepTheirReading() {
        val fees = txn(dib, "AED 5.25 has been drawn from A/C No. 123-123456XXXX-01 as OUTWARD UAE FUNDS TRF CHGS IPI. Available balance is 1,234.56", "dib-drawn-fees-20261126")
        assertEquals("Bank fees", fees.merchant)
        val out = txn(dib, "AED 3.15 has been drawn from A/C No. 123-123456XXXX-01 as OUTWARD UAE FUNDS TRANS IPI. Available balance is 1,234.56", "dib-drawn-outward-transfer-20261126")
        assertEquals(TxnType.TRANSFER_OUT, out.type)
        val bill = txn(dib, "AED 120.00 has been drawn from A/C No. 123-123456XXXX-01 as ETISALAT PAYMENT. Available balance is 1,234.56", "dib-drawn-bill-payment-20261126")
        assertEquals("ETISALAT", bill.merchant)
        // a credit is not read by the new rule
        val credit = read(dib, "AED 500.00 has been credited to A/C No. 123-123456XXXX-01 as OWN ACCOUNT TRNSFER. Available balance is 1,234.56")
        assertTrue(!(credit is ParseResult.Transaction && credit.ruleId.endsWith("dib-drawn-own-transfer-20261129")), "got $credit")
        // extra words after the reason: not read by the new rule (stays in Needs review)
        val fee = read(dib, "AED 500.00 has been drawn from A/C No. 123-123456XXXX-01 as OWN ACCOUNT TRNSFER FEES. Available balance is 1,234.56")
        assertTrue(fee !is ParseResult.Transaction, "got $fee")
        // other bank, same words: not read by the new rule
        val other = read("Emirates NBD", "AED 500.00 has been drawn from A/C No. 123-123456XXXX-01 as OWN ACCOUNT TRNSFER. Available balance is 1,234.56")
        assertTrue(other !is ParseResult.Transaction, "got $other")
    }

    @Test fun walletFabCreditCardPaymentIsReadAsPurchase() {
        for ((body, merchant, last4, amount) in listOf(
            listOf("CELLAR LLC. AED 45.50 with FAB Platinum Cashback Credit Card 1234", "CELLAR LLC", "1234", "45.50"),
            listOf("Spinneys Dubai. AED 210.00 with FAB Cashback Credit Card 9876", "Spinneys Dubai", "9876", "210.00"),
        )) {
            val t = txn("Wallet", body, "wallet-card-payment-fab-credit-20261129")
            assertEquals(TxnType.PURCHASE, t.type); assertEquals(amount, t.amount.toPlainString()); assertEquals("AED", t.currency)
            assertEquals(last4, t.cardLast4); assertEquals(merchant, t.merchant)
        }
    }

    @Test fun walletLookAlikesKeepTheirReading() {
        assertEquals("wallet-card-payment-visa-20261123", (read("Wallet", "CELLAR LLC. AED 45.50 with Visa Infinite 1234") as ParseResult.Transaction).ruleId.removePrefix("pack:"))
        assertEquals("wallet-card-payment-personal-20261123", (read("Wallet", "CELLAR LLC. AED 45.50 with Wio Personal 1234") as ParseResult.Transaction).ruleId.removePrefix("pack:"))
        // no card digits: not read by the new rule
        assertTrue(read("Wallet", "CELLAR LLC. AED 45.50 with FAB Platinum Cashback Credit Card") !is ParseResult.Transaction)
        // 30 Nov 2026 (owner order: clear every stuck shape): a card name without digits is now read as a purchase on the unnamed Wallet account (v46)
        val noDigits = read("Wallet", "Mashreq Debit Mastercard. Dubai Refreshment AED 12.00")
        assertTrue(noDigits is ParseResult.Transaction && noDigits.ruleId.removePrefix("pack:") == "wallet-notification-debit-no-card-20261130", "got $noDigits")
        assertTrue((noDigits as ParseResult.Transaction).txn.cardLast4 == null)
        // a refund stays a refund
        val refund = read("Wallet", "Refund CELLAR LLC. AED 45.50 credited with FAB Platinum Cashback Credit Card 1234 now available")
        assertTrue(refund is ParseResult.Transaction && refund.txn.type == TxnType.REFUND, "got $refund")
        // another bank with the same words: not read by the new rule
        assertTrue(read("Emirates NBD", "CELLAR LLC. AED 45.50 with FAB Platinum Cashback Credit Card 1234") !is ParseResult.Transaction)
    }

    @Test fun newNoticesAreIgnored() {
        val cases = listOf(
            "e& money" to ("AED 12.50 in cash rewards will expire tomorrow. Use them today via your e& money app. Transfer them to your account as cash or share your rewards with friends!" to labels[0]),
            "e& money" to ("AED 7.00 in cash rewards will expire tomorrow. Use them today via your e& money app. Transfer them to your account as cash or share your rewards with friends!" to labels[0]),
            "Mashreq" to ("عميلنا العزيز، إن الحد الائتماني المتاح على (بطاقتك) بطاقاتك الائتمانية من المشرق أقل من 10%، وقد يؤدي تجاوز الحد الخاص بك إلى احتساب رسوم بقيمة AED 250.00. للمساعدة في إدارة ديونك، زر https://example.com ابقَ على اطلاع" to labels[1]),
            "Mashreq" to ("عميلنا العزيز، إن الحد الائتماني المتاح على بطاقتك الائتمانية من المشرق أقل من 5%، وقد يؤدي تجاوز الحد الخاص بك إلى احتساب رسوم بقيمة AED 250.00. زر https://example.com" to labels[1]),
        )
        for ((bank, c) in cases) {
            val (body, label) = c
            assertTrue(entry(label).containsMatchIn(body), body)
            for (b in listOf(bank, "Unknown Test Bank")) {
                val r = read(b, body)
                assertIs<ParseResult.Ignored>(r, "got $r for $b")
                assertEquals(label, r.reason)
            }
        }
    }

    @Test fun lookAlikesAreNotIgnored() {
        val bodies = listOf(
            "e& money" to "Good news! AED 50.00 from John Smith in your account. Check your new balance: 1,234.56 Transaction ID: 123456789",
            "e& money" to "Congratulations! You have successfully shared AED 5.00 cash rewards with 971501234567 . Your available cash reward balance is AED 3.00 .",
            "Mashreq" to "AED 50.00 cash rewards have been credited to your Mashreq Credit Card ending 1234 on 27/11/2026",
            "Mashreq" to "تم خصم AED 100.00 من بطاقتك الائتمانية المنتهية بـ 1234 لدى CARREFOUR. الحد الائتماني المتاح AED 5,000.00",
            "Mashreq" to "Thank you for using your Card ending 1234 for AED 45.00 at CARREFOUR on 27/11/2026 10:15. Avl Limit AED 5,000.00",
        )
        for ((bank, body) in bodies) {
            for (l in labels) assertTrue(!entry(l).containsMatchIn(body), "$l matched $body")
            val r = read(bank, body)
            if (r is ParseResult.Ignored) assertTrue(r.reason !in labels, body)
        }
        val purchase = read("Mashreq", "Thank you for using your Card ending 1234 for AED 45.00 at CARREFOUR on 27/11/2026 10:15. Avl Limit AED 5,000.00")
        assertTrue(purchase is ParseResult.Transaction && purchase.txn.type == TxnType.PURCHASE, "got $purchase")
        val arabic = read("Mashreq", "تم خصم AED 100.00 من بطاقتك الائتمانية المنتهية بـ 1234 لدى CARREFOUR. الحد الائتماني المتاح AED 5,000.00")
        assertTrue(arabic is ParseResult.Transaction, "got $arabic")
    }

    @Test fun wioTwoAmountCardPaymentIsStillRead() {
        val t = txn("Wio", "✅ card payment. AED 85.00 (AED 85.00) at La tabatiere using your Wio Personal card 1234 with Own AED funds", "wio-card-payment-two-amounts-20261123")
        assertEquals(TxnType.PURCHASE, t.type); assertEquals("1234", t.cardLast4)
    }

    @Test fun packCountsAfterV42() {
        val out = RulesPack.parse(file.readText(), currentVersion = 4)
        assertIs<RulesPack.Outcome.Ok>(out, (out as? RulesPack.Outcome.Rejected)?.reason)
        assertTrue(out.pack.version >= 42)
        assertTrue(out.pack.ignore.size >= 64)
        assertTrue(out.pack.rules.any { it.rule.id.endsWith("wallet-card-payment-fab-credit-20261129") })
    }
}
