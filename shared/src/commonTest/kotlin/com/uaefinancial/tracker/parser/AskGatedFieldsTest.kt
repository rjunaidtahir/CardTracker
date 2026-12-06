package com.uaefinancial.tracker.parser

import com.uaefinancial.tracker.core.ReportFields
import com.uaefinancial.tracker.parser.P28.apply
import com.uaefinancial.tracker.parser.P28.file
import com.uaefinancial.tracker.parser.P28.levers
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * 2.9.1 item 10: the new `ask` fields (currency, dateShape, accountForm, senderId, localEvidence) and how they are gated so
 * 2.8 / 2.9 phones keep their `ext`. Invented senders, wordings and numbers only.
 */
class AskGatedFieldsTest {
    @AfterTest fun reset() { RulesPack.apply(null); SmsParser.setHomeCurrency("AED") }

    private val newFields = listOf("currency", "dateShape", "accountForm", "senderId", "localEvidence")

    // ---- gating

    @Test fun the_28_and_29_field_list_never_changes() {
        // 2.8 (f23bceb) and 2.9 (main before 2.9.1) refuse the whole ext when `ask` names a field outside this exact set.
        assertEquals(
            setOf("fullerWords", "layout", "senderClass", "stage", "fieldsRead", "wholeAmount", "walletInfo", "pairInfo"),
            RulesPack.askFields,
        )
        assertEquals(newFields.toSet(), RulesPack.askFieldsGated)
        assertTrue(RulesPack.askFields.none { it in RulesPack.askFieldsGated })
    }

    /**
     * What a 2.8 / 2.9 engine does with a file (their parseExt, reduced to the part that matters here): it reads only `ext.ask`,
     * refuses the ext for a field outside [RulesPack.askFields], and never reads other ext keys such as `askGated`.
     */
    private fun olderEngineKeepsExt(json: String): Boolean {
        val ext = (MiniJson.parse(json) as Map<*, *>)["ext"] as? Map<*, *> ?: return true
        val ask = ext["ask"] as? List<*> ?: return true
        return ask.all { e -> ((e as Map<*, *>)["fields"] as List<*>).all { it in RulesPack.askFields } }
    }

    @Test fun a_new_field_in_ask_is_refused_as_older_engines_refuse_it() {
        for (f in newFields) {
            val json = file(ext = levers("ask") + ",\"ask\":[{\"sender\":\"HSBC\",\"fields\":[\"$f\"],\"until\":80}]")
            assertFalse(olderEngineKeepsExt(json), f) // what a 2.8 / 2.9 phone does: the whole ext is lost
            val out = RulesPack.parse(json)
            assertIs<RulesPack.Outcome.Ok>(out)
            // 2.9.1 refuses it too, so the shipped-pack tests catch a wrongly placed entry before any phone sees it.
            assertNotNull(out.pack.extRejected, f)
            assertTrue(out.pack.extRejected!!.contains("unknown field"), out.pack.extRejected)
        }
    }

    @Test fun new_fields_in_ask_gated_are_accepted_by_291_and_unseen_by_older_engines() {
        val json = file(
            ext = levers("ask") + ",\"ask\":[{\"bank\":\"HSBC\",\"fields\":[\"layout\"],\"until\":80}]" +
                ",\"askGated\":[{\"minEngine\":${SmsParser.ENGINE_VERSION},\"sender\":\"HSBC\",\"fields\":[" + newFields.joinToString(",") { "\"$it\"" } + "],\"until\":80}]",
        )
        assertTrue(olderEngineKeepsExt(json)) // 2.8 / 2.9 keep the ext: they never read askGated
        val pack = apply(json)
        assertNull(pack.extRejected)
        assertEquals(2, RulesPack.ask.size)
        assertEquals(newFields.toSet(), RulesPack.ask[1].fields)
        assertEquals(newFields.toSet(), ReportFields.askFor(RulesPack.ask, "hsbc", "HSBC", null, 80) - "layout")
    }

    @Test fun an_entry_for_a_newer_engine_is_skipped_not_refused() {
        val json = file(
            ext = levers("ask") + ",\"askGated\":[" +
                "{\"minEngine\":${SmsParser.ENGINE_VERSION + 1},\"bank\":\"*\",\"fields\":[\"someLaterField\"],\"until\":80}," +
                "{\"minEngine\":${SmsParser.ENGINE_VERSION},\"bank\":\"*\",\"fields\":[\"currency\"],\"until\":80}]",
        )
        val pack = apply(json)
        assertNull(pack.extRejected)
        assertEquals(listOf(setOf("currency")), RulesPack.ask.map { it.fields })
    }

    @Test fun ask_gated_entries_must_name_their_engine_and_known_fields() {
        for (bad in listOf(
            "{\"bank\":\"*\",\"fields\":[\"currency\"],\"until\":80}", // no minEngine
            "{\"minEngine\":${SmsParser.ENGINE_VERSION},\"bank\":\"*\",\"fields\":[\"phoneNumber\"],\"until\":80}", // unknown field for this engine
            "{\"minEngine\":${SmsParser.ENGINE_VERSION},\"fields\":[\"currency\"],\"until\":80}", // no bank, sender or hash
        )) {
            val out = RulesPack.parse(file(ext = levers("ask") + ",\"askGated\":[$bad]"))
            assertIs<RulesPack.Outcome.Ok>(out)
            assertNotNull(out.pack.extRejected, bad)
        }
    }

    @Test fun ask_gated_needs_the_ask_lever_like_ask() {
        apply(file(ext = "\"askGated\":[{\"minEngine\":${SmsParser.ENGINE_VERSION},\"bank\":\"*\",\"fields\":[\"currency\"],\"until\":80}]"))
        assertTrue(RulesPack.ask.isEmpty())
    }

    // ---- the values (public information only)

    private fun noDigitsOrWordsOf(value: String?, body: String) {
        if (value == null) return
        assertFalse(Regex("""\d{2,}""").containsMatchIn(value.replace(Regex("""[nx]\d{1,2}"""), "")), "digits leaked: $value")
        for (w in listOf("SOME", "SHOP", "RAVI", "outstanding")) if (body.contains(w)) assertFalse(value.contains(w), "text leaked: $value")
    }

    @Test fun currency_as_read() {
        assertEquals("AED:code", ReportFields.currencyAsRead("AED 1,234.56 debited from account XXXX1234"))
        assertEquals("INR:abbrev", ReportFields.currencyAsRead("Rs. 500.00 debited from A/c XXXXX12345"))
        assertEquals("AED:abbrev", ReportFields.currencyAsRead("Dhs 45 spent at SOME SHOP"))
        assertEquals("GBP:symbol", ReportFields.currencyAsRead("You paid £12.30 at SOME SHOP"))
        assertEquals("SAR:abbrev", ReportFields.currencyAsRead("Purchase 99.00 SR at SOME SHOP"))
        assertEquals("QQZ:unknown", ReportFields.currencyAsRead("QQZ 1,250.00 debited from your account"))
        assertNull(ReportFields.currencyAsRead("Your card is ready"))
    }

    @Test fun date_shape() {
        val sib = "Covered Card ending with 12345678 payment is due on 05-Jun,outstanding amount is AED 1,234.56"
        assertEquals("nn-MON+,w", ReportFields.dateShape(sib))
        assertEquals("nn/nn/nnnn", ReportFields.dateShape("AED 5.00 spent on 05/12/2026 at SOME SHOP"))
        assertEquals("nnMONnnnn+w", ReportFields.dateShape("Txn 05Dec2026Purchase at SOME SHOP"))
        assertEquals("nn-MON-nnnn,nn-nn-nn", ReportFields.dateShape("on 05-DEC-2026 and 06-12-26"))
        assertNull(ReportFields.dateShape("AED 12.50 spent"))
        noDigitsOrWordsOf(ReportFields.dateShape(sib), sib)
    }

    @Test fun account_form() {
        assertEquals("n8", ReportFields.accountForm("Covered Card ending with 12345678 payment is due"))
        assertEquals("x4n4", ReportFields.accountForm("AED 5.00 debited from account XXXX1234 at SOME SHOP"))
        assertEquals("n3-n3x3-n3", ReportFields.accountForm("A/C 123-456***-789 credited"))
        assertEquals("x6n4", ReportFields.accountForm("Rs 150.00 Dr. from A/C XXXXXX1234 and Cr. to RAVI"))
        assertNull(ReportFields.accountForm("AED 5.00 spent at SOME SHOP"))
        val v = ReportFields.accountForm("A/C 123-456***-789 credited")
        noDigitsOrWordsOf(v, "A/C 123-456***-789 credited")
    }

    @Test fun sender_id_with_attributed_bank_and_second_candidate() {
        // "HSBC" is listed by the built-in HSBC (UAE) and by the directory's HSBC UK.
        val f = ReportFields.senderIdFields("HSBC", "HSBC").toMap()
        assertEquals("HSBC", f["snd"])
        assertEquals("HSBC", f["sb"])
        assertEquals("HSBC UK", f["sb2"])
        val g = ReportFields.senderIdFields("HSBC", "HSBC UK").toMap()
        assertEquals("HSBC UK", g["sb"]); assertEquals("HSBC", g["sb2"])
        // A sender no bank lists: nothing (the sender class covers it); a phone number or a contact name never gets here.
        assertTrue(ReportFields.senderIdFields("QQZINFO", null).isEmpty())
        assertTrue(ReportFields.senderIdFields(null, "HSBC").isEmpty())
    }

    @Test fun gated_fields_only_for_what_was_asked_and_report_safely() {
        val body = "Covered Card ending with 12345678 payment is due on 05-Jun,outstanding amount is AED 1,234.56"
        assertTrue(ReportFields.gatedFields(setOf("layout"), body, "SIB", "Sharjah Islamic Bank").isEmpty())
        val all = ReportFields.gatedFields(RulesPack.askFieldsGated, body, "SIB", "Sharjah Islamic Bank").toMap()
        assertEquals("AED:code", all["cur"]); assertEquals("nn-MON+,w", all["ds"]); assertEquals("n8", all["af"])
        assertEquals("SIB", all["snd"]); assertEquals("Sharjah Islamic Bank", all["sb"])
        val kind = ReportFields.append("unread/wording", all.toList())
        assertTrue(kind.contains("|cur=AED:code|ds=nn-MON+,w|af=n8|snd=SIB|sb=Sharjah Islamic Bank"), kind)
        assertFalse(ReportFields.hasLongDigitRun(kind.substringAfter("unread/wording")), kind)
        assertEquals("uae:3,foreign:0,none:2", ReportFields.localEvidence(3, 0, 2))
    }
}
