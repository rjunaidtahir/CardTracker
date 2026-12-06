package com.uaefinancial.tracker.core

import com.uaefinancial.tracker.parser.BankRules
import com.uaefinancial.tracker.parser.Currencies
import com.uaefinancial.tracker.parser.GlobalBanks
import com.uaefinancial.tracker.parser.RulesPack
import com.uaefinancial.tracker.parser.SmsParser

/**
 * The 2.8 extra report keys (section 6 of the 2.8 spec): `|key=value` pairs appended to the existing report kind, so the
 * kinds and prefixes the accuracy loop already parses never change. Values are only codes, counts, versions, hashes and
 * public bank names: never a sender's letters (a contact or chat name), never a phone number, never message text, never
 * a digit run beyond what the masked shape already carries. Pure logic so it is tested without a phone.
 *
 * Keys: sid (stable id = the dedupe hash), pv (rules version), ev (engine version), st (stage), fr (fields read), rule (rule or
 * ignore label hash), sc / len / nb (sender class), ab (attributed bank), amt (amount layout, ask only), w / wc / wsms
 * (wallet, ask only), cu (2.9.1: currency code or sign not on the list, unread only), mg (merge fields), n / cleared / still / held / hidden / merged / seen / confident / review / byBank / day.
 */
object ReportFields {
    /** The kind text is posted to a Google Form short-answer field: kept well inside what the form takes. */
    const val MAX_KIND = 500

    private val safeValue = Regex("""[A-Za-z0-9_.,:+\-/& ]+""")

    /** A value made safe for the kind text: no `|` or `=`, only plain characters, at most [max] long; null when nothing is left. */
    fun clean(v: String?, max: Int = 80): String? {
        val t = v?.trim()?.replace('|', '/')?.replace('=', ':') ?: return null
        val kept = t.filter { safeValue.matches(it.toString()) }.take(max).trim()
        return kept.ifEmpty { null }
    }

    /** [kind] with the fields appended as `|k=v` (empty values left out), never longer than [MAX_KIND] (later keys dropped first). */
    fun append(kind: String, fields: List<Pair<String, String?>>): String {
        val sb = StringBuilder(kind)
        for ((k, v) in fields) {
            val c = clean(v, if (k == "byBank" || k == "mg") 200 else 80) ?: continue
            val piece = "|$k=$c"
            if (sb.length + piece.length > MAX_KIND) break
            sb.append(piece)
        }
        return sb.toString()
    }

    /** Sender classes for `sc=` (never the sender's letters). */
    object SenderClass {
        const val SPACES = "SPACES"
        const val DIGITS_ONLY = "DIGITS_ONLY"
        const val SHORT_CODE = "SHORT_CODE"
        const val LONG_DIGITS = "LONG_DIGITS"
        const val USER_NAMED_CHAT = "USER_NAMED_CHAT"
        const val ODD_CHARS = "ODD_CHARS"
        const val PUBLIC_ID_UNKNOWN = "PUBLIC_ID_UNKNOWN"
    }

    fun lengthBucket(n: Int): String = when {
        n <= 3 -> "1-3"
        n <= 6 -> "4-6"
        n <= 10 -> "7-10"
        n <= 15 -> "11-15"
        else -> "16+"
    }

    /**
     * (sc, len, nb) for a sender: [publicId] is the sender as a bank prints it (null for a contact name or a phone number),
     * [addedByUser] when you added this chat by hand. nb is a built-in bank whose name the sender spells (spaces and case ignored).
     */
    fun senderClass(sender: String, publicId: String?, addedByUser: Boolean): Triple<String, String, String?> {
        val s = sender.trim()
        val digits = s.count { it.isDigit() }
        val cls = when {
            publicId != null && s.all { it.isDigit() } -> SenderClass.SHORT_CODE
            publicId != null -> SenderClass.PUBLIC_ID_UNKNOWN
            addedByUser && s.any { it.isLetter() } -> SenderClass.USER_NAMED_CHAT
            s.isNotEmpty() && s.all { it.isDigit() || it == '+' || it == ' ' || it == '-' } -> if (digits >= 10) SenderClass.LONG_DIGITS else if (digits in 3..6) SenderClass.SHORT_CODE else SenderClass.DIGITS_ONLY
            s.contains(' ') -> SenderClass.SPACES
            else -> SenderClass.ODD_CHARS
        }
        val n = SmsParser.normalizeSender(s)
        val nb = BankRules.banks.firstOrNull { SmsParser.normalizeSender(it.name) == n && n.length >= 3 }?.name
        return Triple(cls, lengthBucket(s.length), nb)
    }

    /**
     * The report fields `ask` entries switch on for a message: entries for its bank (lower case) or "*", its public sender ID
     * or its shape hash, still in force for [packVersion] (`until` >= version).
     */
    fun askFor(asks: List<RulesPack.Ask>, bankLower: String?, publicSender: String?, hash: String?, packVersion: Int): Set<String> =
        asks.filter { a ->
            a.until >= packVersion &&
                (a.bank == null || a.bank == "*" || a.bank == bankLower) &&
                (a.sender == null || a.sender.equals(publicSender, ignoreCase = true)) &&
                (a.hash == null || a.hash == hash)
        }.flatMap { it.fields }.toSet()

    /** The amount layout of a layout-masked shape: "3.2,1,3.2-" from its {AMT:..} tokens (each with a trailing sign if any). */
    fun amountLayout(layoutShape: String): String? =
        Regex("""\{AMT:([0-9,.']+)\}([+-]?)""").findAll(layoutShape).map { it.groupValues[1] + it.groupValues[2] }.toList()
            .takeIf { it.isNotEmpty() }?.joinToString(";")

    /** Card name shape + last-four shape of a wallet line ("Visa Signature 1234" -> "Visa_Signature:4"), never the digits. */
    fun walletCardShape(text: String): String? {
        val m = Regex("""\b(Visa|Mastercard|Amex|American Express|Wio|Debit|Credit)(?:\s+([A-Z][a-z]+))?\s+(?:[•*·]+\s?)?(\d{4})\b""").find(text) ?: return null
        val name = listOfNotNull(m.groupValues[1], m.groupValues[2].ifEmpty { null }).joinToString("_")
        return "$name:${m.groupValues[3].length}"
    }

    // ---------------------------------------------------------------- 2.9.1 ask fields (RulesPack.askFieldsGated)

    /**
     * The report keys for the 2.9.1 ask fields in [asked], for a message whose (normalized) text is [text]. Values are codes,
     * shapes and public names only: never message text, never a digit of an amount, a date or an account.
     * `cur` (currency), `ds` (dateShape), `af` (accountForm), `snd`/`sb`/`sb2` (senderId). `localEvidence` needs the phone's
     * message store and is added by the app (see [localEvidence]).
     */
    fun gatedFields(asked: Set<String>, text: String, publicSender: String?, attributedBank: String?): List<Pair<String, String?>> {
        val out = mutableListOf<Pair<String, String?>>()
        if ("currency" in asked) out += "cur" to currencyAsRead(text)
        if ("dateShape" in asked) out += "ds" to dateShape(text)
        if ("accountForm" in asked) out += "af" to accountForm(text)
        if ("senderId" in asked) out += senderIdFields(publicSender, attributedBank)
        return out
    }

    private val curBefore: Regex by lazy {
        Regex("""(?<![A-Za-z])(${SmsParser.currencyWordAlternation}|${SmsParser.currencySymbolAlternation})\.?\s?(?=\d)""")
    }
    private val curAfter: Regex by lazy {
        Regex("""(?<=\d)\s?(${SmsParser.currencyWordAlternation}|${SmsParser.currencySymbolAlternation})(?![A-Za-z])""")
    }

    /**
     * `currency`: the code of the first currency written next to an amount, and how it was written: "AED:code", "INR:abbrev"
     * (Rs., Dhs, SR …), "GBP:symbol" (£, $ …), or "QQZ:unknown" for a code or sign not on the list (see SmsParser.unknownCurrencyIn).
     */
    fun currencyAsRead(text: String): String? {
        val hit = listOfNotNull(curBefore.find(text), curAfter.find(text)).minByOrNull { it.range.first }
        if (hit != null) {
            val raw = hit.groupValues[1]
            val code = SmsParser.normalizeCurrency(raw)
            val form = when {
                raw.length == 3 && raw.all { it in 'A'..'Z' } && Currencies.isCode(raw) -> "code"
                raw.any { it.isLetter() } -> "abbrev"
                else -> "symbol"
            }
            return "$code:$form"
        }
        return SmsParser.unknownCurrencyIn(text)?.let { "$it:unknown" }
    }

    private val dateLike: Regex by lazy {
        Regex(
            "(?<![\\d/.])(?:${SmsParser.NUMDATE}|${SmsParser.WORDDATE_T}|\\d{1,2}[A-Za-z]{3}\\d{2,4}|${SmsParser.DAYMONTH})(?![\\d/]|\\.\\d)",
            RegexOption.IGNORE_CASE,
        )
    }

    /**
     * `dateShape`: the shape of each date in the message (at most 3), digits as n and month names as MON: "nn-MON",
     * "nn/nn/nnnn", "nnMONnnnn". "+w" when a word follows with no space ("05Dec2026Purchase"), "+,w" after a comma ("05-Jun,outstanding").
     */
    fun dateShape(text: String): String? =
        dateLike.findAll(text).take(3).map { m ->
            val s = m.value.replace(Regex("""[A-Za-zÀ-ÿ]+"""), "\u0001").replace(Regex("""\d"""), "n").replace("\u0001", "MON").replace(' ', '_')
            val next = text.getOrNull(m.range.last + 1)
            val after = text.getOrNull(m.range.last + 2)
            s + when {
                next != null && next.isLetter() -> "+w"
                next == ',' && after != null && after.isLetter() -> "+,w"
                else -> ""
            }
        }.toList().takeIf { it.isNotEmpty() }?.joinToString(",")

    private val accountToken = Regex(
        """(?:\b(?:card|a/?c|acc(?:oun)?t|acct|ending(?:\s+(?:with|in))?|ends\s+with|no)\b\.?[^A-Za-z0-9]{0,4}|(?<![A-Za-z0-9])(?=[Xx*•#]{2,}\d))""" +
            """([0-9Xx*•#](?:[0-9Xx*•#]|[- ](?=[0-9Xx*•#])){2,29})(?![0-9A-Za-z])""",
        RegexOption.IGNORE_CASE,
    )

    /**
     * `accountForm`: the shape of each card or account number (at most 3), as runs: n = digits, x = mask characters (X * • #),
     * "-" and "_" for a dash and a space: "XXXX1234" -> "x4n4", "123-456***-789" -> "n3-n3x3-n3", "12345678" -> "n8". Counts only.
     */
    fun accountForm(text: String): String? =
        accountToken.findAll(text).map { it.groupValues[1] }.filter { t -> t.any { it.isDigit() } }.distinct().take(3).map { t ->
            buildString {
                var i = 0
                while (i < t.length) {
                    val c = t[i]
                    val cls = when { c.isDigit() -> 'n'; c == '-' -> '-'; c == ' ' -> '_'; else -> 'x' }
                    var j = i
                    while (j < t.length && when (cls) { 'n' -> t[j].isDigit(); '-' -> t[j] == '-'; '_' -> t[j] == ' '; else -> !t[j].isDigit() && t[j] != '-' && t[j] != ' ' }) j++
                    append(cls); if (cls == 'n' || cls == 'x') append(j - i)
                    i = j
                }
            }
        }.toList().takeIf { it.isNotEmpty() }?.joinToString(",")

    /**
     * `senderId`: for a public bank sender ID only (one that a built-in bank or the bank directory lists): `snd` the ID, `sb` the
     * bank the app attributed it to ([attributedBank], a public bank name), `sb2` the second bank that lists the same ID
     * (a UAE bank and a foreign bank both sending as "HSBC"). Nothing for a sender no bank lists (the sender class covers it).
     */
    fun senderIdFields(publicSender: String?, attributedBank: String?): List<Pair<String, String?>> {
        if (publicSender.isNullOrBlank()) return emptyList()
        val builtIn = BankRules.banks.filter { b -> b.senderIds.any { SmsParser.senderMatches(publicSender, it) } }.map { it.name }
        val directory = GlobalBanks.matchesBySender(publicSender).map { it.name }
        val candidates = (builtIn + directory).distinctBy { it.lowercase() }
        if (candidates.isEmpty()) return emptyList()
        val first = attributedBank?.takeIf { a -> candidates.any { it.equals(a, ignoreCase = true) } } ?: candidates.first()
        val second = candidates.firstOrNull { !it.equals(first, ignoreCase = true) }
        return listOf("snd" to publicSender, "sb" to first, "sb2" to second)
    }

    /**
     * `localEvidence` (key `le`): how the phone read the OTHER messages from the same sender ID, counts only:
     * "uae:<read by a UAE bank's rule>,foreign:<read under a foreign directory bank>,none:<not read>".
     */
    fun localEvidence(byUaeRule: Int, byForeignBank: Int, byNeither: Int): String = "uae:$byUaeRule,foreign:$byForeignBank,none:$byNeither"

    /** True when [text] holds a digit run of [max]+1 or more outside the masked tokens (a report must never carry one). */
    fun hasLongDigitRun(text: String, max: Int = 3): Boolean =
        Regex("""\d{${max + 1},}""").containsMatchIn(text.replace(Regex("""\{[A-Z]+(?::[^{}\s]+)?\}"""), ""))
}
