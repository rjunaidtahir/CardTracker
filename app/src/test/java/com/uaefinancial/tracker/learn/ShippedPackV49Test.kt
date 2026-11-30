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
 * 30 Nov 2026 (19:23 run). Pack v49: one reading rule, from ONE loose-masked report (2.8/e8): Emirates NBD Arabic card purchase
 * "(Arabic: purchase made at) AED x MERCHANT (on card) 1234 (available credit) AED y" (credit card, debit, amount, card, merchant; no date).
 */
class ShippedPackV49Test {
    private val file = listOf(File("../rules/pack.json"), File("rules/pack.json")).first { it.exists() }
    private val zone = SmsParser.UAE_ZONE
    private val received = 1_795_000_000_000L
    private val enbd = "Emirates NBD"
    private val head = "تمت عملية شراء في"
    private val mid = "على البطاقة"
    private val tail = "الائتمان المتوفر"

    @BeforeTest fun load() {
        val out = RulesPack.parse(file.readText(), currentVersion = 4)
        assertIs<RulesPack.Outcome.Ok>(out, (out as? RulesPack.Outcome.Rejected)?.reason)
        assertTrue(out.pack.extRejected == null, "ext rejected: ${out.pack.extRejected}")
        assertTrue(out.pack.version >= 49)
        RulesPack.apply(out.pack)
    }
    @AfterTest fun reset() { RulesPack.apply(null) }

    private fun read(bank: String, body: String) = SmsParser.parseAsBank(bank, body, received, zone)

    @Test fun enbdArabicPurchaseIsReadWithCardAndMerchant() {
        for ((amt, shop) in listOf("12.00" to "ZAKI SMOKING,DUBAI", "1,234.50" to "TRAVEL BUREAU, AL AIN", "45.25" to "NOON")) {
            for (lim in listOf("5.00", "12,345.67")) {
                val r = read(enbd, "$head AED $amt $shop $mid 1234 $tail AED $lim")
                assertIs<ParseResult.Transaction>(r, "got $r")
                assertEquals("pack:enbd-arabic-card-purchase-20261130", r.ruleId)
                assertEquals(TxnType.PURCHASE, r.txn.type)
                assertEquals(0, r.txn.amount.compareTo(amt.replace(",", "").toBigDecimal()))
                assertEquals("AED", r.txn.currency)
                assertEquals("1234", r.txn.cardLast4)
                assertTrue(r.txn.merchant.orEmpty().contains(shop.substringBefore(",").substringBefore(" ").take(3), ignoreCase = true), "merchant ${r.txn.merchant}")
            }
        }
    }

    @Test fun lookAlikesAreNotReadByTheNewRule() {
        fun notNew(bank: String, body: String) {
            val r = read(bank, body)
            assertTrue(!(r is ParseResult.Transaction && r.ruleId.endsWith("enbd-arabic-card-purchase-20261130")), "got $r for $body")
        }
        // other bank, same words
        notNew("FAB", "$head AED 12.00 ZAKI SMOKING,DUBAI $mid 1234 $tail AED 500.00")
        // a different verb (refund / reversal wording) must not match
        notNew(enbd, "تم رد مبلغ AED 12.00 ZAKI SMOKING,DUBAI $mid 1234 $tail AED 500.00")
        // missing available-credit part (different shape)
        notNew(enbd, "$head AED 12.00 ZAKI SMOKING,DUBAI $mid 1234")
        // existing Arabic payment-received reading unchanged
        val pay = read(enbd, "تم استلام AED 500.00 كدفعة لصالح بطاقتك الائتمانية المنتهية أرقامها بـ 1234 في 01-12-2026 عبر الخدمات المصرفية عبر الإنترنت.")
        if (pay is ParseResult.Transaction) assertTrue(pay.ruleId != "pack:enbd-arabic-card-purchase-20261130")
    }
}
