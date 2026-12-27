package com.uaefinancial.tracker.parser

import com.uaefinancial.tracker.core.DateTime
import com.uaefinancial.tracker.parser.P28.file
import com.uaefinancial.tracker.parser.P28.ignore
import com.uaefinancial.tracker.parser.P28.levers
import com.uaefinancial.tracker.parser.P28.rule
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull

/** 3.0 task 8: a phone leaves out a bad entry and keeps the rest; the publishing checks still refuse the whole file. */
class RulesPackSkipTest {
    @AfterTest fun reset() { RulesPack.apply(null) }

    private fun good(id: String) = rule("Dubai Islamic Bank", id, """Your card {CARD} spent {CUR} {AMOUNT} at {MERCHANT}\.""")
    private val badRule = rule("Dubai Islamic Bank", "broken", """({AMOUNT}""")
    private val threeRules = "\"rules\":[${good("a")},$badRule,${good("c")}]"

    @Test fun one_bad_rule_of_three_is_skipped() {
        val out = RulesPack.parse(file(legacy = threeRules, ext = levers()), lenient = true)
        assertIs<RulesPack.Outcome.Ok>(out, "$out")
        assertEquals(listOf("pack:a", "pack:c"), out.pack.rules.map { it.rule.id })
        assertEquals(listOf("rules[1]"), out.skipped)
    }

    @Test fun publishing_checks_still_refuse_the_file() {
        assertIs<RulesPack.Outcome.Rejected>(RulesPack.parse(file(legacy = threeRules, ext = levers())))
    }

    @Test fun bad_ext_entries_are_skipped_and_the_ext_is_kept() {
        val ext = levers() + ",\"rules\":[$badRule,${good("ext-ok")}],\"ignore\":[" + ignore("Hides purchases", "was used for") + "]"
        val out = RulesPack.parse(file(legacy = "\"ignore\":[]", ext = ext), lenient = true)
        assertIs<RulesPack.Outcome.Ok>(out, "$out")
        assertNull(out.pack.extRejected)
        assertEquals(listOf("pack:ext-ok"), assertNotNull(out.pack.ext).rules.map { it.rule.id })
        assertEquals(listOf("ext.rules[0]", "ext.ignore[0]"), out.skipped)
    }

    @Test fun an_older_file_is_still_refused() {
        assertIs<RulesPack.Outcome.Rejected>(RulesPack.parse(file(legacy = threeRules, ext = levers()), currentVersion = Int.MAX_VALUE, lenient = true))
        assertIs<RulesPack.Outcome.Rejected>(RulesPack.parse("not json", lenient = true))
    }

    @Test fun bank_words_apply_to_their_bank_only() {
        val json = file(legacy = "\"ignore\":[]", ext = levers() + ",\"bankWords\":{\"Dubai Islamic Bank\":{\"debit\":[\"zorbed\"],\"credit\":[]}}")
        val out = RulesPack.parse(json)
        assertIs<RulesPack.Outcome.Ok>(out)
        assertNull(out.pack.extRejected)
        RulesPack.apply(out.pack)
        val at = DateTime.of(2026, 12, 20, 12, 0).toEpochMillis(SmsParser.UAE_ZONE)
        val text = "AED 45.00 zorbed on card ending 1234 at CORNER SHOP"
        val dib = SmsParser.parseAsBank("Dubai Islamic Bank", text, at)
        assertIs<ParseResult.Transaction>(dib, "$dib")
        assertEquals(TxnType.PURCHASE, dib.txn.type)
        assertIs<ParseResult.Failed>(SmsParser.parseAsBank("RAKBANK", text, at))
    }
}
