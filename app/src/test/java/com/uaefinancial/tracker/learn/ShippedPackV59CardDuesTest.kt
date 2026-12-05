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
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

/** 4 Dec 2026. Pack v59: Emirates NBD Arabic "debited from your account to settle credit card dues". Numbers are invented. */
class ShippedPackV59CardDuesTest {
    private val file = listOf(File("../rules/pack.json"), File("rules/pack.json")).first { it.exists() }
    private val id = "pack:enbd-arabic-card-dues-debit-20261204"

    @BeforeTest fun load() {
        val out = RulesPack.parse(file.readText(), currentVersion = 4)
        assertIs<RulesPack.Outcome.Ok>(out, (out as? RulesPack.Outcome.Rejected)?.reason)
        assertTrue(out.pack.version >= 59)
        RulesPack.apply(out.pack)
    }
    @AfterTest fun reset() { RulesPack.apply(null) }

    private fun read(body: String, bank: String = "Emirates NBD") = SmsParser.parseAsBank(bank, body, 1_795_000_000_000L, SmsParser.UAE_ZONE)

    @Test fun cardDuesDebitIsATransferFromTheAccountToTheCard() {
        for (card in listOf(" 4321", "4321")) {
            val r = read("تم خصم مبلغ AED 1,250.50 من حسابك 101XXX45XXX67 لتسديد مستحقات بطاقتك الائتمانية$card.")
            assertIs<ParseResult.Transaction>(r, "got $r")
            assertEquals(id, r.ruleId)
            assertEquals(TxnType.TRANSFER_OUT, r.txn.type)
            assertEquals("1250.50", r.txn.amount.toPlainString())
            assertEquals("AED", r.txn.currency)
            assertEquals("45XXX67", r.txn.cardLast4)
            assertEquals("4321", r.txn.toLast4)
            assertEquals(SmsParser.transferLabel("4321"), r.txn.merchant)
        }
    }

    @Test fun lookAlikesAreNotReadByThisRule() {
        for (m in listOf(
            "تم استلام AED 1,250.50 كدفعة لصالح بطاقتك الائتمانية المنتهية أرقامها بـ 4321 في 03/12/2026 10:00 عبر الخدمات المصرفية عبر الإنترنت.",
            "تمت عملية شراء في AED 120.00 SOME SHOP على البطاقة 4321 الائتمان المتوفر AED 900.00",
            "تم إيداع مبلغ AED 1,250.50 في حسابك 101XXX45XXX67",
            "سيتم خصم مبلغ AED 1,250.50 من حسابك 101XXX45XXX67 لتسديد مستحقات بطاقتك الائتمانية 4321.",
        )) {
            val r = read(m)
            assertNotEquals(id, (r as? ParseResult.Transaction)?.ruleId, m)
        }
        val other = read("تم خصم مبلغ AED 10.00 من حسابك 101XXX45XXX67 لتسديد مستحقات بطاقتك الائتمانية 4321.", "ADCB")
        assertNotEquals(id, (other as? ParseResult.Transaction)?.ruleId)
    }
}
