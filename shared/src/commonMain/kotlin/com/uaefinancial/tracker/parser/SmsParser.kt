package com.uaefinancial.tracker.parser
import com.uaefinancial.tracker.core.CalendarDate
import com.uaefinancial.tracker.core.DateTime
import com.uaefinancial.tracker.core.Decimal
import com.uaefinancial.tracker.core.UAE_OFFSET_MINUTES


/**
 * Parsing engine: bank rules first (BankRules.kt), then the smart reader (SmartParser.kt) for anything the
 * rules don't cover. You normally don't need to touch this file: edit BankRules.kt instead.
 */
object SmsParser {

    /**
     * Bump this whenever a change here, in BankRules.kt or in SmartParser.kt can read a stored message differently, or a
     * change in Repository.kt can file one differently (11: an entry keeps its account when its message names none;
     * 12: FAB's two messages for one bill or card payment are one entry).
     * The apps re-read every stored message once when it changes, so fixes reach messages already in Needs review
     * (and a message a newer rule recognises as an OTP is deleted).
     */
    const val ENGINE_VERSION: Int = 12

    /** UAE time: UTC+4 all year. Zones are passed as minutes ahead of UTC. */
    const val UAE_ZONE: Int = UAE_OFFSET_MINUTES

    /**
     * Minutes ahead of UTC at a moment, for dates written in messages without a zone. The apps set this from the
     * phone's time zone (with daylight saving); tests and the default use UAE time.
     */
    @kotlin.concurrent.Volatile
    var zoneAt: (Long) -> Int = { UAE_OFFSET_MINUTES }
        private set

    fun setZoneProvider(provider: (Long) -> Int) { zoneAt = provider }

    /** A fixed offset (e.g. from an app that only knows the current one). */
    fun setZoneMinutes(minutes: Int) { zoneAt = { minutes } }

    /**
     * True where numeric dates are written month first (09/28/2026 in the United States). Unambiguous dates are read
     * correctly either way (13/09 is always day first, 09/13 always month first). Set by the apps from the region.
     */
    @kotlin.concurrent.Volatile
    var monthFirstDates: Boolean = false
        private set

    fun setMonthFirstDates(value: Boolean) { monthFirstDates = value }

    /** Regions that write dates month first. */
    fun isMonthFirstRegion(countryCode: String): Boolean =
        countryCode.uppercase() in setOf("US", "PR", "GU", "AS", "VI", "UM", "MP", "FM", "MH", "PW", "PH", "BZ", "KY")

    /** 13/09/2026 · 09-13-26 · 28.09.2026 · 2026-09-28 */
    internal const val NUMDATE = """(?:\d{4}-\d{1,2}-\d{1,2}|\d{1,2}[./-]\d{1,2}[./-]\d{2,4})"""
    /** Month names in English, German, French, Spanish, Portuguese, Italian and Dutch (with accents). */
    private const val MON = """[A-Za-zÀ-ÿ]{3,10}\.?"""
    /** 08-SEP-2026 / 25/Mar/2026 / 7 July 2026 / May 25 2026 / 28. September 2026 / 28 de septiembre de 2026 */
    internal const val WORDDATE_T =
        """\d{1,2}[/-][A-Za-z]{3,9}[/-]\d{2,4}|\d{1,2}\.?\s+(?:de\s+)?$MON,?\s+(?:de\s+)?\d{4}|[A-Za-z]{3,9}\.?\s+\d{1,2},?\s+\d{4}"""
    /** An English month name or its 3-4 letter abbreviation (only these: a year-less date must name a real month). */
    private const val MONTH_EN =
        """(?:jan(?:uary)?|feb(?:ruary)?|mar(?:ch)?|apr(?:il)?|may|june?|july?|aug(?:ust)?|sep(?:t(?:ember)?)?|oct(?:ober)?|nov(?:ember)?|dec(?:ember)?)\b\.?"""
    private const val ORDINAL = """(?:st|nd|rd|th)?"""
    /**
     * 2.9.1 (item 26): a date written as day and month only, no year: "05-Jun", "28 Dec", "28th December", "Dec 28", "28/12",
     * "28-12". Only for {DUE} and {STMTDATE}, and only as the LAST alternative, so every date with a year reads exactly as
     * before. Never a dot as the separator ("12.50" is an amount), never inside a longer number or followed by a year
     * ("05-Jun-2026", "05-Jun 2026" and "28/12/2026" are not year-less). The year comes from the day the message arrived
     * ([yearlessDate]).
     */
    internal const val DAYMONTH =
        """(?<![\d.,/-])(?:\d{1,2}$ORDINAL[-/ ]?$MONTH_EN|$MONTH_EN\s+\d{1,2}$ORDINAL\b|\d{1,2}[-/]\d{1,2}\b)(?![-/.]?\d)(?!,?\s*\d{4}\b)"""
    internal const val WEEKDAY = """(?:(?:Mon|Tue|Wed|Thu|Fri|Sat|Sun)[a-z]*,?\s+)?"""
    internal const val TIME = """\d{1,2}:\d{2}(?::\d{2})?(?:\s*[AP]\.?M\b)?"""
    private const val WORDDATE =
        """[A-Za-z]{3,9}\.?\s+\d{1,2},?\s+\d{4}|\d{1,2}\.?\s+(?:de\s+)?$MON,?\s+(?:de\s+)?\d{4}|\d{1,2}[/-][A-Za-z]{3,9}[/-]\d{2,4}|\d{1,2}[A-Za-z]{3}\d{2,4}"""
    /**
     * An amount as banks around the world write it (the value is worked out by [parseAmount]):
     * 1,234.56 · 12,34,567.89 (India) · 1.234,56 (Europe) · 1'234.50 (Switzerland) · 1 234,56 (France, Poland) ·
     * 12.500 (Kuwait, 3 decimals) · 4300 · 90.90 · 45,00 · .07
     */
    internal const val AMT =
        """(?:\d{1,3}(?:,\d{2,3})*,\d{3}(?:\.\d{1,3})?""" +          // 1,234 / 1,234.56 / 12,34,567.89
            """|\d{1,3}(?:\.\d{3})+(?:,\d{1,3})?""" +                  // 1.234 / 1.234,56 / 12.500 (KWD)
            """|\d{1,3}(?:'\d{3})+(?:\.\d{1,2})?""" +                  // 1'234.50
            """|\d{1,3}(?:[\u00A0\u202F]\d{3})+(?:,\d{1,2})?""" +      // 1 234,56 with a non-breaking space
            """|\d{1,3}(?: \d{3})+,\d{2}""" +                           // 1 234,56 with a plain space (needs the decimals)
            """|\d+(?:\.\d{1,4}|,\d{1,3})?""" +                        // 4300 / 90.90 / 45,00 / 12.500
            """|\.\d+)"""
    /** Balances and statement totals can be negative (credit balance): AED -61.38 */
    private const val SAMT = """(?:-\s?)?$AMT"""

    private val tokens = linkedMapOf(
        "{CUR}" to "(?<currency>[A-Z]{3}|Dhs?)",
        "{ANYCUR}" to "[A-Z]{3}",
        "{AMOUNT}" to "(?<amount>$AMT)",
        "{AVAIL}" to "(?<avail>$SAMT)",
        "{TOTAL}" to "(?<total>$SAMT)",
        "{MIN}" to "(?<min>$AMT)",
        "{CARDTYPE}" to "(?<cardtype>Credit|Debit)",
        // 3.0: also bullets, middle dots, a dash, two or more dots or a bracket before the digits ("•• 1234", "..1234", "(1234)").
        "{CARD}" to """(?:[X*•·\d]+\s*|\.{2,}\s*|-|\()?(?<card>\d{4})\b\)?""",
        "{TO}" to """(?:[X*\d]+\s*)?(?<to>\d{4})\b""",
        "{MERCHANT}" to "(?<merchant>.+?)",
        "{CITY}" to """(?:,\s*[^.,]+?)?""",
        "{DATETIME}" to "(?<date>$WEEKDAY(?:$NUMDATE|$WORDDATE_T)(?:,?\\s+$TIME)?)",
        "{DUE}" to "(?<due>$NUMDATE|$WORDDATE|$DAYMONTH)",
        "{STMTDATE}" to "(?<stmtdate>$NUMDATE|$WORDDATE|$DAYMONTH)",
    )

    /**
     * 2.8 tokens, only for rules from the `ext` section of the rules file (never built-in or legacy pack rules, so nothing
     * already read can change): {CUR} also takes the abbreviations and symbols the currency layer knows (Rs., SR, KD, $, ₹ …,
     * optional trailing dot; lever curAbbrev), and {ACCT} is an account number as banks print it (see [accountKey]).
     */
    private val extCur: String by lazy { "(?<currency>[A-Z]{3}|Dhs?|$currencyWordAlternation|$currencySymbolAlternation)\\.?" }
    private const val ACCT = """(?<acct>[0-9Xx*](?:[0-9Xx*]|[- ](?=[0-9Xx*])){1,29})(?![0-9A-Za-z*])"""

    /** [ext]: compile with the 2.8 tokens ({ACCT}; {CUR} abbreviations when [curAbbrev]). */
    fun compile(pattern: String, ext: Boolean = false, curAbbrev: Boolean = true): Regex {
        var p = pattern
        if (ext) {
            if (curAbbrev) p = p.replace("{CUR}", extCur)
            p = p.replace("{ACCT}", ACCT)
        }
        tokens.forEach { (k, v) -> p = p.replace(k, v) }
        return Regex(p, RegexOption.IGNORE_CASE)
    }

    /**
     * The card/account key for an account number as printed ("123-456789XXXX-01", "XXXX1234", "1234"): separators removed,
     * `*` becomes X; at least 2 digits are required (else null). The key is the last 4 characters when they are all digits;
     * when the last 4 hold a mask (X), the key grows to the left until it holds 4 digits (at most 12 characters), so two
     * accounts that both end "XXXX-01" (e.g. "...456789XXXX-01" and "...987654XXXX-01") never merge silently.
     */
    fun accountKey(raw: String): String? {
        val n = raw.uppercase().replace('*', 'X').filter { it.isDigit() || it == 'X' }
        if (n.count { it.isDigit() } < 2) return null
        val last4 = n.takeLast(4)
        if (last4.length == 4 && last4.all { it.isDigit() }) return last4
        var digits = 0
        var i = n.length
        while (i > 0 && digits < 4 && n.length - i < 12) { i--; if (n[i].isDigit()) digits++ }
        return n.substring(i).trimStart('X').ifEmpty { null }
    }

    private class CompiledBank(val bank: Bank, val rules: List<Pair<Rule, Regex>>, val ignore: List<Pair<IgnoreRule, Regex>>)

    private val globalIgnore: List<Pair<IgnoreRule, Regex>> by lazy {
        BankRules.globalIgnore.map { it to Regex(it.pattern, RegexOption.IGNORE_CASE) }
    }

    private val compiled: List<CompiledBank> by lazy {
        BankRules.banks.map { b ->
            CompiledBank(
                bank = b,
                rules = b.rules.map { it to compile(it.pattern) },
                ignore = b.ignore.map { it to Regex(it.pattern, RegexOption.IGNORE_CASE) } + globalIgnore,
            )
        }
    }

    /** Rules from the signed rules file, by lower-case bank name. They only ever run after the bank's built-in rules. */
    @kotlin.concurrent.Volatile
    private var packRules: Map<String, List<Pair<Rule, Regex>>> = emptyMap()

    /** Replaces the rules from the signed rules file (see RulesPack). A rule that fails to compile is dropped. [ext] rules follow the legacy ones. */
    internal fun setPackRules(byBank: Map<String, List<Rule>>, ext: Map<String, List<Rule>> = emptyMap(), curAbbrev: Boolean = false) {
        val legacy = byBank.mapValues { (_, rs) -> rs.mapNotNull { r -> runCatching { r to compile(r.pattern) }.getOrNull() } }
        val extra = ext.mapValues { (_, rs) -> rs.mapNotNull { r -> runCatching { r to compile(r.pattern, ext = true, curAbbrev = curAbbrev) }.getOrNull() } }
        packRules = (legacy.keys + extra.keys).associateWith { k -> legacy[k].orEmpty() + extra[k].orEmpty() }
    }

    /** A rule from the signed rules file by its id ("pack:<id>"), so the app can pair messages a pack rule declares (2.8 spec 7.1). */
    fun packRuleById(id: String?): Rule? =
        id?.takeIf { it.startsWith("pack:") }?.let { rid -> packRules.values.asSequence().flatten().map { it.first }.firstOrNull { it.id == rid } }

    /** Ids of every pack rule in a pair group. */
    fun packRuleIdsInGroup(group: String): List<String> =
        packRules.values.asSequence().flatten().map { it.first }.filter { it.pairGroup == group }.map { it.id }.toList()

    /**
     * 2.8 `directionFromBalance` (spec 14): the app's last known balance of an account before a time, as (balance in minor units,
     * when it was known). Set by the app from its stored readings; null (no provider, no balance) means "cannot prove".
     */
    /**
     * Set by an app that holds `needsTwin` readings until their twin message is there (Android 2.8 Repository). Until then
     * such rules are skipped, so an app without that logic (the iPhone build) can never count one on its own.
     */
    @kotlin.concurrent.Volatile
    var holdsTwins: Boolean = false

    @kotlin.concurrent.Volatile
    var lastBalance: ((bank: String, last4: String?, currency: String, before: Long) -> Pair<Long, Long>?)? = null

    private const val DAY_MS = 86_400_000L

    /**
     * The direction of a message whose wording does not say it, proven from the balance: exactly one of "earlier - amount =
     * now" and "earlier + amount = now" holds (to 0.01), the earlier balance is at most 30 days old and in the same currency.
     * Null when it cannot be proven (no balance, both fit, neither fits: a missed message in between). Never a guess.
     */
    fun directionFromBalance(earlierMinor: Long, earlierAt: Long, amountMinor: Long, balanceMinor: Long, at: Long): Boolean? {
        if (at - earlierAt > 30 * DAY_MS || earlierAt > at) return null
        val out = kotlin.math.abs(earlierMinor - amountMinor - balanceMinor) <= 1
        val inn = kotlin.math.abs(earlierMinor + amountMinor - balanceMinor) <= 1
        return if (out == inn) null else out
    }

    private fun decideDirection(rule: Rule, t: ParsedTransaction): ParsedTransaction {
        val bal = t.availableLimit ?: error("${DIRECTION_MARK}no balance")
        val prev = lastBalance?.invoke(t.bank, t.cardLast4, t.currency, t.timestamp) ?: error("${DIRECTION_MARK}no earlier balance")
        val out = directionFromBalance(prev.first, prev.second, t.amount.toMinor(), bal.toMinor(), t.timestamp) ?: error("${DIRECTION_MARK}not proven")
        val outTypes = setOf(TxnType.PURCHASE, TxnType.TRANSFER_OUT, TxnType.PAYMENT)
        val type = if (out) (if (rule.type in outTypes) rule.type else TxnType.TRANSFER_OUT) else (if (rule.type !in outTypes) rule.type else TxnType.TRANSFER_IN)
        return t.copy(type = type, inferred = DIRECTION_FROM_BALANCE_INFERRED)
    }

    private const val DIRECTION_MARK = "direction:"

    /** [Txn.inferred] value of a direction proven from the balance (the row is marked Check this). */
    const val DIRECTION_FROM_BALANCE_INFERRED = "direction-from-balance"

    /** `ext.wordingBanks` (lever wordingBanks): a wording that names its bank, for senders with no bank of their own. */
    @kotlin.concurrent.Volatile
    private var wordingBanks: List<Pair<String, Regex>> = emptyList()

    internal fun setWordingBanks(list: List<RulesPack.WordingBank>) {
        wordingBanks = list.mapNotNull { w -> runCatching { w.bank to Regex(w.pattern, RegexOption.IGNORE_CASE) }.getOrNull() }
    }

    /** Lever wordingBanks: reading a sender with no bank of its own by a known bank's wording (section 2 of the 2.8 spec). Off = 2.7. */
    @kotlin.concurrent.Volatile
    private var wordingLever: Boolean = false

    internal fun setWordingLever(on: Boolean) { wordingLever = on }

    /** `ext.learnedExempt` (lever learnedExempt): wordings a user's "not a transaction" mark must not hide ([learnedExempt]). */
    @kotlin.concurrent.Volatile
    private var learnedExemptRe: List<Regex> = emptyList()

    internal fun setLearnedExempt(list: List<String>) {
        learnedExemptRe = list.mapNotNull { runCatching { Regex(it, RegexOption.IGNORE_CASE) }.getOrNull() }
    }

    /** True when the rules file says [body] must not be hidden by a "not a transaction" mark the user made on a similar message. */
    fun learnedExempt(body: String): Boolean { val t = normalizeBody(body); return learnedExemptRe.any { it.containsMatchIn(t) } }

    /** Lower-case names of banks the rules file calls aggregators (wallets): their notification may be the same money as a bank's SMS. */
    @kotlin.concurrent.Volatile
    var aggregatorBanks: Set<String> = emptySet()
        private set

    internal fun setAggregatorBanks(names: Set<String>) { aggregatorBanks = names }

    /**
     * Set by the app: true when [bank] has a card/account ending [last4] already stored. Lets the wording attribution choose
     * between banks that read a message the same way (never used to change a reading).
     */
    @kotlin.concurrent.Volatile
    var knownCard: ((bank: String, last4: String) -> Boolean)? = null

    /** Ignore rules from the signed rules file ("this kind of message is not a transaction"). Checked after the bank's own ignore rules. */
    @kotlin.concurrent.Volatile
    private var packIgnore: List<Pair<IgnoreRule, Regex>> = emptyList()

    internal fun setPackIgnore(rules: List<IgnoreRule>) {
        packIgnore = rules.mapNotNull { r -> runCatching { r to Regex(r.pattern, RegexOption.IGNORE_CASE) }.getOrNull() }
        packUnless = rules.mapNotNull { r -> r.unless?.let { u -> runCatching { r to Regex(u, RegexOption.IGNORE_CASE) }.getOrNull() } }.toMap()
    }

    @kotlin.concurrent.Volatile
    private var packUnless: Map<IgnoreRule, Regex> = emptyMap()

    /** The first pack ignore that hides [text] for [bank]: a scoped one only for its own bank; one with "unless" yields when that matches. */
    private fun packIgnoreFor(bank: String, text: String): IgnoreRule? {
        val b = bank.trim().lowercase()
        return packIgnore.firstOrNull { (r, re) ->
            (r.bank == null || r.bank == b) && re.containsMatchIn(text) &&
                !(r.unless != null && packUnless[r]?.containsMatchIn(text) == true)
        }?.first
    }

    /** Ids of built-in reading rules switched off by the signed rules file. */
    @kotlin.concurrent.Volatile
    private var disabledRules: Set<String> = emptySet()

    internal fun setDisabledRules(ids: Set<String>) { disabledRules = ids }

    /** Labels of built-in ignore rules switched off by the signed rules file. */
    @kotlin.concurrent.Volatile
    private var disabledIgnore: Set<String> = emptySet()

    internal fun setDisabledIgnore(labels: Set<String>) { disabledIgnore = labels }

    /** How many rules from the rules file are active. */
    fun packRuleCount(): Int = packRules.values.sumOf { it.size }

    private val otpRegex by lazy { Regex(BankRules.otpPreCheck.pattern, RegexOption.IGNORE_CASE) }
    private val otpCodeRegex by lazy { Regex(BankRules.otpCodePreCheck.pattern, RegexOption.IGNORE_CASE) }
    private val otpIntlRegex by lazy { Regex(BankRules.otpIntlPreCheck) }

    /** One-time code check on an already-normalized message (English, then other languages on the lower-cased text). */
    private fun otpIn(text: String): Boolean =
        (otpRegex.containsMatchIn(text) && !BankRules.isPurchaseWithCodeWarning(text)) || otpCodeRegex.containsMatchIn(text) || otpIntlRegex.containsMatchIn(text.lowercase())

    /** True when the message is a one-time code (never stored). */
    fun isOtp(body: String): Boolean = otpIn(normalizeBody(body))

    fun normalizeSender(s: String) = s.uppercase().filter { it.isLetterOrDigit() }

    /** Indian DLT sender IDs: operator/region prefix + 6-character header + optional type ("AX-HDFCBK-S", "VM-HDFCBK"). */
    private val dltSender = Regex("""^[A-Za-z]{2}-([A-Za-z0-9]{6})(?:-[SsPpTtGg])?$""")

    /**
     * The part of a sender ID that names the sender: "AX-HDFCBK-S", "VM-HDFCBK" and "JD-HDFCBK-T" are all "HDFCBK".
     * Other IDs are just normalized ("AD-FAB" -> "ADFAB").
     */
    fun senderKey(sender: String): String {
        val t = sender.trim()
        dltSender.matchEntire(t)?.let { return it.groupValues[1].uppercase() }
        return normalizeSender(t)
    }

    /** A short code (3 to 6 digits, e.g. "24273"): how banks in the US, Canada and the UK send alerts. Not a phone number. */
    fun isShortCode(sender: String): Boolean {
        val t = sender.trim()
        return t.length in 3..6 && t.all { it in '0'..'9' }
    }

    /**
     * Senders the user added in the app: normalized sender ID -> bank name. A name that matches a built-in bank
     * uses that bank's rules; any other name is read by the smart reader only.
     */
    @kotlin.concurrent.Volatile
    private var custom: Map<String, CompiledBank> = emptyMap()

    /** Senders from the signed rules file (bank name -> sender IDs). Checked after your own senders and the built-ins. */
    @kotlin.concurrent.Volatile
    private var packSenders: List<Pair<CompiledBank, List<String>>> = emptyList()

    internal fun setPackSenders(byBank: Map<String, List<String>>) {
        packSenders = byBank.map { (name, ids) ->
            val known = compiled.firstOrNull { it.bank.name.equals(name, ignoreCase = true) }
            (known ?: CompiledBank(Bank(name, ids, emptyList()), emptyList(), globalIgnore)) to ids
        }
    }

    /** Every sender ID the signed rules file currently tracks (normalised). */
    fun trackedIds(): Set<String> = packSenders.flatMap { it.second }.map { normalizeSender(it) }.toSet()

    /** Every sender ID (built in, from the signed rules file, or added by you) of the bank called [bankName]. */
    fun senderIdsOfBank(bankName: String): Set<String> {
        val n = bankName.trim()
        val out = LinkedHashSet<String>()
        compiled.filter { it.bank.name.equals(n, ignoreCase = true) }.forEach { out += it.bank.senderIds }
        packSenders.filter { it.first.bank.name.equals(n, ignoreCase = true) }.forEach { out += it.second }
        custom.values.filter { it.bank.name.equals(n, ignoreCase = true) }.forEach { out += it.bank.senderIds }
        return out
    }

    /** True when the signed rules file tracks [sender]. */
    fun isPackSender(sender: String?): Boolean =
        !sender.isNullOrBlank() && packSenders.any { (_, ids) -> ids.any { senderMatches(sender, it) } }

    /** Banks you chose not to track (by bank name). Their messages are treated like any other sender's. */
    @kotlin.concurrent.Volatile
    private var excluded: Set<String> = emptySet()

    fun setExcludedBanks(bankNames: Set<String>) {
        excluded = bankNames.map { it.trim().lowercase() }.filter { it.isNotEmpty() }.toSet()
    }

    fun isExcluded(bankName: String): Boolean = bankName.trim().lowercase() in excluded

    /**
     * Your home currency (ISO code): amounts are shown and totalled in it, and shared symbols ("\$", "Rs", "kr", "¥")
     * mean it when it's one of theirs. Set by the apps from the phone's region (changeable in settings).
     */
    @kotlin.concurrent.Volatile
    var homeCurrency: String = BankRules.BASE_CURRENCY
        private set

    fun setHomeCurrency(code: String) {
        val c = code.trim().uppercase()
        homeCurrency = if (Currencies.isCode(c)) c else BankRules.BASE_CURRENCY
    }

    fun setCustomSenders(senderToBank: Map<String, String>) {
        custom = senderToBank.entries.associate { (sender, bankName) ->
            val known = compiled.firstOrNull { it.bank.name.equals(bankName, ignoreCase = true) }
            senderKey(sender) to (known ?: CompiledBank(Bank(bankName, listOf(sender), emptyList()), emptyList(), globalIgnore))
        }
    }

    /** Operator prefixes some phones show before a sender ID, e.g. "AD-FAB". */
    private val prefixes = setOf("AD", "AE", "UAE")

    /**
     * Sender ID match, ignoring case, spaces and dashes. Longer IDs may carry a short prefix ("AD-ADCBAlert");
     * short IDs (3 letters or fewer, like "FAB" or "DIB") only match exactly or with a known operator prefix.
     */
    fun senderMatches(sender: String, id: String): Boolean {
        val n = normalizeSender(id)
        if (n.isEmpty()) return false
        if (senderKey(sender) == n) return true
        val s = normalizeSender(sender)
        if (s == n) return true
        if (!s.endsWith(n)) return false
        val prefix = s.dropLast(n.length)
        return if (n.length >= 4) prefix.length <= 3 else prefix in prefixes
    }

    /** Returns the bank for an SMS sender ID, or null if it isn't a bank the app knows or you added. */
    fun bankFor(sender: String?): Bank? = compiledBankFor(sender)?.bank

    /** Like [bankFor] but also returns banks you chose not to track (to list them with a tick box). */
    fun anyBankFor(sender: String?): Bank? = compiledBankFor(sender, includeExcluded = true)?.bank

    /** True for built-in bank senders (not ones you added). */
    fun isBuiltInSender(sender: String?): Boolean =
        !sender.isNullOrBlank() && compiled.any { cb -> cb.bank.senderIds.any { senderMatches(sender, it) } }

    private fun compiledBankFor(sender: String?, includeExcluded: Boolean = false): CompiledBank? {
        if (sender.isNullOrBlank()) return null
        val cb = custom[senderKey(sender)] ?: custom[normalizeSender(sender)]
            ?: compiled.firstOrNull { c -> c.bank.senderIds.any { id -> senderMatches(sender, id) } }
            ?: packSenders.firstOrNull { (_, ids) -> ids.any { id -> senderMatches(sender, id) } }?.first
            ?: return null
        return if (!includeExcluded && isExcluded(cb.bank.name)) null else cb
    }

    /** Line breaks become single spaces; runs of spaces inside a line are kept (they separate merchant and city). */
    fun normalizeBody(body: String): String =
        westernDigits(body).replace('\u00A0', ' ').replace(Regex("""[ \t]*\r?\n[ \t]*"""), " ").trim()

    /** Arabic-Indic (٠-٩) and Persian/Urdu (۰-۹) digits become 0-9; the Arabic decimal and thousands marks become "." and ",". */
    internal fun westernDigits(s: String): String {
        if (s.none { it in '\u0660'..'\u066C' || it in '\u06F0'..'\u06F9' }) return s
        return buildString(s.length) {
            for (c in s) append(
                when (c) {
                    in '\u0660'..'\u0669' -> '0' + (c - '\u0660')
                    in '\u06F0'..'\u06F9' -> '0' + (c - '\u06F0')
                    '\u066B' -> '.'
                    '\u066C' -> ','
                    else -> c
                },
            )
        }
    }

    /**
     * Every way of writing a currency the app understands (Currencies.kt): ISO codes, letter abbreviations and symbols.
     * Codes must be upper case (so words like "try 2 times" aren't Turkish lira); the dirham and rupee spellings match
     * in any case.
     */
    internal val currencyAlternation: String by lazy { "$currencyWordAlternation|$currencySymbolAlternation" }

    /** Codes and letter abbreviations (AED, USD, SR, KD, Rs, Dhs…): matched as whole words. */
    internal val currencyWordAlternation: String by lazy {
        val letters = Currencies.symbols.filter { t -> t.all { it in 'A'..'Z' || it in 'a'..'z' || it == '.' } }
        (Currencies.rateToAed.keys + letters).sortedByDescending { it.length }.joinToString("|") { esc(it) } + "|(?i:dirhams?|dhs?|rs)"
    }

    /** Symbols ($, €, £, ₹, US$, zł, د.إ …): not letters, so no word boundaries around them. */
    internal val currencySymbolAlternation: String by lazy {
        Currencies.symbols.filterNot { t -> t.all { it in 'A'..'Z' || it in 'a'..'z' || it == '.' } }
            .sortedByDescending { it.length }.joinToString("|") { esc(it) }
    }

    private fun esc(t: String): String = buildString { for (c in t) { if (c in "\\^$.|?*+()[]{}") append('\\'); append(c) } }

    /** "Contains an amount": a known currency next to a number (card masks like XXX3538 don't count). */
    private val looksFinancial by lazy {
        val w = currencyWordAlternation
        val sy = currencySymbolAlternation
        Regex("""(?:\b(?:$w)|(?:$sy))\s?\.?\s?\d|\d\s?(?:(?:$w)\b|(?:$sy))""")
    }

    fun looksFinancial(text: String): Boolean = looksFinancial.containsMatchIn(text)

    /** Reason text for a message kept in Needs review because its currency is not on the app's list (2.9.1, item 11). */
    const val CURRENCY_NOT_RECOGNISED = "Currency not recognised"

    private fun unknownCurrencyFailed(bank: String, code: String) =
        ParseResult.Failed(bank, "$CURRENCY_NOT_RECOGNISED ($code)", Stage.UNKNOWN_CURRENCY, null, unknownCurrency = code)

    /** Capital words that stand next to numbers in bank messages and are not currencies (never reported as an unknown code). */
    private val notCurrencyWords = setOf(
        "REF", "UPI", "ATM", "POS", "PIN", "OTP", "TXN", "TRN", "TRX", "RRN", "UTR", "MID", "TID", "SMS", "CVV", "EMI", "VAT", "TAX",
        "ACC", "ACT", "CIF", "PAN", "KYC", "CRN", "CHQ", "BAL", "AMT", "AVL", "LMT", "LIM", "DUE", "MIN", "MAX", "QTY", "NOS", "PCS",
        "FOR", "THE", "AND", "YOU", "ARE", "WAS", "HAS", "NOW", "NEW", "GET", "OFF", "TOP", "ANY", "ALL", "OUR", "DAY", "APP", "WEB",
        "WWW", "NET", "PLC", "LLC", "LTD", "INC", "EXT", "TEL", "FAX", "MOB", "IVR", "VIA", "PER", "NOT", "CAN", "MAY", "OUT", "TRY",
        "JAN", "FEB", "MAR", "APR", "JUN", "JUL", "AUG", "SEP", "OCT", "NOV", "DEC", "MON", "TUE", "WED", "THU", "FRI", "SAT", "SUN",
        "GMT", "UTC", "GST", "IST", "PST", "EST", "KM", "KMS", "SQM", "KGS", "LTR", "MBS", "GBS", "PTS", "PNT", "NUM", "SEQ", "SRN",
    )
    /** A money verb: needed before a plain whole number ("XYZ 500") counts as an amount; "XYZ 500.00" and "XYZ 1,500" need none. */
    private val moneyVerb = Regex(
        """\b(?:debited|credited|spent|purchase[ds]?|withdrawn|withdrawal|paid|payment|transferr?ed|transfer|deducted|refund(?:ed)?|charged|received|sent|amount|amt)\b""",
        RegexOption.IGNORE_CASE,
    )
    private const val AMT_SHAPED = """\d{1,3}(?:,\d{3})+(?:\.\d{1,3})?|\d+[.,]\d{2,3}"""
    private val codeThenAmount = Regex("""(?<![A-Za-z])([A-Z]{3})\.?\s?($AMT_SHAPED|\d{1,9})(?![.,]?\d)""")
    private val amountThenCode = Regex("""(?<![\d.,])($AMT_SHAPED|\d{1,9})\s?([A-Z]{3})(?![A-Za-z])""")
    /** Currency signs (Unicode block "Currency Symbols" and the older signs) that the currency list does not name. */
    private val signThenAmount = Regex("""([₠-⃏¢-¥֏؋৲৳૱௹฿៛﷼])\s?\d|\d\s?([₠-⃏¢-¥֏؋৲৳૱௹฿៛﷼])""")

    /**
     * 2.9.1 (item 11): the first currency code or sign written next to an amount that is NOT on the app's currency list, or null.
     * A code is three capital letters (not a known code, not a mask like XXX, not a common capital word such as REF or UPI) next to
     * an amount with decimals or thousands ("XYZ 1,234.50", "99.00 XYZ"), or next to a whole number when the message has a money
     * verb ("XYZ 500 debited"). A sign is any currency sign the list does not know, reported as its code point ("U+20BD").
     */
    fun unknownCurrencyIn(text: String): String? {
        fun codeOk(c: String) = !Currencies.isCode(c) && c !in notCurrencyWords && !c.contains("XX") && Currencies.codeFor(c, homeCurrency) == null
        fun amountOk(a: String) = a.contains('.') || a.contains(',') || moneyVerb.containsMatchIn(text)
        val hits = mutableListOf<Pair<Int, String>>()
        codeThenAmount.findAll(text).firstOrNull { codeOk(it.groupValues[1]) && amountOk(it.groupValues[2]) }?.let { hits += it.range.first to it.groupValues[1] }
        amountThenCode.findAll(text).firstOrNull { codeOk(it.groupValues[2]) && amountOk(it.groupValues[1]) }?.let { hits += it.range.first to it.groupValues[2] }
        signThenAmount.findAll(text).firstOrNull { m ->
            val sign = m.groupValues[1].ifEmpty { m.groupValues[2] }
            Currencies.codeFor(sign, homeCurrency) == null
        }?.let { m ->
            val sign = m.groupValues[1].ifEmpty { m.groupValues[2] }
            hits += m.range.first to "U+" + sign[0].code.toString(16).uppercase().padStart(4, '0')
        }
        return hits.minByOrNull { it.first }?.second
    }

    /** The ISO code for a currency as written ("Dhs" → AED, "US$" → USD, "\$" → your dollar or USD); unknown ones upper-cased. */
    fun normalizeCurrency(raw: String?): String {
        val c = raw?.trim().orEmpty()
        if (c.isEmpty() || c.uppercase() in BankRules.aedAliases) return BankRules.BASE_CURRENCY
        return Currencies.codeFor(c, homeCurrency) ?: c.uppercase()
    }

    fun parse(sender: String?, body: String, receivedAt: Long, zone: Int = zoneAt(receivedAt)): ParseResult {
        val cb = compiledBankFor(sender) ?: return ParseResult.NotBank
        // A sender you added by hand (not built in, not tracked by the signed rules file).
        val addedByUser = !sender.isNullOrBlank() && !isBuiltInSender(sender) && !isPackSender(sender)
        return parseWith(cb, body, receivedAt, zone, addedByUser)
    }

    /**
     * Reads a message as coming from [bankName] (when the sender isn't known, e.g. pasted text). A built-in bank uses
     * its rules; any other name is read by the smart reader only.
     */
    fun parseAsBank(bankName: String, body: String, receivedAt: Long, zone: Int = zoneAt(receivedAt)): ParseResult {
        val cb = compiled.firstOrNull { it.bank.name.equals(bankName, ignoreCase = true) }
            ?: CompiledBank(Bank(bankName, emptyList(), emptyList()), emptyList(), globalIgnore)
        return parseWith(cb, body, receivedAt, zone)
    }

    private fun parseWith(cb: CompiledBank, body: String, receivedAt: Long, zone: Int, addedByUser: Boolean = false): ParseResult {
        val text = normalizeBody(body)
        if (otpIn(text)) {
            return ParseResult.Ignored(cb.bank.name, BankRules.otpPreCheck.label, store = false)
        }
        val errors = mutableListOf<String>()

        readByRules(cb, text, receivedAt, zone, errors)?.let { return it }

        // A message like one you fixed by hand and asked the app to learn ("apply to similar messages"). 2.8: a wording the rules file
        // exempts (`ext.learnedExempt`) is never hidden by a "not a transaction" mark made on a similar message; the mark itself stays.
        LearnedFormats.read(cb.bank.name, text, receivedAt)?.let { r ->
            if (!(r is ParseResult.Ignored && learnedExemptRe.any { it.containsMatchIn(text) })) return r
        }

        // 2.8 (lever wordingBanks): a sender with no bank of its own (a chat added by hand, a sender name the app does not know) whose
        // wording is a known bank's. Reports showed hundreds of Emirates Islamic card payments stuck as "Other" this way.
        if (wordingLever && !hasOwnBank(cb.bank.name) && Masker.looksLikeBankMessage(text)) {
            attributeByWording(text, receivedAt, zone)?.let { return it }
        }

        val done = BankRules.completedAction.containsMatchIn(text)
        cb.ignore.firstOrNull {
            if (it.first.label in disabledIgnore) return@firstOrNull false
            if (it.first.label == BankRules.otpPreCheck.label && BankRules.isPurchaseWithCodeWarning(text)) return@firstOrNull false
            val hit = it.second.find(text)
            // A bank promotion tacked on AFTER a finished card event ("... Avl Bal AED 500. Learn more www... T&C apply") must not hide the
            // purchase; the advert rule only counts when the message has not already reported a transaction before the promotion.
            hit != null && !(done && it.first.label in BankRules.SOFT_IGNORE_LABELS) &&
                !(it.first.label == "Advert" && (BankRules.finishedCardEvent.containsMatchIn(text.substring(0, hit.range.first)) || BankRules.creditedToAccount.containsMatchIn(text)))
        }?.let {
            return ParseResult.Ignored(cb.bank.name, it.first.label, it.first.store)
        }
        packIgnoreFor(cb.bank.name, text)?.let { return ParseResult.Ignored(cb.bank.name, it.label, it.store, fromPack = true, repair = it.repair) }
        // 2.9.1 (item 11): an amount next to a currency code or sign the app does not know is never hidden: it stays in Needs
        // review with the missing piece named, and the code (public: 3 letters, or the sign's code point) goes in the report.
        val unknownCur = unknownCurrencyIn(text)
        if (!looksFinancial.containsMatchIn(text)) {
            if (unknownCur != null) return unknownCurrencyFailed(cb.bank.name, unknownCur)
            return ParseResult.Ignored(cb.bank.name, "Informational (no amount)")
        }
        // No bank rule: let the smart reader try, by the message's wording.
        runCatching { SmartParser.read(cb.bank.name, text, receivedAt, zone) }.getOrNull()?.let {
            // The smart reader saw only the known-currency amounts (a balance, say) and would hide the message: not with an unknown code in it.
            if (it is ParseResult.Ignored && unknownCur != null) return unknownCurrencyFailed(cb.bank.name, unknownCur)
            return it
        }
        // Still nothing: a statement / payment-due notice worded unlike any rule. The role reader labels each amount and date
        // by the words around it; it answers only when it is confident of both the statement amount and the due date.
        runCatching { com.uaefinancial.tracker.intel.RoleReader.readStatement(cb.bank.name, text, zone) }.getOrNull()?.let { return it }
        // A sender you added by hand: a promotion or notice that is clearly not money is hidden (and reported as hidden:*
        // so a wrongly hidden real transaction can be found and fixed). Anything with a money verb stays in Needs review.
        if (addedByUser && CandidateScreen.clearlyNotMoney(text)) return ParseResult.Ignored(cb.bank.name, CandidateScreen.HIDDEN_NOTICE, store = true)
        val probe = runCatching { SmartParser.probe(text) }.getOrNull()
        val sanity = errors.any { it.contains(SANITY_MARK) }
        val stage = when {
            errors.any { it.contains(DIRECTION_MARK) } -> Stage.NO_DIRECTION
            sanity -> Stage.SANITY
            else -> probe?.stage ?: Stage.UNKNOWN
        }
        if (errors.isNotEmpty()) return ParseResult.Failed(cb.bank.name, "A rule matched but its values were invalid: " + errors.joinToString("; ").take(300), stage, probe?.letters)
        return ParseResult.Failed(cb.bank.name, "Couldn't read this message automatically", stage, probe?.letters)
    }

    private const val SANITY_MARK = "sanity:"

    /** The bank's built-in rules, then its rules from the signed rules file (legacy, then ext). */
    private fun readByRules(cb: CompiledBank, text: String, receivedAt: Long, zone: Int, errors: MutableList<String>): ParseResult? {
        for ((rule, regex) in cb.rules) {
            if (rule.id in disabledRules) continue
            val m = regex.find(text) ?: continue
            try {
                return when (rule.kind) {
                    RuleKind.TRANSACTION -> ParseResult.Transaction(buildTxn(cb.bank, rule, m, receivedAt, zone), rule.id)
                    RuleKind.STATEMENT -> ParseResult.Statement(buildStatement(cb.bank, rule, m, receivedAt, zone), rule.id)
                }
            } catch (e: Exception) {
                errors += "${rule.id}: ${e.message}"
            }
        }
        // Rules from the signed rules file, for this bank only, after its built-in rules.
        packRules[cb.bank.name.trim().lowercase()]?.let { extra ->
            for ((rule, regex) in extra) {
                // A rule that counts only with its twin message needs an app that holds it until then (Android 2.8).
                if (rule.needsTwin && !holdsTwins) continue
                val m = regex.find(text) ?: continue
                try {
                    return when (rule.kind) {
                        RuleKind.TRANSACTION -> {
                            var t = buildTxn(cb.bank, rule, m, receivedAt, zone)
                            // The wording names no direction: proven from the balance, or the message stays in Needs review.
                            // A matched rule that cannot prove it stops here on purpose (no other reader may guess the direction).
                            if (rule.fromExt && rule.directionFromBalance) {
                                t = runCatching { decideDirection(rule, t) }.getOrElse { e ->
                                    return ParseResult.Failed(cb.bank.name, "The direction could not be proven from the balance (${e.message?.removePrefix(DIRECTION_MARK)})", Stage.NO_DIRECTION, "ACK" + (if (t.availableLimit != null) "B" else ""))
                                }
                            }
                            if (rule.fromExt) sanityProblem(rule, m.value, t)?.let { error("$SANITY_MARK$it") }
                            ParseResult.Transaction(t, rule.id)
                        }
                        RuleKind.STATEMENT -> ParseResult.Statement(buildStatement(cb.bank, rule, m, receivedAt, zone), rule.id)
                    }
                } catch (e: Exception) {
                    errors += "${rule.id}: ${e.message}"
                }
            }
        }
        return null
    }

    /** True when [name] is a bank the app knows (built in, in the directory, or from the rules file). */
    private fun hasOwnBank(name: String): Boolean {
        val n = name.trim().lowercase()
        return compiled.any { it.bank.name.lowercase() == n } || packRules.containsKey(n) ||
            GlobalBanks.all().any { it.name.trim().lowercase() == n }
    }

    /**
     * Global post-read sanity check for rules from the `ext` section (and wording attribution): amount above zero and below
     * 100,000,000,000, a known currency, and a direction that agrees with the matched words. A failure leaves the message in
     * Needs review (stage SANITY) instead of reading it. Null when the reading passes.
     */
    internal fun sanityProblem(rule: Rule, matched: String, t: ParsedTransaction): String? {
        if (t.amount.signum() <= 0 || t.amount.abs() >= com.uaefinancial.tracker.core.Decimal("100000000000")) return "amount"
        if (!Currencies.isCode(t.currency)) return "currency"
        if (rule.direction != null) return null
        val (credit, debit) = SmartParser.directionWords(matched)
        if (credit && debit) return "credit and debit words"
        val out = t.type == TxnType.PURCHASE || t.type == TxnType.TRANSFER_OUT
        val inn = t.type == TxnType.REFUND || t.type == TxnType.TRANSFER_IN
        if (out && credit && !debit) return "direction"
        if (inn && debit && !credit) return "direction"
        return null
    }

    private class WordingRead(val bank: String, val result: ParseResult, val key: String)

    /**
     * Section 2 of the 2.8 spec. (a) The first `ext.wordingBanks` entry that matches names the bank: its built-in rules, its pack
     * rules, then its ignores. (b) Otherwise every built-in bank's rules and every bank's pack rules are tried: accepted only
     * when exactly one bank reads it (or all agree on amount, currency, direction and card and exactly one of them already has
     * that card in the app); two banks reading it differently leave it in Needs review (stage AMBIGUOUS_BANKS).
     * A reading is accepted only with amount, currency, direction and a card or account read.
     */
    private fun attributeByWording(text: String, receivedAt: Long, zone: Int): ParseResult? {
        for ((bankName, re) in wordingBanks) {
            if (!re.containsMatchIn(text)) continue
            val cb = compiled.firstOrNull { it.bank.name.equals(bankName, ignoreCase = true) }
                ?: CompiledBank(Bank(bankName, emptyList(), emptyList()), emptyList(), globalIgnore)
            val read = readStrict(cb, text, receivedAt, zone)
            if (read != null) return attributed(read.result, bankName, AttributedBy.WORDING_BANKS)
            // Its ignores (the bank's own, the global ones and the pack ones, scoped or not).
            cb.ignore.firstOrNull { it.first.label !in disabledIgnore && it.second.containsMatchIn(text) &&
                !(BankRules.completedAction.containsMatchIn(text) && it.first.label in BankRules.SOFT_IGNORE_LABELS) }
                ?.let { return ParseResult.Ignored(cb.bank.name, it.first.label, it.first.store) }
            packIgnoreFor(cb.bank.name, text)?.let { return ParseResult.Ignored(cb.bank.name, it.label, it.store, fromPack = true, repair = it.repair) }
            return null
        }
        val reads = mutableListOf<Pair<WordingRead, String>>()
        for (cb in compiled) readStrict(cb, text, receivedAt, zone, packToo = false)?.let { reads += it to AttributedBy.BUILTIN_WORDING }
        for ((bankKey, rules) in packRules) {
            if (rules.isEmpty()) continue
            val name = (compiled.firstOrNull { it.bank.name.lowercase() == bankKey }?.bank?.name
                ?: GlobalBanks.all().firstOrNull { it.name.trim().lowercase() == bankKey }?.name ?: bankKey)
            if (reads.any { it.first.bank.equals(name, ignoreCase = true) }) continue
            val cb = CompiledBank(Bank(name, emptyList(), emptyList()), emptyList(), globalIgnore)
            readStrict(cb, text, receivedAt, zone)?.let { reads += it to AttributedBy.PACK_WORDING }
        }
        if (reads.isEmpty()) return null
        val banks = reads.map { it.first.bank.lowercase() }.distinct()
        if (banks.size == 1) return attributed(reads[0].first.result, reads[0].first.bank, reads[0].second)
        val agree = reads.map { it.first.key }.distinct().size == 1
        if (agree) {
            val last4 = (reads[0].first.result as? ParseResult.Transaction)?.txn?.cardLast4 ?: (reads[0].first.result as? ParseResult.Statement)?.statement?.cardLast4
            val owners = if (last4 == null) emptyList() else reads.filter { knownCard?.invoke(it.first.bank, last4) == true }.distinctBy { it.first.bank.lowercase() }
            if (owners.size == 1) return attributed(owners[0].first.result, owners[0].first.bank, owners[0].second)
        }
        return ParseResult.Failed(reads[0].first.bank, "Read by more than one bank's wording; the app does not guess which: " + banks.joinToString(", "), Stage.AMBIGUOUS_BANKS, "ACDK")
    }

    private fun attributed(r: ParseResult, bank: String, by: String): ParseResult = when (r) {
        is ParseResult.Transaction -> r.copy(attributedBank = bank, attributedBy = by)
        is ParseResult.Statement -> r.copy(attributedBank = bank, attributedBy = by)
        else -> r
    }

    /** A rule reading of [text] as [cb]'s bank that meets the bar (amount, currency, direction, card or account), or null. */
    private fun readStrict(cb: CompiledBank, text: String, receivedAt: Long, zone: Int, packToo: Boolean = true): WordingRead? {
        val pack = if (packToo) packRules[cb.bank.name.trim().lowercase()].orEmpty() else emptyList()
        for ((rule, regex) in cb.rules.filter { it.first.id !in disabledRules } + pack) {
            // A rule whose direction or count depends on other messages is never used to name a bank by wording.
            if (rule.directionFromBalance || rule.needsTwin) continue
            val m = regex.find(text) ?: continue
            val currencyRead = m.g("currency") != null
            val cardRead = m.g("card") != null || m.g("acct") != null
            if (!currencyRead || !cardRead) continue
            val r = runCatching {
                when (rule.kind) {
                    RuleKind.TRANSACTION -> {
                        val t = buildTxn(cb.bank, rule, m, receivedAt, zone)
                        if (sanityProblem(rule, m.value, t) != null) null
                        else WordingRead(cb.bank.name, ParseResult.Transaction(t, rule.id), "T|${t.amount.toPlainString()}|${t.currency}|${t.type}|${t.cardLast4}")
                    }
                    RuleKind.STATEMENT -> {
                        val st = buildStatement(cb.bank, rule, m, receivedAt, zone)
                        WordingRead(cb.bank.name, ParseResult.Statement(st, rule.id), "S|${st.statementBalance.toPlainString()}|${st.currency}|${st.dueDate}|${st.cardLast4}")
                    }
                }
            }.getOrNull() ?: continue
            return r
        }
        return null
    }

    /** A captured field of a verified rule, with where it is in the normalized text: training labels for the role reader. */
    internal data class GoldSpan(val start: Int, val end: Int, val role: String)

    /**
     * The fields the bank's own verified rule captured in [body] ("AMOUNT", "AVAIL", "TOTAL", "MIN", "DUE", "STMTDATE", "DATE"),
     * with the normalized text they refer to; null when no built-in rule of that sender's bank matches. These labels do not
     * depend on the keyword reader, so they are an independent answer key.
     */
    internal fun goldSpans(sender: String, body: String): Pair<String, List<GoldSpan>>? {
        val cb = compiledBankFor(sender) ?: return null
        val text = normalizeBody(body)
        for ((_, regex) in cb.rules) {
            val m = regex.find(text) ?: continue
            val out = ArrayList<GoldSpan>()
            for ((group, role) in listOf("amount" to "AMOUNT", "avail" to "AVAIL", "total" to "TOTAL", "min" to "MIN", "due" to "DUE", "stmtdate" to "STMTDATE", "date" to "DATE")) {
                val r = try { m.groups[group]?.range } catch (_: IllegalArgumentException) { null } ?: continue
                out += GoldSpan(r.first, r.last + 1, role)
            }
            return text to out
        }
        return null
    }

    private fun MatchResult.g(name: String): String? =
        try { groups[name]?.value?.trim()?.takeIf { it.isNotEmpty() } } catch (_: IllegalArgumentException) { null }

    private fun buildTxn(bank: Bank, rule: Rule, m: MatchResult, receivedAt: Long, zone: Int): ParsedTransaction {
        val currency = normalizeCurrency(m.g("currency"))
        val amount = parseAmount(m.g("amount") ?: error("no amount"), currency)
        val toLast4 = m.g("to")
        val merchant = rule.fixedMerchant
            ?: m.g("merchant")?.let { cleanMerchant(it) }
            ?: toLast4?.let { transferLabel(it) }
            ?: error("no merchant")
        require(merchant.isNotBlank()) { "empty merchant" }
        val dateText = m.g("date")
        val ts = if (dateText != null) {
            val dt = parseDateTime(dateText) ?: error("bad date '$dateText'")
            if (dt.second) {
                dt.first.toEpochMillis(zone)
            } else {
                // Date only: keep the SMS arrival time if it's the same day, else noon.
                if (CalendarDate.fromEpochMillis(receivedAt, zone) == dt.first.toLocalDate()) receivedAt
                else dt.first.toLocalDate().atTime(12, 0).toEpochMillis(zone)
            }
        } else receivedAt
        val card = m.g("card") ?: m.g("acct")?.let { accountKey(it) ?: error("account number without enough digits") }
        return ParsedTransaction(
            bank = bank.name,
            cardLast4 = card,
            cardType = cardTypeOf(rule, m),
            merchant = merchant,
            amount = amount,
            currency = currency,
            type = rule.type,
            timestamp = ts,
            dateFromSms = dateText != null,
            availableLimit = m.g("avail")?.let { parseAmount(it, currency) },
            toLast4 = toLast4,
            accountNotNamed = card == null && rule.accountNotNamed,
            needsTwin = rule.needsTwin,
            twinWindowMinutes = rule.twinWindowMinutes,
            directionFromBalance = rule.directionFromBalance,
        )
    }

    /** Merchant text for a transfer to an account/card; the app later renames it if that is one of your cards. */
    fun transferLabel(last4: String) = "Transfer to ·$last4"

    private fun cardTypeOf(rule: Rule, m: MatchResult): CardType = when (m.g("cardtype")?.lowercase()) {
        "debit" -> CardType.DEBIT
        "credit" -> CardType.CREDIT
        else -> rule.cardType
    }

    private fun buildStatement(bank: Bank, rule: Rule, m: MatchResult, receivedAt: Long, zone: Int): ParsedStatement {
        if (rule.noDue) {
            // A notice with no due date: nothing is due. Stored with a zero balance and the day it arrived, so it leaves Needs review.
            return ParsedStatement(
                bank = bank.name,
                cardLast4 = m.g("card") ?: m.g("acct")?.let { accountKey(it) },
                cardType = cardTypeOf(rule, m),
                statementBalance = parseAmount("0"),
                minimumDue = null,
                currency = normalizeCurrency(m.g("currency")),
                dueDate = CalendarDate.fromEpochMillis(receivedAt, zone),
                statementDate = null,
            )
        }
        val dueText = m.g("due") ?: error("no due date")
        return ParsedStatement(
            bank = bank.name,
            cardLast4 = m.g("card") ?: m.g("acct")?.let { accountKey(it) },
            cardType = cardTypeOf(rule, m),
            statementBalance = parseAmount(m.g("total") ?: error("no total")),
            minimumDue = m.g("min")?.let { parseAmount(it) },
            currency = normalizeCurrency(m.g("currency")),
            dueDate = parseDateTime(dueText)?.first?.toLocalDate()
                ?: yearlessDate(dueText, receivedAt, zone, forward = true)
                ?: error("bad due date '$dueText'"),
            statementDate = m.g("stmtdate")?.let { parseDateTime(it)?.first?.toLocalDate() ?: yearlessDate(it, receivedAt, zone, forward = false) },
        )
    }

    /** How many days a due date may already have passed when the message arrives and still mean that date (a late or delayed message). */
    const val DUE_GRACE_DAYS = 15L
    /** How many days after arrival a statement date may lie (clock and time-zone slack); anything later belongs to last year. */
    const val STATEMENT_AHEAD_DAYS = 3L

    private val yearlessDayFirst = Regex("""^(\d{1,2})(?:st|nd|rd|th)?[-/ ]?([A-Za-z]{3,9})\.?$""", RegexOption.IGNORE_CASE)
    private val yearlessMonthFirst = Regex("""^([A-Za-z]{3,9})\.?\s+(\d{1,2})(?:st|nd|rd|th)?$""", RegexOption.IGNORE_CASE)
    private val yearlessNumeric = Regex("""^(\d{1,2})[-/](\d{1,2})$""")

    /**
     * 2.9.1 (item 26): the date of a day and month written without a year ([DAYMONTH]), the year taken from the arrival day.
     *
     * - [forward] (a due date, which looks ahead): the FIRST such day on or after (arrival − [DUE_GRACE_DAYS]). So a due date up to
     *   15 days past still means that date (a late message), anything that passed longer ago means next year: a 20 December
     *   message with "due 05-Jan" gives 5 January of the next year; a 3 January message with "due 28-Dec" gives 28 December of
     *   the year before (6 days past); a 3 January message with "due 10-Dec" gives 10 December of the same year (24 days past
     *   is too long ago, so it is the coming one).
     * - not [forward] (a statement date, which looks back): the LAST such day on or before (arrival + [STATEMENT_AHEAD_DAYS]):
     *   a 3 January message with "statement date 28-Dec" gives 28 December of the year before.
     *
     * Null (the message is not read and stays in Needs review) when the text is not a day and month, not a real date
     * (31-Feb; 29-Feb outside a leap year), or no such day lies within a year of the arrival day. Never guesses further.
     */
    internal fun yearlessDate(text: String, receivedAt: Long, zone: Int, forward: Boolean): CalendarDate? {
        val t = text.trim().trimEnd(',').replace(Regex("""\s+"""), " ")
        val (day, month) = yearlessDayFirst.matchEntire(t)?.let { m -> m.groupValues[1].toInt() to (monthIndexEn(m.groupValues[2]) ?: return null) }
            ?: yearlessMonthFirst.matchEntire(t)?.let { m -> m.groupValues[2].toInt() to (monthIndexEn(m.groupValues[1]) ?: return null) }
            ?: yearlessNumeric.matchEntire(t)?.let { m ->
                val a = m.groupValues[1].toInt()
                val b = m.groupValues[2].toInt()
                when {
                    a > 12 -> a to b
                    b > 12 -> b to a
                    monthFirstDates -> b to a
                    else -> a to b
                }
            }
            ?: return null
        if (month !in 1..12 || day !in 1..31) return null
        val arrival = CalendarDate.fromEpochMillis(receivedAt, zone)
        val candidates = (arrival.year - 1..arrival.year + 1).mapNotNull { y -> runCatching { CalendarDate.of(y, month, day) }.getOrNull() }
        return if (forward) {
            val from = arrival.minusDays(DUE_GRACE_DAYS)
            candidates.firstOrNull { !it.isBefore(from) }?.takeIf { it.toEpochDay() - from.toEpochDay() <= 366 }
        } else {
            val until = arrival.plusDays(STATEMENT_AHEAD_DAYS)
            candidates.lastOrNull { !it.isAfter(until) }?.takeIf { until.toEpochDay() - it.toEpochDay() <= 366 }
        }
    }

    /** English month names only (the year-less form accepts nothing else). */
    private fun monthIndexEn(name: String): Int? {
        val n = name.lowercase().trimEnd('.')
        val full = listOf("january", "february", "march", "april", "may", "june", "july", "august", "september", "october", "november", "december")
        val i = full.indexOfFirst { it == n || (n.length >= 3 && it.startsWith(n)) }
        return if (i >= 0) i + 1 else null
    }

    /**
     * The value of an amount written in any of the ways [AMT] accepts. The last separator followed by 1-2 digits is the
     * decimal point ("1.234,56", "45,00", "1,234.56"). A single separator followed by exactly 3 digits is a thousands
     * separator ("1,500", "1.500"), except in 3-decimal currencies ("KWD 12.500") or after a zero ("0.500").
     */
    /**
     * An amount you typed ("1,234.50", "1.234,50", "45,5", "-200"), read the way [currency] writes amounts
     * (your home currency by default). Null when it isn't an amount.
     */
    fun parseTyped(text: String, currency: String? = homeCurrency): Decimal? {
        var t = text.trim().replace(" ", "").replace("\u00A0", "")
        val negative = t.startsWith("-")
        t = t.removePrefix("-").removePrefix("+")
        if (t.isEmpty() || t.none { it.isDigit() } || !t.all { it.isDigit() || it == '.' || it == ',' || it == '\'' }) return null
        val v = runCatching { parseAmount(t, currency) }.getOrNull() ?: return null
        return if (negative) -v else v
    }

    fun parseAmount(s: String, currency: String? = null): Decimal {
        var t = s.replace(" ", "").replace("\u00A0", "").replace("\u202F", "").replace("'", "").trimEnd('.')
        val lastDot = t.lastIndexOf('.')
        val lastComma = t.lastIndexOf(',')
        val threeDecimals = currency?.uppercase() in Currencies.threeDecimals
        fun fraction(i: Int) = t.length - i - 1
        t = when {
            lastDot >= 0 && lastComma >= 0 ->
                if (lastComma > lastDot) t.replace(".", "").replace(',', '.') else t.replace(",", "")
            lastComma >= 0 -> {
                val single = t.count { it == ',' } == 1
                // Gulf banks write "KWD 1,250" for one thousand two hundred and fifty: a comma is never their decimal point.
                if (single && fraction(lastComma) in 1..2) t.replace(',', '.') else t.replace(",", "")
            }
            lastDot >= 0 -> {
                val single = t.count { it == '.' } == 1
                val thousands = !single || (fraction(lastDot) == 3 && !threeDecimals && !t.startsWith("0") && !t.startsWith("."))
                if (thousands) t.replace(".", "") else t
            }
            else -> t
        }
        return Decimal(t)
    }

    private val countrySuffix = Regex("""(?:\s+(?:ARE|AE|UAE))+$""", RegexOption.IGNORE_CASE)

    /** "LIVA INS B S C CLOSED    ABU DHABI    AE" -> "LIVA INS B S C CLOSED"; "... CAFE DUBAI ARE" -> "... CAFE DUBAI". */
    fun cleanMerchant(raw: String): String {
        val firstChunk = raw.trim().split(Regex("""\s{2,}""")).first()
        return firstChunk.replace(countrySuffix, "").trim().trimEnd(',', '.', '-').trim()
    }

    private val splitTime = Regex("""^(.*?)(?:,?\s+(\d{1,2}):(\d{2})(?::(\d{2}))?(?:\s*([AaPp])\.?[Mm]\.?)?)?$""")
    private val weekdayPrefix = Regex("""^(?:mon|tue|wed|thu|fri|sat|sun)[a-z]*,?\s+""", RegexOption.IGNORE_CASE)
    private val numericDate = Regex("""^(\d{1,2})[./-](\d{1,2})[./-](\d{2,4})$""")
    private val isoDate = Regex("""^(\d{4})-(\d{1,2})-(\d{1,2})$""")
    private val monthFirst = Regex("""^([A-Za-z]{3,9})\.?\s+(\d{1,2}),?\s+(\d{4})$""")
    private val dayFirst = Regex("""^(\d{1,2})\.?(?:\s+|[/-])(?:de\s+)?([A-Za-zÀ-ÿ]{3,10})\.?,?(?:\s+|[/-])(?:de\s+)?(\d{2,4})$""", RegexOption.IGNORE_CASE)
    private val compact = Regex("""^(\d{1,2})([A-Za-z]{3})(\d{2}|\d{4})$""") // 11Jun25, 07Jul2025
    /** Month name beginnings (longest match wins) in English, German, French, Spanish, Portuguese, Italian and Dutch. */
    private val monthNames: List<Pair<String, Int>> = listOf(
        "jan" to 1, "feb" to 2, "mar" to 3, "apr" to 4, "may" to 5, "jun" to 6, "jul" to 7, "aug" to 8, "sep" to 9, "oct" to 10, "nov" to 11, "dec" to 12,
        "mär" to 3, "mrz" to 3, "mai" to 5, "okt" to 10, "dez" to 12, // German
        "janv" to 1, "févr" to 2, "fevr" to 2, "fév" to 2, "avr" to 4, "juin" to 6, "juil" to 7, "août" to 8, "aout" to 8, "déc" to 12, // French
        "ene" to 1, "abr" to 4, "ago" to 8, "dic" to 12, "sept" to 9, // Spanish
        "fev" to 2, "set" to 9, "out" to 10, // Portuguese
        "gen" to 1, "mag" to 5, "giu" to 6, "lug" to 7, "ott" to 10, // Italian
        "mrt" to 3, "mei" to 5, // Dutch
    )

    private fun year(raw: String) = raw.toInt().let { if (it < 100) 2000 + it else it }

    /**
     * Day-first dates as used by UAE banks, with an optional time (24h or AM/PM) and weekday:
     * 13/09/2026 11:58:47 · 08-SEP-2026, 07:42:23 AM · Tuesday, 7 July 2026, 3:16 pm · May 25 2026 11:02AM · 25/Mar/2026 01:40.
     * Returns the date-time and whether a time was present.
     */
    fun parseDateTime(raw: String): Pair<DateTime, Boolean>? = runCatching { parseDateTimeOrThrow(raw) }.getOrNull()

    private fun parseDateTimeOrThrow(raw: String): Pair<DateTime, Boolean>? {
        val s = raw.trim().replace(Regex("""\s+"""), " ")
        val tm = splitTime.matchEntire(s) ?: return null
        val datePart = tm.groupValues[1].trim().trimEnd(',').replace(weekdayPrefix, "")
        val date = parseDate(datePart) ?: return null
        val h = tm.groupValues[2]
        if (h.isEmpty()) return date.atTime(0, 0) to false
        var hour = h.toInt()
        when (tm.groupValues[5].lowercase()) {
            "p" -> if (hour < 12) hour += 12
            "a" -> if (hour == 12) hour = 0
        }
        return date.atTime(hour, tm.groupValues[3].toInt(), tm.groupValues[4].ifEmpty { "0" }.toInt()) to true
    }

    private fun parseDate(s: String): CalendarDate? = runCatching { parseDateOrThrow(s) }.getOrNull()

    private fun parseDateOrThrow(s: String): CalendarDate? {
        isoDate.matchEntire(s)?.let { m ->
            val (y, mo, d) = m.destructured
            return CalendarDate.of(y.toInt(), mo.toInt(), d.toInt())
        }
        numericDate.matchEntire(s)?.let { m ->
            val (a, b, y) = m.destructured
            val first = a.toInt()
            val second = b.toInt()
            // Unambiguous dates read the same everywhere; otherwise the region's usual order.
            val (d, mo) = when {
                first > 12 -> first to second
                second > 12 -> second to first
                monthFirstDates -> second to first
                else -> first to second
            }
            return CalendarDate.of(year(y), mo, d)
        }
        monthFirst.matchEntire(s)?.let { m ->
            val mo = monthIndex(m.groupValues[1]) ?: return null
            return CalendarDate.of(m.groupValues[3].toInt(), mo, m.groupValues[2].toInt())
        }
        compact.matchEntire(s)?.let { m ->
            val mo = monthIndex(m.groupValues[2]) ?: return null
            return CalendarDate.of(year(m.groupValues[3]), mo, m.groupValues[1].toInt())
        }
        dayFirst.matchEntire(s)?.let { m ->
            val mo = monthIndex(m.groupValues[2]) ?: return null
            return CalendarDate.of(year(m.groupValues[3]), mo, m.groupValues[1].toInt())
        }
        return null
    }

    private fun monthIndex(name: String): Int? {
        val n = name.lowercase().trimEnd('.')
        return monthNames.filter { n.startsWith(it.first) }.maxByOrNull { it.first.length }?.second
    }
}

/** Money helpers shared by the app. Amounts are stored as minor units (fils/cents). */
object Money {
    /** Rounded half up to fils / cents. Throws ArithmeticException if it doesn't fit. */
    fun toMinor(amount: Decimal): Long = amount.toMinor()

    fun fromMinor(minor: Long): Decimal = Decimal.valueOf(minor, 2)

    /** Returns (AED minor units, isEstimate). Unknown currency -> null. */
    fun toAedMinor(amount: Decimal, currency: String, rates: Map<String, Decimal> = BankRules.fxToAed): Pair<Long, Boolean>? =
        toHomeMinor(amount, currency, rates, SmsParser.homeCurrency)

    /**
     * [amount] in [home] (minor units) and whether it's an estimate. [rates] are "1 unit = x AED" (AED is the pivot).
     * Same currency: exact. Home AED: amount × rate, exact decimals (as before). Otherwise through AED: an estimate
     * anyway, so a floating-point division is fine. Unknown currency or no rate -> null.
     */
    fun toHomeMinor(amount: Decimal, currency: String, rates: Map<String, Decimal>, home: String): Pair<Long, Boolean>? {
        val c = currency.uppercase()
        val h = home.uppercase()
        if (c == h) return toMinor(amount) to false
        val rc = if (c == Currencies.PIVOT) Decimal.ONE else rates[c] ?: return null
        if (h == Currencies.PIVOT) return toMinor(amount * rc) to true
        val rh = (if (h == Currencies.PIVOT) Decimal.ONE else rates[h] ?: return null).toDouble()
        if (rh <= 0.0) return null
        val v = (amount * rc).toDouble() / rh
        return kotlin.math.round(v * 100).toLong() to true
    }
}
