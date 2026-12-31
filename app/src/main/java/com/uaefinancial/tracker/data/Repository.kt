package com.uaefinancial.tracker.data

import com.uaefinancial.tracker.toJava
import com.uaefinancial.tracker.core.ReadingGuard
import com.uaefinancial.tracker.core.ReReadGuard
import com.uaefinancial.tracker.core.StandingGap
import com.uaefinancial.tracker.core.toDecimalOrNull
import com.uaefinancial.tracker.core.Decimal
import androidx.room.withTransaction
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import com.uaefinancial.tracker.core.IngestOutcome
import com.uaefinancial.tracker.core.SmsKey
import com.uaefinancial.tracker.core.Spending
import com.uaefinancial.tracker.parser.BankRules
import com.uaefinancial.tracker.parser.ParsedTransaction
import com.uaefinancial.tracker.parser.ParsedStatement
import com.uaefinancial.tracker.core.CalendarDate
import com.uaefinancial.tracker.parser.CardType
import com.uaefinancial.tracker.parser.TxnType
import com.uaefinancial.tracker.parser.ManualEntry
import com.uaefinancial.tracker.parser.Money
import com.uaefinancial.tracker.parser.ParseResult
import com.uaefinancial.tracker.parser.CandidateScreen
import com.uaefinancial.tracker.parser.SmsParser
import com.uaefinancial.tracker.parser.SmartParser
import com.uaefinancial.tracker.parser.CategoryRules
import com.uaefinancial.tracker.parser.LearnedFormats
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** Shared by Sync and live listening: same parser, same de-duplication. */
/**
 * Owner decision (22 Nov): the app no longer keeps messages from unknown senders for an unsolicited list. A chat is a bank
 * only when you pick it ("add a bank"). Tests switch this on to cover the dormant path.
 */
object UnknownSenderPolicy { @Volatile var keep = false }

const val MAX_OPEN_PER_SENDER = 15
const val MAX_OPEN_TOTAL = 200
const val CAND_OPEN = "OPEN"
const val CAND_ACCEPTED = "ACCEPTED"
const val CAND_DISMISSED = "DISMISSED"
const val CAND_MUTED = "MUTED"

class Repository(private val db: AppDatabase, private val prefs: Prefs? = null) {
    init {
        // This repository holds `needsTwin` messages in Needs review until their transfer message arrives (2.8 spec 16.5).
        SmsParser.holdsTwins = true
    }

    val dao = db.dao()
    private val lock = Mutex()

    /** Called with sender -> bank name whenever the added senders change (the app caches them for the SMS receiver). */
    var onSendersChanged: ((Map<String, String>) -> Unit)? = null

    /** Current rates, "1 unit = x AED" (from the fx_rates table; defaults from BankRules.fxToAed). */
    @Volatile
    var rates: Map<String, Decimal> = BankRules.fxToAed
        private set

    /** New transactions from Sync / live SMS since the last drain, for alerts. Not filled by Re-parse. */
    private val fresh = mutableListOf<TransactionEntity>()
    @Volatile private var reparsing = false

    /** 2.9.1: messages that had a row before the current re-read started. */
    @Volatile private var reparseHadRow: Set<Long> = emptySet()

    /** The entry each message had before the current re-read: a message that names no account keeps the one its entry is on. */
    @Volatile private var reparseRow: Map<Long, TransactionEntity> = emptyMap()

    /** 3.0: the two messages of one FAB payment or bill (AccountTwins), found for the whole current re-read, by message. */
    @Volatile private var reparseTwins: Map<Long, com.uaefinancial.tracker.core.AccountTwins.Twin> = emptyMap()

    /** 3.0: payments the last re-reads joined that were counted twice, for the note on Home. */
    val twinNotice = kotlinx.coroutines.flow.MutableStateFlow(prefs?.twinNotice ?: 0)
    fun dismissTwinNotice() { prefs?.twinNotice = 0; twinNotice.value = 0 }

    /**
     * 2.9.1: messages that were set to "waiting", "merged" or "Which account?" in the current re-read pass. A re-read rebuilds in time
     * order, so states left from an earlier pass are not used to pair anything ([stateOf]).
     */
    private val passTouched = HashSet<Long>()
    private fun stateOf(id: Long) = !reparsing || id in passTouched

    /**
     * 2.9.1 switches (on by default; tests turn them off to build the older state). [whichAccountPrompt]: money whose message names no
     * account or card is not filed, it asks "Which account?". [walletSecondary]: a wallet text never counts on its own.
     */
    @Volatile var whichAccountPrompt = true
    @Volatile var walletSecondary = true

    fun drainFresh(): List<TransactionEntity> = synchronized(fresh) { fresh.toList().also { fresh.clear() } }

    // ------------------------------------------------------------ setup

    /** Seeds categories and exchange rates, and categorises older transactions once. Safe to call every start. */
    suspend fun ensureDefaults() {
        // Seeds categories on first run, and adds default categories introduced by later versions.
        val have = dao.allCategories()
        val missingCats = CategoryRules.defaults.withIndex()
            .filter { (_, c) -> have.none { it.id == c.id || it.name.equals(c.name, ignoreCase = true) } }
            .map { (i, c) -> CategoryEntity(c.id, c.name, i) }
        if (missingCats.isNotEmpty()) dao.upsertCategories(missingCats)
        val stored = dao.allRates()
        val missing = BankRules.fxToAed.filterKeys { k -> stored.none { it.currency == k } }
        if (missing.isNotEmpty()) {
            dao.upsertRates(missing.map { (c, r) -> FxRateEntity(c, r.toPlainString(), System.currentTimeMillis()) })
        }
        loadRates()
        loadSenders()
        runCatching { autoFillCardDays() }
        // Transactions created before categories existed (v0.4 and earlier).
        for (t in dao.txnsWithoutMerchantKey()) {
            val key = CategoryRules.merchantKey(t.merchant)
            val type = runCatching { TxnType.valueOf(t.type) }.getOrDefault(TxnType.PURCHASE)
            val cat = if (t.categoryUserSet) t.categoryId else resolveCategory(null, key, t.merchant, type, t.amountMinor)
            dao.setMerchantKeyAndCategory(t.id, key, cat)
        }
        runCatching { reapplyAutoCategories() }
    }

    /**
     * When the built-in category keywords change (a new app version), looks once more at the purchases the app itself filed
     * under Other and moves those that now match a keyword. Never touches a category you set (or any row you confirmed),
     * and your learned merchant rules still come first. Runs only when the keyword set differs from the one last applied.
     */
    suspend fun reapplyAutoCategories() {
        val p = prefs ?: return
        val version = "k${CategoryRules.KEYWORDS_VERSION}-p${CategoryRules.packKeywordsVersion}"
        // Names still in Other are reported (names only, once each); this also covers messages that arrived before the report existed.
        for (t in dao.autoOtherTxns(CategoryRules.OTHER)) {
            val type = runCatching { TxnType.valueOf(t.type) }.getOrDefault(TxnType.PURCHASE)
            onOtherMerchant?.invoke(t.merchant, type)
        }
        if (p.categoryKeywordsApplied == version) return
        for (t in dao.autoOtherTxns(CategoryRules.OTHER)) {
            val type = runCatching { TxnType.valueOf(t.type) }.getOrDefault(TxnType.PURCHASE)
            val key = t.merchantKey ?: CategoryRules.merchantKey(t.merchant)
            val cat = resolveCategory(null, key, t.merchant, type, t.amountMinor) ?: continue
            if (cat != CategoryRules.OTHER) dao.setAutoCategory(t.id, cat)
        }
        p.categoryKeywordsApplied = version
    }

    private suspend fun loadRates() {
        rates = dao.allRates().mapNotNull { r -> r.rateToAed.toDecimalOrNull()?.let { r.currency to it } }.toMap() +
            (BankRules.BASE_CURRENCY to Decimal.ONE)
    }

    // ------------------------------------------------------------ bank senders

    suspend fun loadSenders() {
        val map = dao.allSenders().associate { it.sender to it.bankName }
        SmsParser.setCustomSenders(map)
        onSendersChanged?.invoke(map)
    }

    /** Adds (or renames) a sender ID. The next Sync re-reads the inbox so older messages from it are imported too. */
    suspend fun addSender(sender: String, bankName: String) {
        val s = sender.trim()
        val b = bankName.trim().ifEmpty { s }
        if (s.isEmpty()) return
        dao.upsertSenders(listOf(SenderEntity(s, b)))
        loadSenders()
    }

    suspend fun removeSender(sender: String) {
        dao.deleteSender(sender)
        loadSenders()
    }

    /** Called with a shop name the app filed under Other and the transaction type (the names-only report). */
    var onOtherMerchant: ((merchant: String, type: TxnType) -> Unit)? = null

    /** Your choice for this SMS > learned merchant rule > keyword guess. */
    private suspend fun resolveCategory(dedupKey: String?, merchantKey: String, merchant: String, type: TxnType, amountMinor: Long): Long? {
        if (!CategoryRules.canHaveCategory(type)) return null
        dedupKey?.let { dao.overrideFor(it) }?.let { return it.categoryId }
        // Learned rule: same text and amount for generic debits and transfers, otherwise the merchant.
        dao.ruleFor(CategoryRules.learningKey(merchant, amountMinor, type))?.let { return it }
        if (type == TxnType.TRANSFER_OUT) return null // transfers are only categorised when you choose it
        if (type == TxnType.TRANSFER_IN) {
            // Money in: salary is recognised, anything else only when you choose it.
            return if (Regex("SALARY", RegexOption.IGNORE_CASE).containsMatchIn(merchant)) CategoryRules.INCOME else null
        }
        if (merchantKey.isNotEmpty()) dao.ruleFor(merchantKey)?.let { return it }
        return CategoryRules.guess(merchant, type)
    }

    // ------------------------------------------------------------ learned formats ("apply to similar messages")

    @Volatile private var learnedLoaded = false

    /** Hands the fixes you asked the app to learn from to the parser. Call again whenever they change. */
    suspend fun loadLearned() {
        val keys = prefs?.learnedFixKeys.orEmpty()
        if (keys.isEmpty()) {
            LearnedFormats.setAll(emptyList())
        } else {
            val fixes = dao.allFixes().filter { it.dedupKey in keys && it.type != FIX_STATEMENT }.associateBy { it.dedupKey }
            val sources = dao.smsByDedupKeys(keys.toList()).mapNotNull { s -> fixes[s.dedupKey]?.let { learnedSource(s, it) } }
            LearnedFormats.setAll(sources)
        }
        learnedLoaded = true
    }

    private suspend fun ensureLearned() {
        if (!learnedLoaded) loadLearned()
        if (SmsParser.knownCard == null) refreshKnownCards()
        if (SmsParser.lastBalance == null) refreshBalances()
    }

    /**
     * 2.8 section 2: when two banks read a wording from an unrecognised sender the same way, only a card you already have
     * (bank + last four) settles which bank it is. The parser asks through [SmsParser.knownCard]; this keeps its list current.
     */
    suspend fun refreshKnownCards() {
        val known = runCatching { dao.allCards() }.getOrDefault(emptyList())
            .mapNotNull { c -> c.last4?.let { "${c.bank.trim().lowercase()}|$it" } }.toSet()
        SmsParser.knownCard = { bank, last4 -> "${bank.trim().lowercase()}|$last4" in known }
    }

    /** 2.8 events with no message (counts only), e.g. `event:key-change`; the app sends them only when sharing is on. */
    var onEvent: ((kind: String, dedupe: String) -> Unit)? = null

    /** Known balances by "bank|last4|currency" (time -> minor units), for 2.8 directionFromBalance (spec 14). */
    private val balances = java.util.concurrent.ConcurrentHashMap<String, java.util.TreeMap<Long, Long>>()

    private fun noteBalance(bank: String, last4: String?, currency: String, at: Long, minor: Long) {
        if (last4 == null) return
        val m = balances.getOrPut("${bank.trim().lowercase()}|$last4|$currency") { java.util.TreeMap() }
        synchronized(m) { m[at] = minor }
    }

    /** Loads the balances the app holds and lets the reader ask for the last one before a message (strictly earlier). */
    suspend fun refreshBalances() {
        balances.clear()
        runCatching { dao.txnsWithBalance() }.getOrDefault(emptyList()).forEach { t ->
            t.availableLimitMinor?.let { noteBalance(t.bank, t.cardLast4, t.currency, t.timestamp, it) }
        }
        SmsParser.lastBalance = { bank, last4, currency, before ->
            balances["${bank.trim().lowercase()}|$last4|$currency"]?.let { m -> synchronized(m) { m.lowerEntry(before) } }?.let { it.value to it.key }
        }
    }

    private fun leverOn(name: String) = com.uaefinancial.tracker.parser.RulesPack.levers.on(name)

    /** Words of a merchant name that tell two names apart (city and company words left out). */
    private fun merchantTokens(m: String): Set<String> = m.lowercase().split(Regex("[^a-z0-9]+"))
        .filter { it.length >= 2 && it !in merchantNoise }.toSet()
    private val merchantNoise = setOf("dubai", "abu", "dhabi", "sharjah", "ajman", "ae", "uae", "are", "llc", "com", "www", "the", "co", "ltd", "fz", "fze", "and")

    /** True when the merchant text is a real name (not a placeholder such as "Card purchase" or a transfer label). */
    private fun realMerchant(m: String): Boolean =
        m.isNotBlank() && m !in com.uaefinancial.tracker.core.ReadingGaps.placeholderMerchants && !m.startsWith("Transfer to ·") && merchantTokens(m).isNotEmpty()

    /** Token overlap of two merchant names (share of the shorter one), 0..1. */
    internal fun merchantSimilarity(a: String, b: String): Double {
        val x = merchantTokens(a); val y = merchantTokens(b)
        if (x.isEmpty() || y.isEmpty()) return 0.0
        return x.intersect(y).size.toDouble() / minOf(x.size, y.size)
    }

    /** Field letters a reading carries, for `mg=` (A amount, C currency, K card/account, M merchant, B balance, T exact time). */
    private fun fieldLetters(merchant: String, last4: String?, availMinor: Long?, exactTime: Boolean): String =
        "AC" + (if (last4 != null) "K" else "") + (if (realMerchant(merchant)) "M" else "") + (if (availMinor != null) "B" else "") + (if (exactTime) "T" else "")

    /** True for a wallet or other aggregator "bank" (its texts are secondary to the bank's own message). */
    private fun isAggBank(b: String?): Boolean = b != null && b.trim().lowercase() in (SmsParser.aggregatorBanks + "wallet")

    /** True when a wallet text is already part of this row (a second one never joins it). */
    private suspend fun rowHasWallet(o: TransactionEntity): Boolean {
        for (id in listOfNotNull(o.smsId, o.pairedSmsId)) if (isAggBank(dao.smsById(id)?.bank)) return true
        return dao.smsByNote("Same transaction as #${o.id} (merged)").any { isAggBank(it.bank ?: it.sender) && stateOf(it.id) }
    }

    /**
     * The one account of this bank that holds the other half of a transfer message that names no account (a pair-group rule:
     * built-in or rules-file), or null when none or more than one does. This is pairing, not a guess: the other message names it.
     */
    private suspend fun partnerAccountKey(ruleId: String?, bank: String, amountMinor: Long, ts: Long): String? {
        val pack = SmsParser.packRuleById(ruleId)
        val rule = BankRules.ruleById(ruleId) ?: pack ?: return null
        val group = rule.pairGroup ?: return null
        if (pack != null && !leverOn(com.uaefinancial.tracker.parser.RulesPack.Lever.PAIRS)) return null
        val ids = (BankRules.banks.flatMap { it.rules } + (if (pack != null) SmsParser.packRuleIdsInGroup(group).mapNotNull { SmsParser.packRuleById(it) } else emptyList()))
            .filter { it.pairGroup == group && it.namesDestination != rule.namesDestination }.map { it.id }.distinct()
        if (ids.isEmpty()) return null
        val window = if (pack != null) pack.pairWindowMinutes.coerceIn(1, 1440) * 60 * 1000L else 24 * 60 * 60 * 1000L
        return dao.pairCandidates(bank, amountMinor, ids, ruleId ?: "", ts - window, ts + window, ts).mapNotNull { it.cardKey }.distinct().singleOrNull()
    }

    /** Money waiting for "Which account?" that is the other half of the new row [txnId]: exactly one fits, and it is joined (never counted twice). */
    private suspend fun bindWaitingQuestion(txnId: Long, smsId: Long, t: com.uaefinancial.tracker.parser.ParsedTransaction, amountMinor: Long, rowMerchantKey: String?) {
        val me = dao.smsById(smsId) ?: return
        val day = 24 * 60 * 60 * 1000L
        val fits = dao.whichWaiting(t.bank, me.receivedAt - day, me.receivedAt + day).filter { it.id != smsId && stateOf(it.id) }.mapNotNull { m ->
            val p = SmsParser.parse(m.sender, m.body, m.receivedAt) as? ParseResult.Transaction ?: return@mapNotNull null
            val x = p.txn
            if (Money.toMinor(x.amount) != amountMinor || x.currency != t.currency || x.type != t.type) return@mapNotNull null
            val pack = SmsParser.packRuleById(p.ruleId)
            val group = (BankRules.ruleById(p.ruleId) ?: pack)?.pairGroup
            val win = if (group == null) TEN_MINUTES else if (pack != null) pack.pairWindowMinutes.coerceIn(1, 1440) * 60 * 1000L else day
            if (kotlin.math.abs(m.receivedAt - me.receivedAt) > win) return@mapNotNull null
            Triple(m, p, x)
        }
        val (m, p, x) = fits.singleOrNull() ?: return
        // The row keeps its card, money and date; a text that names the destination keeps its label.
        val merchant = if (x.toLast4 != null && realMerchant(x.merchant)) x.merchant else t.merchant
        dao.mergeWallet(txnId, merchant, CategoryRules.merchantKey(merchant), t.timestamp)
        passTouched += m.id
        dao.setSmsResult(m.id, SmsStatus.TRANSACTION, m.bank, p.ruleId, "Same transaction as #$txnId (merged)")
    }

    /** A wallet text waiting for its bank message joins the new bank row [txnId] when exactly one waiting text fits it. */
    private suspend fun bindWaitingWallet(txnId: Long, smsId: Long, t: com.uaefinancial.tracker.parser.ParsedTransaction, amountMinor: Long) {
        val me = dao.smsById(smsId) ?: return
        val w = 10 * 60 * 1000L
        val fits = dao.waitingWallets(me.receivedAt - w, me.receivedAt + w).filter { it.id != smsId && stateOf(it.id) }.mapNotNull { m ->
            val p = SmsParser.parse(m.sender, m.body, m.receivedAt) as? ParseResult.Transaction ?: return@mapNotNull null
            val x = p.txn
            if (Money.toMinor(x.amount) != amountMinor || x.currency != t.currency || x.type != t.type) return@mapNotNull null
            if (x.cardLast4 != null && t.cardLast4 != null && x.cardLast4 != t.cardLast4) return@mapNotNull null
            if (realMerchant(x.merchant) && realMerchant(t.merchant) && merchantSimilarity(x.merchant, t.merchant) < 0.5) return@mapNotNull null
            Triple(m, p, x)
        }
        if (fits.size == 1) {
            val (m, p, x) = fits[0]
            val merchant = if (realMerchant(x.merchant)) x.merchant else t.merchant
            dao.mergeWallet(txnId, merchant, CategoryRules.merchantKey(merchant), t.timestamp)
            passTouched += m.id
            dao.setSmsResult(m.id, SmsStatus.TRANSACTION, m.bank, p.ruleId, "Same transaction as #$txnId (merged)")
        } else if (fits.size > 1) {
            for ((m, p, _) in fits) dao.setSmsResult(m.id, SmsStatus.WAITING, m.bank, p.ruleId, WAIT_AMBIGUOUS_NOTE)
        }
    }

    /** A "needsTwin" message waiting for [bank]'s transfer-out of this money joins the new row [txnId] (the nearest one only). */
    private suspend fun bindWaitingTwin(txnId: Long, bank: String, amountMinor: Long, currency: String, at: Long) {
        val day = 7 * 24 * 60 * 60 * 1000L
        val best = dao.waitingTwins(NEEDS_TWIN_NOTE, bank, at - day, at + day).mapNotNull { m ->
            val p = SmsParser.parse(m.sender, m.body, m.receivedAt) as? ParseResult.Transaction ?: return@mapNotNull null
            val rule = SmsParser.packRuleById(p.ruleId)?.takeIf { it.needsTwin } ?: return@mapNotNull null
            val dt = kotlin.math.abs(p.txn.timestamp - at)
            if (Money.toMinor(p.txn.amount) != amountMinor || p.txn.currency != currency || dt > rule.twinWindowMinutes.coerceIn(1, 10_080) * 60 * 1000L) null
            else Triple(m, p, dt)
        }.minByOrNull { it.third } ?: return
        dao.setPaired(txnId, best.first.id)
        dao.setSmsResult(best.first.id, SmsStatus.TRANSACTION, bank, best.second.ruleId, "Same transfer as transaction #$txnId (merged)")
    }

    /** `merged:<TYPE>|mg=<fields of the row>+<fields of the new message>|how=pair|twin` (masked shape of the new message). */
    private suspend fun reportMerge(smsId: Long, how: String, row: TransactionEntity, merchant: String, last4: String?, availMinor: Long?) {
        val sms = dao.smsById(smsId) ?: return
        val mg = fieldLetters(row.merchant, row.cardLast4, row.availableLimitMinor, true) + "+" + fieldLetters(merchant, last4, availMinor, sms.sentAt != null)
        onShape?.invoke(sms.sender, sms.bank, sms.body, "merged:${row.type}|mg=$mg|how=$how", null)
    }

    private fun learnedSource(s: SmsEntity, f: SmsFixEntity) = LearnedFormats.Source(
        key = s.dedupKey, bank = s.bank ?: s.sender, body = s.body,
        type = if (f.type == FIX_IGNORE) null else runCatching { TxnType.valueOf(f.type) }.getOrNull(),
        amount = if (f.amountMinor > 0) Money.fromMinor(f.amountMinor) else null,
        currency = f.currency, merchant = f.merchant, cardLast4 = f.cardLast4,
        cardType = runCatching { CardType.valueOf(f.cardType) }.getOrDefault(CardType.CREDIT),
    )

    /** Whether "apply to similar messages" can work for this reading of [sms] (for the Fix form). */
    fun canLearn(sms: SmsEntity, type: TxnType?, amountMinor: Long, merchant: String, cardLast4: String?, cardType: CardType): Boolean =
        LearnedFormats.canLearn(
            LearnedFormats.Source(
                key = sms.dedupKey, bank = sms.bank ?: sms.sender, body = sms.body, type = type,
                amount = if (amountMinor > 0) Money.fromMinor(amountMinor) else null, currency = SmsParser.homeCurrency,
                merchant = merchant, cardLast4 = cardLast4, cardType = cardType,
            ),
        )

    /** Set by the app: gets (sender, bank, body, kind) for messages worth learning from. The app masks before storing anything. */
    var onShape: ((String, String?, String, String, String?) -> Unit)? = null

    /** True while the message just read is a standing-instruction message waiting for its account (not an unread format). */
    private var parkedStanding = false

    /** Offers the masked shape of every message waiting in Needs review (nothing is sent unless sharing is on). */
    suspend fun queueUnreadForLearning(again: Boolean = false) {
        for (m in dao.failedSmsList()) if (m.ruleId != SI_RULE && m.note?.startsWith(WHICH_PREFIX) != true) onShape?.invoke(m.sender, m.bank, m.body, if (again) "unread-again" else "unread", null)
        if (!again) queueHiddenForLearning()
    }

    /**
     * A message hidden as "not a transaction" (advert, declined, informational...) that the reader would still read as a transaction
     * or a statement: the wording goes to the accuracy check (kind `hidden:<why>|reader=<TYPE>`; sharing ON; masked like any report) so
     * a wrongly hidden purchase is found and fixed with a tested change. It stays hidden meanwhile: it is NOT put in Needs review.
     * Messages that are already stored as ignored are checked once (the scan is remembered); new ones are checked as they arrive.
     */
    private fun hiddenKind(bank: String, body: String, receivedAt: Long, why: String?): String? {
        // A promotion or notice hidden for a sender you added: always reported, so a wrongly hidden real transaction can be found.
        if (why == com.uaefinancial.tracker.parser.CandidateScreen.HIDDEN_NOTICE) return "hidden:added-sender|reader=NONE"
        val r = runCatching { SmartParser.read(bank, SmsParser.normalizeBody(body), receivedAt) }.getOrNull()
        val what = when (r) { is ParseResult.Transaction -> r.txn.type.name; is ParseResult.Statement -> "STATEMENT"; else -> return null }
        return "hidden:${(why ?: "ignored").replace('|', '/').take(40)}|reader=$what"
    }

    /** The messages in Needs review that are still unread (a standing instruction waiting for its account is not one). */
    suspend fun unreadMessages(): List<SmsEntity> = dao.failedSmsList().filter { it.ruleId != SI_RULE && it.note?.startsWith(WHICH_PREFIX) != true }

    suspend fun queueHiddenForLearning() {
        val version = "v1-e${SmsParser.ENGINE_VERSION}"
        val p = prefs ?: return
        if (p.hiddenScanDone == version) return
        for (m in dao.allSms()) {
            if (m.status != SmsStatus.IGNORED || m.ruleId != null) continue
            val bank = m.bank ?: continue
            hiddenKind(bank, m.body, m.receivedAt, m.note)?.let { onShape?.invoke(m.sender, bank, m.body, it, null) }
        }
        p.hiddenScanDone = version
    }

    suspend fun ingestSms(
        sender: String, body: String, receivedAt: Long, sentAt: Long?, source: String, deferResolve: Boolean = false,
    ): IngestOutcome =
        lock.withLock {
            ensureLearned()
            val bank = SmsParser.bankFor(sender) ?: run {
                // Not one of your banks. If it could be a financial message it is kept for your review (never posted).
                noteUnknown(sender, body, receivedAt, sentAt, source)
                return IngestOutcome.NOT_BANK
            }
            val parsed = SmsParser.parse(sender, body, receivedAt)
            if (parsed is ParseResult.Ignored && !parsed.store) return IngestOutcome.OTP_SKIPPED

            val hash = SmsKey.bodyHash(body)
            val sent = sentAt?.takeIf { it > 0 }
            // Safety net when one copy has no sent time (then the keys can't match exactly).
            val window = 10 * 60 * 1000L
            if (dao.countNearDuplicates(bank.name, hash, receivedAt - window, receivedAt + window, sent) > 0) {
                return IngestOutcome.DUPLICATE
            }
            // 3.0: the bank app rewrote a notification that was already read (same event time, same money): still one purchase.
            if (parsed is ParseResult.Transaction && source == SmsSource.NOTIF && sent != null && dao.countSameNotification(
                    parsed.txn.bank, Money.toMinor(parsed.txn.amount), parsed.txn.currency, parsed.txn.type.name, sent, receivedAt - window, receivedAt + window,
                ) > 0
            ) return IngestOutcome.DUPLICATE
            // The same purchase as an SMS and as a bank-app notification is one transaction.
            if (parsed is ParseResult.Transaction && !leverOn(com.uaefinancial.tracker.parser.RulesPack.Lever.CROSS_SOURCE_MERGE)) {
                val twins = dao.countCrossSourceTwins(
                    bank.name, Money.toMinor(parsed.txn.amount), parsed.txn.type.name,
                    receivedAt - window, receivedAt + window, if (source == SmsSource.NOTIF) 1 else 0,
                )
                if (twins > 0) return IngestOutcome.DUPLICATE
            }
            db.withTransaction {
                val id = dao.insertSms(
                    SmsEntity(
                        dedupKey = SmsKey.of(sender, sent, receivedAt, body),
                        sender = sender, body = body, bodyHash = hash,
                        receivedAt = receivedAt, sentAt = sent, source = source,
                        bank = bank.name, status = SmsStatus.PENDING,
                    ),
                )
                val dedupKey = SmsKey.of(sender, sent, receivedAt, body)
                if (id == -1L) IngestOutcome.DUPLICATE else {
                    parkedStanding = false
                    val o = applyParse(id, dedupKey, parsed, receivedAt, bank.name)
                    // A new balance may settle a waiting standing-instruction message (or this message may be one).
                    if (o != IngestOutcome.DUPLICATE && !deferResolve) resolveStanding()
                    if (o == IngestOutcome.FAILED && parkedStanding && dao.smsById(id)?.status == SmsStatus.TRANSACTION) IngestOutcome.TRANSACTION else o
                }
            }.also { outcome ->
                // Could not be read: offer its masked shape for learning (only if you allowed it). A standing-instruction
                // message waiting for its account is not unread: its format is known.
                if (outcome == IngestOutcome.FAILED && !parkedStanding) runCatching { onShape?.invoke(sender, bank.name, body, "unread", null) }
                if (outcome == IngestOutcome.IGNORED && parsed is ParseResult.Ignored) {
                    hiddenKind(bank.name, body, receivedAt, parsed.reason)?.let { k -> runCatching { onShape?.invoke(sender, bank.name, body, k, null) } }
                }
                // Read only by the generic reader (this bank has no verified rule for the wording): offer the masked shape
                // too, so every wording of a bank like Tabby reaches the review and can get its own verified rule.
                // When part of it fell back to a default (no merchant, no card), the record says which part, so the
                // review can see every wording the reader only half understood.
                if (outcome == IngestOutcome.TRANSACTION && (parsed as? ParseResult.Transaction)?.txn?.auto == true) {
                    val gaps = com.uaefinancial.tracker.core.ReadingGaps.of((parsed as ParseResult.Transaction).txn)
                    val kind = if (gaps.isEmpty()) "smart-read" else "incomplete:" + gaps.joinToString("+")
                    runCatching { onShape?.invoke(sender, bank.name, body, kind, (parsed as ParseResult.Transaction).txn.merchant) }
                }
            }
        }

    /** Runs [block] as one database transaction (a batch of messages saves in one go instead of one by one). */
    suspend fun <T> inBatch(block: suspend () -> T): T = db.withTransaction { block() }

    /** After a batch read with deferResolve: settles waiting standing-instruction messages once. */
    suspend fun finishBatch() = lock.withLock { db.withTransaction { resolveStanding() } }

    /**
     * Re-runs the current BankRules over every stored SMS (except dismissed ones).
     *
     * Nothing you already have is lost by a re-read: if a message was read before and the new reading differs in
     * amount, type or currency (or finds nothing), the old reading is put back and the change is held on the
     * Needs review list ([SmsReadingEntity]) for you to decide. [force] applies every change (used by "Use new").
     */
    suspend fun reparseAll(force: Boolean = false): Map<IngestOutcome, Int> = lock.withLock {
        ensureLearned()
        refreshKnownCards()
        refreshBalances()
        val all = dao.smsForReparse()
        val counts = mutableMapOf<IngestOutcome, Int>()
        reparsing = true
        // 2.9.1: card merges made by the re-read guard are checked after they are written; if a check fails, the whole re-read is
        // rolled back by the database and run again without card merges (those changes then stay held). Never more than twice.
        // Inside a caller's transaction a rollback would undo the caller's work too, so no card merge is tried there.
        var cardSteps = !db.inTransaction()
        try { while (true) {
        pendingOtp.clear()
        passTouched.clear()
        keyChangesByBank.clear()
        readMeta.clear()
        repairIgnored.clear()
        twinsJoined = 0
        guardOut.clear()
        guardEvents.clear()
        readingChangedPass = 0
        counts.clear()
        try { db.withTransaction {
            val oldTxns = dao.allTxns().filter { it.smsId != null && !it.inferred }.groupBy { it.smsId!! }
            val oldStmts = dao.allStatements().filter { it.smsId > 0 }.groupBy { it.smsId }
            val oldCards = dao.allCards()
            // 2.9.1: a message that already has a row keeps the old filing rules (a re-read never removes a row to ask a question).
            reparseHadRow = oldTxns.keys.toSet()
            reparseRow = oldTxns.filterValues { it.size == 1 }.mapValues { it.value.single() }
            // Rebuild every SMS-based row from scratch, in time order, so two-SMS transfers pair up cleanly.
            // (Typed entries are untouched; card settings are kept.)
            dao.deleteAllSmsTxns()
            dao.deleteAllStatements()
            val read = all.map { it to SmsParser.parse(it.sender, it.body, it.receivedAt) }
            reparseTwins = twinsAmong(read)
            for ((s, parsed) in read) {
                val o = applyParse(s.id, s.dedupKey, parsed, s.receivedAt, s.bank)
                counts[o] = (counts[o] ?: 0) + 1
            }
            rejoinDuplicates()
            if (!force) guardChanges(all, oldTxns, oldStmts, oldCards, cardSteps)
            // 2.6.1: cards held earlier for a date/time or merchant-only change are cleared; the reading you have stays.
            for (h in dao.heldReadingsNow()) if (ReadingGuard.isSoftSummary(h.newSummary)) {
                val sm = dao.smsById(h.smsId)
                // A bank the rules file says should take harmless changes: apply the new reading; otherwise keep yours.
                if (sm != null && sm.bank?.trim()?.lowercase() in com.uaefinancial.tracker.parser.ReadingPolicy.softNewBanks) {
                    applyParse(sm.id, sm.dedupKey, SmsParser.parse(sm.sender, sm.body, sm.receivedAt), sm.receivedAt, sm.bank)
                }
                dao.clearReadings(h.smsId)
            }
            // OTP messages are only deleted when nothing was ever read from them.
            for (id in pendingOtp) if (dao.txnsForSmsNow(id).isEmpty() && dao.statementsForSmsNow(id).isEmpty()) dao.deleteSms(id)
            pendingOtp.clear()
            resolveStanding()
        }
        break
        } catch (e: GuardRollback) {
            if (!cardSteps) throw e
            cardSteps = false
        } } } finally { reparsing = false; readMeta.clear(); reparseHadRow = emptySet(); reparseRow = emptyMap(); reparseTwins = emptyMap() }
        if (twinsJoined > 0 && !force) { val n = twinNotice.value + twinsJoined; prefs?.twinNotice = n; twinNotice.value = n }
        lastReadingChanged += readingChangedPass
        // 2.9.1: reports of what the guard did go out only once the re-read is saved (a rolled-back pass reports nothing).
        for (g in guardOut) runCatching {
            val withExtra = onGuardReport
            if (withExtra != null) withExtra(g.sms.sender, g.sms.bank, g.sms.body, g.kind, g.extra)
            else onShape?.invoke(g.sms.sender, g.sms.bank, g.sms.body, g.kind, null)
        }
        guardOut.clear()
        for ((kind, dedupe) in guardEvents) runCatching { onEvent?.invoke(kind, dedupe) }
        guardEvents.clear()
        // Counts only (bank is a public bank name); the app sends it only when sharing is on.
        for ((b, n) in keyChangesByBank) runCatching { onEvent?.invoke("event:key-change|bank=$b|n=$n", "key-change|$b|${SmsParser.ENGINE_VERSION}|$n") }
        // 2.9.1: counts only (no digits, no text) of money waiting for an answer or for its bank message.
        runCatching {
            val c = pairingCounts()
            if (c.waiting + c.merged + c.ambiguous + c.which > 0) onEvent?.invoke(
                "event:pairing|waiting=${c.waiting}|merged=${c.merged}|ambiguous=${c.ambiguous}|which=${c.which}",
                "pairing|${SmsParser.ENGINE_VERSION}|${c.waiting}|${c.merged}|${c.ambiguous}|${c.which}",
            )
        }
        if (keyChangesByBank.isNotEmpty()) refreshKnownCards()
        counts
    }

    private val pendingOtp = mutableSetOf<Long>()

    /** Payments that had two entries before the current re-read and have one after it. */
    private var twinsJoined = 0

    private fun twinsAmong(read: List<Pair<SmsEntity, ParseResult>>): Map<Long, com.uaefinancial.tracker.core.AccountTwins.Twin> =
        com.uaefinancial.tracker.core.AccountTwins.match(read.mapNotNull { (s, p) ->
            if (p !is ParseResult.Transaction) return@mapNotNull null
            val lacks = com.uaefinancial.tracker.core.AccountTwins.lacksAccount(p.ruleId) ?: return@mapNotNull null
            // Each side must be what its rule says: the debit names an account, the other message does not.
            if (lacks != (p.txn.cardLast4 == null)) return@mapNotNull null
            com.uaefinancial.tracker.core.AccountTwins.Msg(s.id, s.receivedAt, s.source, p.txn.bank, Money.toMinor(p.txn.amount), p.txn.currency, p.txn.cardLast4)
        }).flatMap { listOf(it.purpose to it, it.debit to it) }.toMap()

    /** The other message of the same FAB payment or bill, when it is certain. */
    private suspend fun twinOf(smsId: Long, ruleId: String?): com.uaefinancial.tracker.core.AccountTwins.Twin? {
        if (reparsing) return reparseTwins[smsId]
        if (ruleId != FIX_RULE && com.uaefinancial.tracker.core.AccountTwins.lacksAccount(ruleId) == null) return null
        val me = dao.smsById(smsId) ?: return null
        val w = 6 * com.uaefinancial.tracker.core.AccountTwins.WINDOW_MS
        return twinsAmong(dao.smsNear(me.bank ?: return null, me.receivedAt - w, me.receivedAt + w).map { it to SmsParser.parse(it.sender, it.body, it.receivedAt) })[smsId]
    }

    /** Read messages whose money reading a re-read wanted to change (soft or key change), counted by [guardChanges] (2.8 event:reading-changed). */
    @Volatile var lastReadingChanged = 0
        private set

    /**
     * What a re-read (after a rules update or the first start of a new engine) did to Needs review (2.8 spec section 6):
     * [cleared] are the messages that were unread before and are now read or hidden, each with the rule or ignore that decided.
     */
    data class ReparseReport(
        val cleared: List<Pair<SmsEntity, String?>>, val still: Int, val held: Int, val hidden: Int, val merged: Int, val readingChanged: Int,
    )

    /** [reparseAll] with a snapshot of Needs review taken before and compared after (counts only leave the phone, masked, if sharing is on). */
    suspend fun reparseWithReport(): ReparseReport {
        val before = unreadMessages().map { it.id }
        val pairedBefore = dao.allTxns().count { it.pairedSmsId != null }
        lastReadingChanged = 0
        reparseAll()
        val cleared = before.mapNotNull { dao.smsById(it) }
            .filter { it.status == SmsStatus.TRANSACTION || it.status == SmsStatus.STATEMENT || it.status == SmsStatus.IGNORED }
            .map { it to (it.ruleId ?: it.note?.let { n -> "ignore|$n" }) }
        val pairedAfter = dao.allTxns().count { it.pairedSmsId != null }
        return ReparseReport(
            cleared = cleared,
            still = unreadMessages().size,
            held = dao.heldReadingsNow().size,
            hidden = cleared.count { it.first.status == SmsStatus.IGNORED },
            merged = (pairedAfter - pairedBefore).coerceAtLeast(0),
            readingChanged = lastReadingChanged,
        )
    }

    /** Counts for the daily health report (2.8 event:health): messages received in the last day, by outcome and by public bank. */
    data class Health(
        val seen: Int, val confident: Int, val review: Int, val held: Int, val hidden: Int, val merged: Int, val byBank: Map<String, Int>,
        /** 2.9.1: counts only. Money waiting for "Which account?", wallet texts waiting for a bank message, wallet texts merged, wallet texts with several candidates. */
        val which: Int = 0, val walletWaiting: Int = 0, val walletMerged: Int = 0, val walletAmbiguous: Int = 0,
    )

    /** 2.9.1: masked counts for reports and the health event. */
    data class PairingCounts(val waiting: Int, val merged: Int, val ambiguous: Int, val which: Int)

    suspend fun pairingCounts(since: Long = 0): PairingCounts {
        val sms = dao.allSms().filter { it.receivedAt >= since }
        return PairingCounts(
            waiting = sms.count { it.status == SmsStatus.WAITING },
            merged = sms.count { it.status == SmsStatus.TRANSACTION && it.note?.startsWith("Same transaction as #") == true && isAggBank(it.bank ?: it.sender) },
            ambiguous = sms.count { it.status == SmsStatus.WAITING && it.note == WAIT_AMBIGUOUS_NOTE },
            which = sms.count { it.status == SmsStatus.FAILED && it.note?.startsWith(WHICH_PREFIX) == true },
        )
    }

    suspend fun healthCounts(since: Long, publicBank: (String, String?) -> String?): Health {
        val sms = dao.allSms().filter { it.receivedAt >= since }
        val ids = sms.map { it.id }.toSet()
        val txns = dao.allTxns().filter { it.smsId != null && it.smsId in ids }
        val checked = txns.filter { !it.checkNote.isNullOrBlank() }.mapNotNull { it.smsId }.toSet()
        val pc = pairingCounts(since)
        return Health(
            seen = sms.size,
            confident = sms.count { (it.status == SmsStatus.TRANSACTION || it.status == SmsStatus.STATEMENT) && it.id !in checked },
            review = sms.count { it.status == SmsStatus.FAILED },
            held = dao.heldReadingsNow().count { it.smsId in ids },
            hidden = sms.count { it.status == SmsStatus.IGNORED },
            merged = txns.count { it.pairedSmsId != null },
            byBank = sms.mapNotNull { publicBank(it.sender, it.bank) }.groupingBy { it }.eachCount(),
            which = pc.which, walletWaiting = pc.waiting, walletMerged = pc.merged, walletAmbiguous = pc.ambiguous,
        )
    }

    private fun linesOf(t: List<TransactionEntity>, st: List<StatementEntity>) =
        t.map {
            ReadingGuard.Line("TXN", it.type, it.amountMinor, it.currency, it.timestamp, it.bank, it.cardKey.orEmpty(), it.cardLast4.orEmpty(), it.merchant)
        } + st.map {
            ReadingGuard.Line("STATEMENT", "STATEMENT", it.balanceMinor, it.currency, it.receivedAt, it.bank, it.cardKey, it.cardLast4.orEmpty(), "")
        }

    /** 2.9.1: the rows the shared re-read guard compares, with the type and counted setting of the card each row is on. */
    private fun rowsOf(t: List<TransactionEntity>, st: List<StatementEntity>, cards: Map<String, CardEntity>): List<ReReadGuard.Row> =
        t.map {
            val c = it.cardKey?.let { k -> cards[k] }
            ReReadGuard.Row(
                "TXN", it.type, it.amountMinor, it.currency, it.timestamp, it.bank, it.cardKey.orEmpty(), it.cardLast4.orEmpty(), it.merchant,
                c?.cardType.orEmpty(), c?.countInSpending ?: true,
            )
        } + st.map {
            val c = cards[it.cardKey]
            ReReadGuard.Row(
                "STATEMENT", "STATEMENT", it.balanceMinor, it.currency, it.receivedAt, it.bank, it.cardKey, it.cardLast4.orEmpty(), "",
                c?.cardType.orEmpty(), c?.countInSpending ?: true,
            )
        }

    /** 2.9.1: what the reader gave a message during the current re-read (filled by applyTransaction / storeStatement). */
    private class ReadMeta(val cardType: String, val assumedKey: Boolean, val verifiedRule: Boolean, val repairRule: Boolean)
    private val readMeta = HashMap<Long, ReadMeta>()

    /** 3.0: messages hidden in the current re-read by a rules-file ignore marked `repair`. */
    private val repairIgnored = HashSet<Long>()

    /** 3.0: you never changed this entry and no other message is joined to it, so a rules-file `repair` may correct it. */
    private suspend fun untouched(t: TransactionEntity, sms: SmsEntity?): Boolean =
        sms != null && !t.categoryUserSet && t.note == null && t.pairedSmsId == null && !t.inferred &&
            dao.overrideFor(sms.dedupKey) == null && dao.fixFor(sms.dedupKey) == null

    /** 2.9.1: thrown when a card merge fails its check after it was written; the re-read is rolled back and run without merges. */
    private class GuardRollback(why: String) : Exception(why)

    /** A guard report waiting for the re-read to be saved. */
    private class GuardReport(val sms: SmsEntity, val kind: String, val extra: List<Pair<String, String?>>)
    private val guardOut = mutableListOf<GuardReport>()
    private val guardEvents = mutableListOf<Pair<String, String>>()
    private var readingChangedPass = 0

    /**
     * 2.9.1: a report of what the re-read guard did for one message, with the masked old and new state
     * (`cleared:verified` or `held:<reason>`, plus key forms, bank class, merge involvement; see ReReadGuard.reportFields).
     * Set by the app to the learning queue with extra report fields; when null, [onShape] gets the kind only.
     */
    var onGuardReport: ((sender: String, bank: String?, body: String, kind: String, extra: List<Pair<String, String?>>) -> Unit)? = null

    /** One group the guard applied, waiting for its card steps and its self-check. */
    private class Applied(
        val ids: List<Long>, val ot: List<TransactionEntity>, val os: List<StatementEntity>,
        val before: List<ReReadGuard.Row>, val after: List<ReReadGuard.Row>,
        val decision: ReReadGuard.Decision.Apply, val ctx: ReReadGuard.Context, val sms: SmsEntity?,
    )

    /** Puts the old reading of a group back exactly as it was (the 2.6 path, also the 2.9.1 roll back of one group). */
    private suspend fun restoreGroup(ids: List<Long>, byId: Map<Long, SmsEntity>, ot: List<TransactionEntity>, os: List<StatementEntity>) {
        for (id in ids) { dao.deleteTxnsForSms(id); dao.deleteStatementsForSms(id) }
        ot.forEach { dao.restoreTxn(it) }
        os.forEach { dao.restoreStatement(it) }
        for (id in ids) {
            val s = byId[id] ?: continue
            dao.setSmsResult(s.id, s.status, s.bank, s.ruleId, s.note)
            dao.clearReadings(s.id)
            pendingOtp.remove(s.id)
        }
    }

    private suspend fun holdGroup(ids: List<Long>, before: List<ReadingGuard.Line>, after: List<ReadingGuard.Line>, now: Long, heldAgain: MutableSet<Long>) {
        val first = ids.minOrNull() ?: return
        heldAgain += first
        dao.insertReading(
            SmsReadingEntity(
                smsId = first, engineVersion = SmsParser.ENGINE_VERSION, createdAt = now,
                keptSummary = ReadingGuard.describe(before),
                newSummary = ReadingGuard.describe(after) + (if (ReadingGuard.losesAccount(before, after)) " · no card or account named" else "") + ReadingGuard.changedFields(before, after).let { if (it.isEmpty()) "" else " (changes: " + it.joinToString(", ") + ")" },
            ),
        )
    }

    private fun queueGuardReport(
        sms: SmsEntity?, before: List<ReReadGuard.Row>, after: List<ReReadGuard.Row>, d: ReReadGuard.Decision, ctx: ReReadGuard.Context,
        aliasTargets: Set<String>, failure: String? = null,
    ) {
        val sm = sms ?: return
        val kind = if (d is ReReadGuard.Decision.Keep && !d.review && d.reason == ReReadGuard.Reason.SOFT) {
            "softchange:" + ReReadGuard.changedFields(before, after).joinToString(",").take(60)
        } else ReReadGuard.outcomeKind(d, failure)
        val rule = sm.ruleId?.let { if (it.startsWith("pack:") || it.startsWith("auto-")) it else null }
        val extra = ReReadGuard.reportFields(
            before, after, d, ctx, aliasTarget = before.any { it.cardKey in aliasTargets }, source = sm.source, rule = rule,
        ) + (if (failure != null) listOf("vf" to failure) else emptyList())
        guardOut += GuardReport(sm, kind, extra)
    }

    /**
     * 2.9.1 re-read guard (spec: change logs 6 Dec 11-30, 12-15, 13-30, 14-00, 15-00, 19-30; 7 Dec 00-30, 05-00).
     * For every message (two messages tied by pairing are one group) the stored reading is compared with the new one by
     * ReReadGuard.decide: proven cases are applied, everything else is put back exactly as it was and held (or kept silently for
     * date / merchant only). Applied changes then pass card steps (planned and checked first) and a self-check of the stored rows;
     * a group that fails is rolled back and held. A failure after a card merge was written rolls back the whole re-read
     * ([GuardRollback]); [cardSteps] false is the second run without merges.
     */
    private suspend fun guardChanges(
        all: List<SmsEntity>, oldTxns: Map<Long, List<TransactionEntity>>, oldStmts: Map<Long, List<StatementEntity>>,
        oldCards: List<CardEntity>, cardSteps: Boolean,
    ) {
        val now = System.currentTimeMillis()
        val newTxns = dao.allTxns().filter { it.smsId != null && !it.inferred }.groupBy { it.smsId!! }
        val newStmts = dao.allStatements().filter { it.smsId > 0 }.groupBy { it.smsId }
        // Groups of messages tied together by pairing, in the old or the new reading.
        val parent = HashMap<Long, Long>()
        fun find(x: Long): Long { var r = x; while ((parent[r] ?: r) != r) r = parent[r]!!; return r }
        fun union(a: Long, b: Long) { parent[find(a)] = find(b) }
        for (t in oldTxns.values.flatten() + newTxns.values.flatten()) {
            val owner = t.smsId ?: continue
            parent.putIfAbsent(owner, owner)
            t.pairedSmsId?.let { parent.putIfAbsent(it, it); union(owner, it) }
        }
        val byId = all.associateBy { it.id }
        val oldCardByKey = oldCards.associateBy { it.cardKey }
        val cardsNow = dao.allCards()
        val cardByKey = cardsNow.associateBy { it.cardKey }
        // Known bank = a built-in or rules-file bank name. A name you typed for a sender is not one (2.9.1, 6 Dec 11-30 point 2).
        val knownNames = (BankRules.banks.map { it.name } + com.uaefinancial.tracker.parser.GlobalBanks.all().map { it.name })
            .map { it.trim().lowercase() }.toSet()
        val knownBank: (String) -> Boolean = { it.trim().lowercase() in knownNames }
        val digitKeysByBank = (oldCards + cardsNow).map { it.cardKey }.distinct()
            .filter { com.uaefinancial.tracker.core.CardKeys.formOf(it) == com.uaefinancial.tracker.core.CardKeys.Form.DIGITS }
            .groupBy { com.uaefinancial.tracker.core.CardKeys.bankOf(it) }
        val aliasTargets = dao.cardAliases().map { it.toKey }.toSet()
        // 2.9: the review list is rebuilt on every re-read. A card is only kept when this pass holds the message again.
        val heldAgain = HashSet<Long>()
        val applied = mutableListOf<Applied>()
        val typeMoves = mutableListOf<ReReadGuard.TypeMove>()
        val groups = (oldTxns.keys + oldStmts.keys + newTxns.keys + newStmts.keys).filter { it in byId }.groupBy { find(it) }
        for ((_, ids) in groups) {
            val ot = ids.flatMap { oldTxns[it].orEmpty() }; val os = ids.flatMap { oldStmts[it].orEmpty() }
            val before = rowsOf(ot, os, oldCardByKey)
            if (before.isEmpty()) continue
            val nt = ids.flatMap { newTxns[it].orEmpty() }; val ns = ids.flatMap { newStmts[it].orEmpty() }
            val after = rowsOf(nt, ns, cardByKey)
            val firstSms = ids.minOrNull()?.let { byId[it] }
            val firstBank = firstSms?.bank?.trim()?.lowercase()
            val metas = ids.mapNotNull { readMeta[it] }
            val ctx = ReReadGuard.Context(
                knownBank = knownBank,
                messages = ids.size,
                verifiedRule = metas.isNotEmpty() && metas.size == ids.size && metas.all { it.verifiedRule },
                assumedKey = metas.any { it.assumedKey },
                newCardType = metas.map { it.cardType }.distinct().singleOrNull().orEmpty(),
                bankKeys = after.flatMap { digitKeysByBank[it.bank].orEmpty() }.toSet(),
                keyChangeBank = firstBank != null && firstBank in com.uaefinancial.tracker.parser.ReadingPolicy.keyChangeBanks,
                heldAction = { f -> if (firstBank != null && after.isNotEmpty()) com.uaefinancial.tracker.parser.ReadingPolicy.heldAction(firstBank, f) else null },
                softNewBank = firstBank != null && firstBank in com.uaefinancial.tracker.parser.ReadingPolicy.softNewBanks,
                repairRule = if (after.isEmpty()) ids.all { it in repairIgnored } else metas.size == ids.size && metas.all { it.repairRule },
                untouched = os.isEmpty() && ot.size == 1 && untouched(ot.single(), firstSms),
                accountTwins = os.isEmpty() && ns.isEmpty() && ids.size == 2 && reparseTwins[ids[0]]?.let { setOf(it.purpose, it.debit) == ids.toSet() } == true,
            )
            val d = ReReadGuard.decide(before, after, ctx)
            ReReadGuard.typeMoveOf(before, after, ctx, d)?.let { typeMoves += it }
            when (d) {
                // Nothing differs any more: a card held by an earlier re-read is stale (for example the rules file now applies it).
                ReReadGuard.Decision.Unchanged -> for (id in ids) dao.clearReadings(id)
                // The entry is already gone from the rebuilt rows; the message stays, hidden with the rule's label.
                ReReadGuard.Decision.Remove -> { readingChangedPass++; for (id in ids) dao.clearReadings(id) }
                is ReReadGuard.Decision.Apply -> {
                    // The date is a money field: the stored date and time stay unless the rules file said otherwise.
                    if (d.keepOldTime) {
                        val o = ot.sortedWith(compareBy({ it.type }, { it.amountMinor }, { it.currency }, { it.timestamp }))
                        val n = nt.sortedWith(compareBy({ it.type }, { it.amountMinor }, { it.currency }, { it.timestamp }))
                        if (o.size == n.size) for ((x, y) in o.zip(n)) if (x.timestamp != y.timestamp) dao.setTxnTimestamp(y.id, x.timestamp)
                    }
                    applied += Applied(ids, ot, os, before, after, d, ctx, firstSms)
                }
                is ReReadGuard.Decision.Keep -> {
                    readingChangedPass++
                    queueGuardReport(firstSms, before, after, d, ctx, aliasTargets)
                    restoreGroup(ids, byId, ot, os)
                    if (d.review) holdGroup(ids, linesOf(ot, os), linesOf(nt, ns), now, heldAgain)
                }
            }
        }

        // Card steps, planned and checked before anything is written; groups that fail are rolled back and held, then plan again.
        var pending = applied.toList()
        var plan = ReReadGuard.Plan(emptyList(), emptyMap(), emptySet())
        val failed = HashMap<Applied, String>()
        for (round in 0 until 8) {
            val infos = dao.allCards().associate { c ->
                c.cardKey to ReReadGuard.CardInfo(
                    existedBefore = c.cardKey in oldCardByKey, counted = c.countInSpending,
                    rows = dao.countTxnsForCard(c.cardKey) + dao.countStatementsForCard(c.cardKey), type = c.cardType,
                )
            }
            val moves = pending.flatMap { it.decision.moves }
            plan = if (cardSteps) ReReadGuard.planCardSteps(moves, infos) else ReReadGuard.Plan(emptyList(), infos.mapValues { it.value.counted }, moves.filter { it.op == ReReadGuard.CardOp.ALIAS || it.op == ReReadGuard.CardOp.MERGE }.toSet())
            val target = plan.steps.filter { it.op != ReReadGuard.CardOp.RETIRE_IF_EMPTY }.associate { it.from to it.to }
            val gone = plan.steps.map { it.from }.toSet()
            val bad = HashMap<Applied, String>()
            val cardsRound = cardByKeyNow()
            for (g in pending) {
                if (g.decision.moves.any { it in plan.refused }) { bad[g] = "merge-refused"; continue }
                val stored = rowsOf(g.ids.flatMap { dao.txnsForSmsNow(it) }, g.ids.flatMap { dao.statementsForSmsNow(it) }, cardsRound)
                    .map { r -> val k = target[r.cardKey] ?: r.cardKey; r.copy(cardKey = k, counted = if (k.isBlank()) true else plan.counted[k] ?: r.counted) }
                val expected = g.after.map { r -> r.copy(cardKey = target[r.cardKey] ?: r.cardKey) }
                ReReadGuard.verify(g.before, stored, g.decision, expected) { k -> k in infos && k !in gone }?.let { bad[g] = it }
            }
            if (bad.isEmpty()) break
            for ((g, why) in bad) {
                failed[g] = why
                restoreGroup(g.ids, byId, g.ot, g.os)
                holdGroup(g.ids, linesOf(g.ot, g.os), linesOf(g.ids.flatMap { newTxns[it].orEmpty() }, g.ids.flatMap { newStmts[it].orEmpty() }), now, heldAgain)
            }
            pending = pending.filter { it !in bad }
            if (round == 7) { for (g in pending) { failed[g] = "unsettled"; restoreGroup(g.ids, byId, g.ot, g.os) }; pending = emptyList(); plan = ReReadGuard.Plan(emptyList(), emptyMap(), emptySet()) }
        }

        // Write the card steps.
        for (s in plan.steps) when (s.op) {
            ReReadGuard.CardOp.RETIRE_IF_EMPTY -> retireEmptyCard(s.from, s.to, toIsNew = s.to !in oldCardByKey)
            ReReadGuard.CardOp.ALIAS, ReReadGuard.CardOp.MERGE -> moveCardKey(s.from, s.to)
            ReReadGuard.CardOp.NONE -> Unit
        }

        // Self-check on the stored rows (item 3): money, direction, date, type, key, no duplicate, no orphan, totals.
        val cardsAfter = cardByKeyNow()
        for (g in pending) {
            val stored = rowsOf(g.ids.flatMap { dao.txnsForSmsNow(it) }, g.ids.flatMap { dao.statementsForSmsNow(it) }, cardsAfter)
            val target = plan.steps.filter { it.op != ReReadGuard.CardOp.RETIRE_IF_EMPTY }.associate { it.from to it.to }
            val expected = g.after.map { r -> r.copy(cardKey = target[r.cardKey] ?: r.cardKey) }
            val why = ReReadGuard.verify(g.before, stored, g.decision, expected) { k -> k in cardsAfter } ?: continue
            if (plan.steps.isNotEmpty()) throw GuardRollback("self-check failed after a card step: $why")
            failed[g] = why
            restoreGroup(g.ids, byId, g.ot, g.os)
            holdGroup(g.ids, linesOf(g.ot, g.os), linesOf(g.ids.flatMap { newTxns[it].orEmpty() }, g.ids.flatMap { newStmts[it].orEmpty() }), now, heldAgain)
        }
        for ((g, why) in failed) {
            readingChangedPass++
            queueGuardReport(g.sms, g.before, g.after, g.decision, g.ctx, aliasTargets, failure = why)
        }
        for (g in pending) if (g !in failed) {
            readingChangedPass++
            if (g.decision.by == ReReadGuard.By.ACCOUNT_TWINS && g.before.size == 2) twinsJoined++
            for (id in g.ids) dao.clearReadings(id)   // the change is applied: a card held earlier for it is no longer needed
            if ("card-or-account" in g.decision.changes || "bank" in g.decision.changes) {
                val shown = g.sms?.bank?.trim() ?: continue
                keyChangesByBank[shown] = (keyChangesByBank[shown] ?: 0) + 1
            }
            queueGuardReport(g.sms, g.before, g.after, g.decision, g.ctx, aliasTargets)
        }

        // Card type corrected by a gate-passed rule (item 6): only when every message on that card now reads the new type.
        // The counted setting is never touched, so no total moves.
        for ((key, moves) in typeMoves.groupBy { it.key }) {
            val to = moves.map { it.to }.distinct().singleOrNull() ?: continue
            val card = dao.allCards().firstOrNull { it.cardKey == key } ?: continue
            if (card.cardType != moves.first().from) continue
            val smsOnCard = dao.allTxns().filter { it.cardKey == key }.mapNotNull { it.smsId } + dao.allStatements().filter { it.cardKey == key && it.smsId > 0 }.map { it.smsId }
            if (smsOnCard.isEmpty() || smsOnCard.any { readMeta[it]?.cardType != to }) continue
            dao.updateCard(card.copy(cardType = to))
            guardEvents += "event:card-type|bank=${card.bank.trim()}|from=${moves.first().from}|to=$to" to "card-type|${card.bank.trim()}|${moves.first().from}|$to|${SmsParser.ENGINE_VERSION}"
        }

        // No orphan card (item 3): a card this re-read created that ends with nothing on it is removed (it holds no setting of yours).
        for (c in dao.allCards()) if (c.cardKey !in oldCardByKey &&
            dao.countTxnsForCard(c.cardKey) == 0 && dao.countStatementsForCard(c.cardKey) == 0 &&
            dao.countPlansForCard(c.cardKey) == 0 && dao.countFixedForCard(c.cardKey) == 0 && dao.countCounterpartyForCard(c.cardKey) == 0 &&
            dao.cardAliases().none { it.toKey == c.cardKey }
        ) dao.deleteCard(c.cardKey)

        // 2.9: a card from an earlier re-read that this pass did not hold again is stale (applied, now equal, hidden, or removed).
        for (h in dao.heldReadingsNow()) if (h.smsId !in heldAgain) dao.clearReadings(h.smsId)
    }

    private suspend fun cardByKeyNow(): Map<String, CardEntity> = dao.allCards().associateBy { it.cardKey }

    /**
     * 2.9.1: the same card under a better bank label ("Other ·1234" read as "CBD ·1234"), and the old card has nothing left on it:
     * your plans, fixed payments and transfer links move over, the old card goes. A card this re-read created takes the settings
     * you gave the old one; a card you already had keeps its own. No alias is recorded: a later message from another unknown
     * sender with the same digits is never filed under this bank by the app.
     */
    private suspend fun retireEmptyCard(from: String, to: String, toIsNew: Boolean) {
        val cards = dao.allCards()
        val old = cards.firstOrNull { it.cardKey == from } ?: return
        val new = cards.firstOrNull { it.cardKey == to } ?: return
        if (dao.countTxnsForCard(from) != 0 || dao.countStatementsForCard(from) != 0) return
        if (toIsNew) {
            dao.updateCard(
                new.copy(
                    nickname = old.nickname ?: new.nickname, creditLimitMinor = old.creditLimitMinor ?: new.creditLimitMinor,
                    statementDay = old.statementDay ?: new.statementDay, dueDay = old.dueDay ?: new.dueDay,
                    themeKey = old.themeKey ?: new.themeKey, owner = old.owner ?: new.owner,
                    countInSpending = old.countInSpending, remindersEnabled = old.remindersEnabled, sortOrder = old.sortOrder,
                    archived = old.archived,
                    statementAvailMinor = old.statementAvailMinor ?: new.statementAvailMinor,
                    statementAvailEpochDay = old.statementAvailEpochDay ?: new.statementAvailEpochDay,
                ),
            )
        }
        dao.moveCounterparty(from, to)
        dao.movePlans(from, to)
        dao.moveFixedPayments(from, to)
        dao.repointAliases(from, to)
        dao.deleteCard(from)
    }

    /** Key changes applied during the current re-read, by bank (reported as `event:key-change` once it ends). */
    private val keyChangesByBank = HashMap<String, Int>()

    /**
     * Moves card [from] to [to] for a key change: what you set on the old card (name, limit, days, look, counted or not,
     * whose card) is kept on the new one where the new one has nothing of its own, then [mergeCards] moves the history and
     * records the alias so later readings of the old key land on the new one.
     */
    private suspend fun moveCardKey(from: String, to: String) {
        val cards = dao.allCards()
        val old = cards.firstOrNull { it.cardKey == from }
        val new = cards.firstOrNull { it.cardKey == to }
        if (old == null) { dao.insertCardAlias(CardAliasEntity(from, to)); return }
        if (new == null) {
            dao.insertCard(old.copy(cardKey = to, last4 = com.uaefinancial.tracker.core.CardKeys.last4Of(to)))
        } else {
            dao.updateCard(
                new.copy(
                    nickname = new.nickname ?: old.nickname, creditLimitMinor = new.creditLimitMinor ?: old.creditLimitMinor,
                    statementDay = new.statementDay ?: old.statementDay, dueDay = new.dueDay ?: old.dueDay,
                    themeKey = new.themeKey ?: old.themeKey, owner = new.owner ?: old.owner,
                    countInSpending = old.countInSpending, remindersEnabled = old.remindersEnabled, sortOrder = old.sortOrder,
                    archived = old.archived && new.archived,
                    statementAvailMinor = new.statementAvailMinor ?: old.statementAvailMinor,
                    statementAvailEpochDay = new.statementAvailEpochDay ?: old.statementAvailEpochDay,
                ),
            )
        }
        mergeCards(from, to)
    }

    /**
     * Learning record for your choice on a held message: "choice:keep-mine" tells the weekly review the newer reading was
     * wrong for this bank, "choice:use-new" that it was right. Only the fields that differed (amount, type, currency) and the
     * masked shape are shared, and only if you allowed sharing.
     */
    private suspend fun shareReadingChoice(s: SmsEntity, choice: String) {
        val held = dao.heldReadingsNow().firstOrNull { it.smsId == s.id } ?: return
        val changes = Regex("""\(changes: ([^)]*)\)""").find(held.newSummary)?.groupValues?.get(1)?.replace(", ", ",")?.replace(" ", "-")?.take(60) ?: "unknown"
        runCatching { onShape?.invoke(s.sender, s.bank, s.body, "choice:$choice|changes=$changes", null) }
    }

    /** "Use new": applies the newer reading of one held message. */
    suspend fun useNewReading(smsId: Long): Boolean = lock.withLock {
        val s = dao.smsById(smsId) ?: return@withLock false
        shareReadingChoice(s, "use-new")
        db.withTransaction {
            val o = applyParse(s.id, s.dedupKey, SmsParser.parse(s.sender, s.body, s.receivedAt), s.receivedAt, s.bank)
            if (s.id in pendingOtp && dao.txnsForSmsNow(s.id).isEmpty()) dao.deleteSms(s.id)
            pendingOtp.remove(s.id)
            dao.clearReadings(smsId)
            o
        }
        true
    }

    /** "Keep mine": the reading you have now is saved as your own, so later re-reads never replace it. */
    suspend fun keepCurrentReading(smsId: Long): Boolean = lock.withLock {
        val s = dao.smsById(smsId) ?: return@withLock false
        shareReadingChoice(s, "keep-mine")
        val t = dao.txnsForSmsNow(smsId).firstOrNull()
        val cardType = t?.cardKey?.let { k -> dao.allCards().firstOrNull { it.cardKey == k }?.cardType } ?: CardTypes.CREDIT
        db.withTransaction {
            if (t != null) {
                dao.upsertFixes(
                    listOf(
                        SmsFixEntity(
                            dedupKey = s.dedupKey, type = t.type, amountMinor = t.amountMinor, currency = t.currency,
                            merchant = t.merchant, cardLast4 = t.cardLast4, cardType = cardType, timestamp = t.timestamp,
                        ),
                    ),
                )
            }
            dao.clearReadings(smsId)
        }
        true
    }

    fun heldReadings() = dao.heldReadings()

    // ------------------------------------------------------------ messages from unknown senders (Phase 1d)

    fun openCandidates() = dao.openCandidates()

    fun mutedSenders() = dao.mutedSenders()

    /**
     * Looks at a message from a sender that is not one of your banks. If it could be financial (an amount, not a
     * one-time code) it is kept as a candidate for your review; it is never posted to your ledger from here.
     * Returns true when kept. Open candidates are never removed automatically.
     */
    suspend fun noteUnknown(sender: String, body: String, receivedAt: Long, sentAt: Long?, source: String): Boolean {
        if (!UnknownSenderPolicy.keep) return false
        // A bank you added or unticked is not "unknown": unticked ones were your choice.
        if (SmsParser.anyBankFor(sender) != null) return false
        val screened = CandidateScreen.screen(sender, body, receivedAt) ?: return false
        val senderKey = SmsParser.senderKey(sender)
        if (dao.senderMutedCount(senderKey) > 0) return false
        // A safety cap, so a flood can never bury Needs review: a few per sender, a few hundred in all.
        if (dao.openCandidateCountFor(senderKey) >= MAX_OPEN_PER_SENDER || dao.openCandidateCount() >= MAX_OPEN_TOTAL) return false
        val sent = sentAt?.takeIf { it > 0 }
        val key = SmsKey.of(sender, sent, receivedAt, body)
        if (dao.candidateKnown(key) > 0) return false
        return dao.insertCandidate(
            SmsCandidateEntity(
                dedupKey = key, sender = sender.trim(), senderKey = senderKey, body = body,
                receivedAt = receivedAt, sentAt = sent, source = source,
                kind = screened.kind.name, reading = screened.reading, shapeKey = screened.shapeKey,
                createdAt = System.currentTimeMillis(), state = CAND_OPEN,
            ),
        ) != -1L
    }

    /**
     * "This sender is my bank": adds the sender, then reads every waiting message from it like any other message.
     * Anything the reader cannot read lands in Needs review as usual. Returns how many messages were read.
     */
    suspend fun acceptSender(sender: String, bankName: String): Int {
        val key = SmsParser.senderKey(sender)
        val waiting = dao.openCandidatesFor(key)
        addSender(sender, bankName)
        db.withTransaction {
            for (c in waiting) {
                runCatching { ingestSms(c.sender, c.body, c.receivedAt, c.sentAt, c.source, deferResolve = true) }
                dao.closeCandidate(c.id, CAND_ACCEPTED)
            }
        }
        finishBatch()
        return waiting.size
    }

    /**
     * After the signed rules file starts tracking a sender (or at startup): waiting candidates from a sender that is now
     * a known bank are read like any other bank message. Returns how many were read. Nothing is guessed: the sender
     * only counts when the owner-approved, signed rules file names it.
     */
    suspend fun adoptTrackedCandidates(): Int {
        val waiting = dao.openCandidatesNow().filter { SmsParser.bankFor(it.sender) != null }
        if (waiting.isEmpty()) return 0
        db.withTransaction {
            for (c in waiting) {
                runCatching { ingestSms(c.sender, c.body, c.receivedAt, c.sentAt, c.source, deferResolve = true) }
                dao.closeCandidate(c.id, CAND_ACCEPTED)
            }
        }
        finishBatch()
        return waiting.size
    }

    /**
     * One-time cleanup for phones that already hold unknown-sender messages: every open (waiting, not accepted) one is
     * closed and its screened copy cleared. Accepted and muted senders, their bank entries, ledger rows and the inbox
     * messages are not touched. Returns how many were closed.
     */
    suspend fun closeWaitingUnknownSenders(): Int = dao.closeAllOpenCandidates()

    /**
     * 2.8 spec 12, first start: rows added from an HSBC Live+ statement by 2.7 may carry the place line ("MUSCAT OM OMR/AED .104790419")
     * as their shop name. The PDF text is not kept, so the right name cannot be read again: such rows are only marked "Check this"
     * so you can fix them. Rows you edited (category set by you, a name you changed, a mark already there) are left alone, and an
     * amount, date, card or type is never touched. Returns how many were marked, or -1 when the stmtNamesFlag lever is off.
     */
    suspend fun flagGarbledStatementNames(): Int {
        if (!leverOn(com.uaefinancial.tracker.parser.RulesPack.Lever.STMT_NAMES_FLAG)) return -1
        var n = 0
        for (t in dao.statementRowsWithoutMark(STATEMENT_NOTE)) {
            if (!com.uaefinancial.tracker.core.StatementReader.looksLikePlaceNotShop(t.merchant)) continue
            n += dao.setCheckNoteIfEmpty(t.id, STMT_NAME_NOTE)
        }
        if (n > 0) runCatching { onEvent?.invoke("event:stmt-names-flagged|n=$n", "stmt-names-flagged|$n") }
        return n
    }

    /** A waiting message body from [sender], if one was kept (for the optional share). */
    suspend fun sampleFromCandidates(sender: String): String? =
        dao.openCandidatesFor(SmsParser.senderKey(sender)).firstOrNull()?.body

    /** "Not financial": this one message is dropped (its text is cleared, only its key stays so it isn't offered again). */
    suspend fun dismissCandidate(id: Long) = dao.closeCandidate(id, CAND_DISMISSED)

    /** "Never show this sender": its waiting messages are dropped and later ones are not kept. Can be undone with [unmuteSender]. */
    suspend fun muteSender(sender: String) {
        val key = SmsParser.senderKey(sender)
        db.withTransaction {
            dao.closeCandidatesFor(key, CAND_DISMISSED)
            dao.insertCandidate(
                SmsCandidateEntity(
                    dedupKey = "MUTE|$key", sender = sender.trim(), senderKey = key, body = "",
                    receivedAt = 0, sentAt = null, source = "", kind = "MUTED", reading = null, shapeKey = "",
                    createdAt = System.currentTimeMillis(), state = CAND_MUTED,
                ),
            )
        }
    }

    suspend fun unmuteSender(senderKey: String) = dao.deleteMute(senderKey)

    /** Senders listed at setup that you left unticked: never offered again (same as "Hide this sender"). */
    suspend fun declineSenders(senders: List<String>) { for (s in senders) if (dao.senderMutedCount(SmsParser.senderKey(s)) == 0) muteSender(s) }

    private fun CardType.dbName() = when (this) {
        CardType.CREDIT -> CardTypes.CREDIT
        CardType.DEBIT -> CardTypes.DEBIT
        CardType.ACCOUNT -> CardTypes.ACCOUNT
    }

    /** The card a key stands for after merges ("these two are one card"). */
    suspend fun canonicalKey(key: String): String {
        var k = key
        val aliases = dao.cardAliases().associate { it.fromKey to it.toKey }
        var guard = 0
        while (guard++ < 10) k = aliases[k] ?: break
        return k
    }

    /**
     * 3.0: [canonicalKey], and for a new message whose account is printed another way than the one you have ("6XXX789" for "789")
     * the account you have, when exactly one fits. It is remembered like a merge you made, so re-reads agree.
     */
    private suspend fun knownKey(rawKey: String, bank: String, last4: String?, type: CardType): String {
        val key = canonicalKey(rawKey)
        if (reparsing || key != rawKey || type != CardType.ACCOUNT || last4 == null) return key
        val mine = dao.allCards().filter { it.bank.equals(bank, ignoreCase = true) && it.cardType == CardTypes.ACCOUNT && it.last4 != null }
        if (mine.any { it.cardKey == rawKey }) return key
        val same = com.uaefinancial.tracker.core.CardKeys.sameAccount(last4, mine.mapNotNull { it.last4 }) ?: return key
        val to = mine.singleOrNull { it.last4 == same }?.cardKey ?: return key
        dao.insertCardAlias(CardAliasEntity(rawKey, to))
        return to
    }

    /**
     * Merges card [from] into [to]: its transactions, statements, plans and fixed payments move over, the card is
     * removed, and later messages that would create [from] go to [to]. Returns false if the cards can't be merged.
     * Totals don't change unless the two cards were counted differently (then [to] decides).
     */
    suspend fun mergeCards(from: String, to: String): Boolean = db.withTransaction {
        if (from == to) return@withTransaction false
        val cards = dao.allCards()
        if (cards.none { it.cardKey == from } || cards.none { it.cardKey == to }) return@withTransaction false
        dao.moveTransactions(from, to)
        dao.moveCounterparty(from, to)
        dao.moveStatements(from, to)
        dao.movePlans(from, to)
        dao.moveFixedPayments(from, to)
        dao.repointAliases(from, to)
        dao.insertCardAlias(CardAliasEntity(from, to))
        dao.deleteCard(from)
        true
    }

    /** [nickname] (2.9.1): the product a rule names ("Tabby Card") is shown as the card's name; an existing card keeps yours. */
    private suspend fun ensureCard(key: String, bank: String, last4: String?, type: CardType, nickname: String? = null) {
        dao.insertCard(CardEntity(key, bank, last4, type.dbName(), Spending.defaultCountInSpending(type), nickname = nickname))
    }

    /**
     * One of your cards/accounts that a transfer went to (by last 4 digits), or null. Only an unambiguous match
     * counts: if two of your cards end in the same digits, the app doesn't guess.
     */
    private suspend fun destinationFor(last4: String, fromBank: String): CardEntity? {
        val matches = dao.cardsByLast4(last4)
        return matches.singleOrNull()
            ?: matches.filter { it.cardType == CardTypes.CREDIT && it.owner == null }.singleOrNull()
            ?: matches.filter { it.bank == fromBank }.singleOrNull()
    }

    /** "ENBD credit card ·9940", or your nickname for it. */
    private fun label(c: CardEntity): String = c.nickname?.takeIf { it.isNotBlank() }
        ?: "${c.bank} " + when (c.cardType) { CardTypes.ACCOUNT -> "account"; CardTypes.DEBIT -> "debit card"; else -> "credit card" } + " ·${c.last4 ?: "????"}"

    /** Where a standing-instruction message goes when no debit message explains it: found from the balance gap. */
    private class Placement(val cardKey: String, val last4: String?, val timestamp: Long, val residualMinor: Long, val notify: Boolean)

    private suspend fun applyTransaction(
        smsId: Long, dedupKey: String, r: ParseResult.Transaction,
        placement: Placement? = null, pairOnly: Boolean = false,
    ): IngestOutcome {
        var t = r.txn
        // A reference number read as an amount: never let one message break a Sync or a re-read.
        if (t.amount.abs() >= Decimal("100000000000")) {
            dao.setSmsResult(smsId, SmsStatus.FAILED, t.bank, r.ruleId, "The amount looked wrong")
            return IngestOutcome.FAILED
        }
        // 2.9.1: a rule that names a product instead of digits ("Tabby Card") files the reading under that product's own key,
        // never under the bank's shared "Bank ·????" key and never under an account the app would assume.
        val product = if (placement == null && t.cardLast4 == null) SmsParser.packRuleById(r.ruleId)?.productName else null
        // 2.9.1: true when the card or account below is filled in by the app, not read from the message (the re-read guard holds those).
        var assumedKey = placement != null
        // 2.9.1 "Which account?": what the message itself names, and the account the app would have guessed (never filed, only offered).
        val read0 = r.txn
        val walletIncoming = isAggBank(read0.bank)
        val hadRowBefore = reparsing && smsId in reparseHadRow
        var shortcutLast4: String? = null
        // 3.0: FAB's other message for this money names the account (or this is that message). That beats the account an entry already
        // has, unless you set another account, amount or currency on this message yourself.
        val twin = (if (placement == null && !pairOnly) twinOf(smsId, r.ruleId) else null)?.takeIf { w ->
            t.cardLast4 == null || t.cardLast4 == w.last4
        }
        val saysPurpose = twin != null && twin.purpose == smsId
        if (twin != null && t.cardLast4 == null) t = t.copy(cardLast4 = twin.last4, cardType = CardType.ACCOUNT)
        // A re-read of a message that names no account: the entry stays on the account it already has (the only one at the time, your
        // answer, or its other message). Without this a second account at the bank would take the account off every older entry.
        if (reparsing && placement == null && product == null && r.ruleId != FIX_RULE && r.ruleId != SI_RULE && t.cardLast4 == null &&
            (t.accountNotNamed || t.cardType == CardType.ACCOUNT || (t.type == TxnType.PAYMENT && t.cardType == CardType.CREDIT))
        ) {
            val had = reparseRow[smsId]?.takeIf { it.cardLast4 != null && it.bank.equals(t.bank, ignoreCase = true) }
            val on = had?.cardKey?.let { k -> dao.allCards().firstOrNull { it.cardKey == k } }
            if (had != null && on != null && canonicalKey(cardKeyOf(t.bank, had.cardLast4)) == on.cardKey) {
                t = t.copy(cardLast4 = had.cardLast4, cardType = runCatching { CardType.valueOf(on.cardType) }.getOrDefault(t.cardType))
                assumedKey = true
            }
        }
        // The SMS doesn't name the account (e.g. some bill payments): the app does not guess. Pairing first, then it asks (see below).
        if (placement != null) {
            t = t.copy(cardLast4 = placement.last4, cardType = CardType.ACCOUNT, timestamp = placement.timestamp)
        } else if (t.cardLast4 == null && t.accountNotNamed && product == null) {
            dao.cardsOfBank(t.bank, CardTypes.ACCOUNT).singleOrNull()?.let {
                t = t.copy(cardLast4 = it.last4, cardType = CardType.ACCOUNT)
                if (it.last4 != null) { assumedKey = true; shortcutLast4 = it.last4 }
            }
        }
        // No pattern found a merchant (it would read "Card purchase"): the small on-device reader may fill it, only with words that
        // are in the message, and the row is marked "Check this" so you confirm it. Never for a rule-read or fixed transaction.
        var guessedMerchant = false
        if (r.ruleId != FIX_RULE && t.auto && t.type == TxnType.PURCHASE &&
            t.merchant in com.uaefinancial.tracker.core.ReadingGaps.placeholderMerchants && prefs?.aiMerchantFill != false
        ) {
            dao.smsBody(smsId)?.let { b ->
                com.uaefinancial.tracker.intel.MessageIntel.merchantFallback(b)?.let { m -> t = t.copy(merchant = m); guessedMerchant = true }
            }
        }
        val amountForPair = Money.toMinor(t.amount)
        // "Standing instructions ... processed" does not name the account. It belongs with a debit message for the same
        // amount if exactly one account has one; otherwise it waits (Needs review) until the balances place it.
        if (r.ruleId == SI_RULE && placement == null) {
            val day = 24 * 60 * 60 * 1000L
            val groupRules = BankRules.banks.flatMap { it.rules }.filter { it.pairGroup == "fab-transfer" && !it.namesDestination }.map { it.id }
            val keys = dao.pairCandidates(t.bank, amountForPair, groupRules, r.ruleId, t.timestamp - day, t.timestamp + day, t.timestamp)
                .mapNotNull { it.cardKey }.distinct()
            if (keys.size == 1) {
                val c = dao.allCards().firstOrNull { it.cardKey == keys[0] }
                t = t.copy(cardLast4 = c?.last4, cardType = CardType.ACCOUNT)
                assumedKey = true
                shortcutLast4 = null   // paired with the debit message: that message named the account
            } else if (pairOnly) {
                dao.setSmsResult(smsId, SmsStatus.TRANSACTION, t.bank, r.ruleId, "Already counted from the debit message")
                return IngestOutcome.DUPLICATE
            } else {
                dao.setSmsResult(smsId, SmsStatus.FAILED, t.bank, r.ruleId, SI_PENDING_NOTE)
                parkedStanding = true
                return IngestOutcome.FAILED
            }
        }
        // A card payment that doesn't say which card ("You have made a credit repayment of AED 80.74"): your only
        // credit card at that bank, if you have exactly one.
        if (t.cardLast4 == null && t.type == TxnType.PAYMENT && t.cardType == CardType.CREDIT && product == null) {
            dao.cardsOfBank(t.bank, CardTypes.CREDIT).singleOrNull()?.last4?.let { t = t.copy(cardLast4 = it); assumedKey = true; shortcutLast4 = it }
        }
        // No card/account number: bank-account money goes on a "Bank ·????" account (not counted as spending by
        // default); anything else has no card, like a typed entry.
        // If the message doesn't name the account but you have exactly one account at that bank, it is that one
        // (no second "Bank ·????" account).
        if (t.cardLast4 == null && (t.accountNotNamed || t.cardType == CardType.ACCOUNT) && product == null) {
            dao.cardsOfBank(t.bank, CardTypes.ACCOUNT).singleOrNull { it.last4 != null }?.last4?.let { t = t.copy(cardLast4 = it); assumedKey = true; shortcutLast4 = it }
        }
        // 2.9.1 wallet texts are secondary: join the bank's row when exactly one fits; never count on their own, never open an account.
        if (placement == null && r.ruleId != FIX_RULE && walletIncoming && !hadRowBefore && walletSecondary &&
            leverOn(com.uaefinancial.tracker.parser.RulesPack.Lever.CROSS_SOURCE_MERGE) &&
            com.uaefinancial.tracker.core.Pairing.walletMoneyOut(t.type)
        ) {
            val me = dao.smsById(smsId)
            if (me != null) {
                val w = 10 * 60 * 1000L
                val cands = dao.walletCandidates(amountForPair, t.currency, t.type.name, me.receivedAt - w, me.receivedAt + w, smsId)
                    .filter { o ->
                        !isAggBank(o.bank) &&
                            (o.cardLast4 == null || t.cardLast4 == null || o.cardLast4 == t.cardLast4) &&
                            (!realMerchant(o.merchant) || !realMerchant(t.merchant) || merchantSimilarity(o.merchant, t.merchant) >= 0.5) &&
                            !rowHasWallet(o)
                    }
                val step = com.uaefinancial.tracker.core.Pairing.walletStep(cands.size)
                if (step == com.uaefinancial.tracker.core.Pairing.WalletStep.MERGE) {
                    val o = cands[0]
                    // Card, account, bank and balance stay the bank's; the wallet's real merchant name is used; money never changes.
                    val merchant = if (realMerchant(t.merchant)) t.merchant else o.merchant
                    dao.mergeWallet(o.id, merchant, CategoryRules.merchantKey(merchant), o.timestamp)
                    passTouched += smsId
                    dao.setSmsResult(smsId, SmsStatus.TRANSACTION, t.bank, r.ruleId, "Same transaction as #${o.id} (merged)")
                    return IngestOutcome.MERGED
                }
                if (step == com.uaefinancial.tracker.core.Pairing.WalletStep.AMBIGUOUS) {
                    passTouched += smsId
                    dao.setSmsResult(smsId, SmsStatus.WAITING, t.bank, r.ruleId, WAIT_AMBIGUOUS_NOTE)
                    return IngestOutcome.IGNORED
                }
                // No bank message yet (3.0: a wallet text never counts alone, whatever card it names).
                passTouched += smsId
                dao.setSmsResult(smsId, SmsStatus.WAITING, t.bank, r.ruleId, WAIT_NOTE)
                return IngestOutcome.IGNORED
            }
        }
        // 2.9.1 "Which account?" (pairing was tried above for pairs, below for the same money from another source). The message reads right
        // but names no account or card: it is not filed under an unnamed or a guessed account. Rows a re-read already has are left alone.
        val askKind: String? = if (placement != null || r.ruleId == FIX_RULE) null else com.uaefinancial.tracker.core.Pairing.note(
            com.uaefinancial.tracker.core.Pairing.ask(
                namedByMessage = read0.cardLast4 != null, cardType = read0.cardType, accountNotNamed = read0.accountNotNamed, type = read0.type,
                hasProduct = product != null, isWallet = walletIncoming, alreadyFiled = hadRowBefore, enabled = whichAccountPrompt,
            ),
        )
        var needsAnswer = askKind != null && (t.cardLast4 == null || shortcutLast4 != null)
        if (needsAnswer) {
            // Pairing first: the other half of a transfer (a debit message that names the account) supplies it when exactly one account fits.
            val pairedKey = partnerAccountKey(r.ruleId, t.bank, amountForPair, t.timestamp)
            if (pairedKey != null) {
                val c = dao.allCards().firstOrNull { it.cardKey == pairedKey && it.last4 != null }
                if (c != null) {
                    t = t.copy(cardLast4 = c.last4, cardType = CardType.ACCOUNT)
                    assumedKey = true; shortcutLast4 = null; needsAnswer = false
                }
            }
        }
        if (needsAnswer) {
            // "Use this account for similar messages from this bank": your earlier answer for the same rule (off unless you ticked it).
            val saved = prefs?.whichDefaults?.firstOrNull { it.substringBefore('|') == r.ruleId }?.substringAfter('|')
            val chosen = saved?.let { k -> dao.allCards().firstOrNull { it.cardKey == k && it.last4 != null && it.bank.equals(t.bank, ignoreCase = true) && !it.archived } }
            if (chosen != null) {
                t = t.copy(cardLast4 = chosen.last4, cardType = when (chosen.cardType) { CardTypes.ACCOUNT -> CardType.ACCOUNT; CardTypes.DEBIT -> CardType.DEBIT; else -> CardType.CREDIT })
                assumedKey = true; shortcutLast4 = null; needsAnswer = false
            }
        }
        val rawKey = com.uaefinancial.tracker.core.CardKeys.forReading(t.bank, t.cardLast4, product, t.accountNotNamed || t.cardType == CardType.ACCOUNT)
        val key = rawKey?.let { knownKey(it, t.bank, t.cardLast4, t.cardType) }
        if (key != null && !needsAnswer) ensureCard(key, t.bank, t.cardLast4, t.cardType, nickname = product)
        if (reparsing) readMeta[smsId] = SmsParser.packRuleById(r.ruleId).let { ReadMeta(t.cardType.dbName(), assumedKey, it?.verifiedCorrection == true, it?.repair == true) }
        val card = key?.let { k -> dao.allCards().firstOrNull { it.cardKey == k } }
        val aed = Money.toAedMinor(t.amount, t.currency, rates)
        val amountMinor = Money.toMinor(t.amount)
        val availMinor = t.availableLimit?.let { Money.toMinor(it) }

        // A transfer to one of your own cards is a payment to that card (never spending); name it after the card.
        val to = t.toLast4
        val dest = to?.let { destinationFor(it, t.bank) }
        val counterpartyKey = dest?.takeIf { it.cardType == CardTypes.CREDIT && it.owner == null && it.cardKey != key }?.cardKey
        if (dest != null && t.merchant == SmsParser.transferLabel(to)) {
            t = t.copy(merchant = (if (counterpartyKey != null) "Payment to " else "Transfer to ") + label(dest))
        }
        val merchantKey = CategoryRules.merchantKey(t.merchant)

        // 3.0: the other message of this payment or bill already has its entry: they become one. The message that says what it was for
        // gives the name, type, time and category; the one that names the account gives the account and the balance.
        val twinRow = if (twin == null || key == null) null else dao.txnsForSmsNow(if (saysPurpose) twin.debit else twin.purpose).singleOrNull()
            ?.takeIf { it.pairedSmsId == null && it.amountMinor == Money.toMinor(t.amount) && it.currency == t.currency && (it.cardKey == key || it.cardKey == null) }
        if (twinRow != null) {
            val type = if (saysPurpose) t.type.name else twinRow.type
            val merchant = if (saysPurpose) t.merchant else twinRow.merchant
            val mk = CategoryRules.merchantKey(merchant)
            // Your own category stays; when both messages have one, the one on the bill or payment.
            val chosen = if (!saysPurpose && twinRow.categoryUserSet) null else dao.overrideFor(dedupKey)
            dao.joinAccountTwin(
                id = twinRow.id, smsId = smsId, type = type, merchant = merchant, merchantKey = mk, cardKey = key!!, cardLast4 = t.cardLast4,
                counterpartyKey = if (saysPurpose) counterpartyKey else twinRow.counterpartyKey,
                availableLimitMinor = twinRow.availableLimitMinor ?: t.availableLimit?.let { Money.toMinor(it) },
                timestamp = if (saysPurpose) t.timestamp else twinRow.timestamp,
                categoryId = if (chosen != null) chosen.categoryId else if (twinRow.categoryUserSet || !saysPurpose) twinRow.categoryId
                    else resolveCategory(null, mk, merchant, t.type, twinRow.amountMinor),
                categoryUserSet = chosen != null || twinRow.categoryUserSet,
            )
            dao.setSmsResult(smsId, SmsStatus.TRANSACTION, t.bank, r.ruleId, "Same transaction as #${twinRow.id} (merged)")
            return IngestOutcome.MERGED
        }

        // Two SMS for one transfer (e.g. FAB "Outward Remittance Debit" + "funds transfer processed"): merge.
        // Only a message that names the destination pairs with one that doesn't (never two transfers with each other).
        // 2.8 (lever `pairs`, spec 7.1): a pack rule may declare a pair group too. Built-in (FAB) pairs work exactly as before.
        val pairsOn = leverOn(com.uaefinancial.tracker.parser.RulesPack.Lever.PAIRS)
        val packRule = if (pairsOn) SmsParser.packRuleById(r.ruleId) else null
        val rule = BankRules.ruleById(r.ruleId) ?: packRule
        val group = rule?.pairGroup
        // A generic "amount debited" SMS (PURCHASE, e.g. an EMI) can be the same money as a transfer SMS.
        if (twin == null && rule != null && group != null && key != null && placement == null && (t.type == TxnType.TRANSFER_OUT || t.type == TxnType.PURCHASE)) {
            val hasTo = rule.namesDestination
            val groupRules = (BankRules.banks.flatMap { it.rules } + (if (pairsOn) SmsParser.packRuleIdsInGroup(group).mapNotNull { SmsParser.packRuleById(it) } else emptyList()))
                .filter { it.pairGroup == group && it.namesDestination != hasTo }
                .map { it.id }.distinct()
            // The remittance SMS carries only a date (possibly the next value date), so allow up to a day apart.
            // A pack pair uses its own window (pairWindowMinutes).
            val window = if (packRule != null) packRule.pairWindowMinutes.coerceIn(1, 1440) * 60 * 1000L else 24 * 60 * 60 * 1000L
            val other = dao.findTransferPair(key, amountMinor, groupRules, r.ruleId, t.timestamp - window, t.timestamp + window, t.timestamp)
                // Pack pairs (spec 7.2/7.4): same currency, and two real merchant names must agree.
                ?.takeIf { o -> packRule == null || (o.currency == t.currency && (!realMerchant(o.merchant) || !realMerchant(t.merchant) || merchantSimilarity(o.merchant, t.merchant) >= 0.5)) }
            if (other != null) {
                dao.mergePair(
                    id = other.id,
                    smsId = smsId,
                    // Prefer the text that names the destination ("Payment to ENBD credit card ·1234").
                    // A pack pair also keeps a real merchant over a placeholder.
                    merchant = if (packRule != null && !realMerchant(t.merchant) && realMerchant(other.merchant)) other.merchant
                    else if (packRule != null && realMerchant(t.merchant) && !realMerchant(other.merchant)) t.merchant
                    else if (t.toLast4 != null) t.merchant else other.merchant,
                    counterpartyKey = other.counterpartyKey ?: counterpartyKey,
                    availableLimitMinor = other.availableLimitMinor ?: availMinor,
                    // The "processed" SMS has the exact time; the remittance only a date.
                    timestamp = if (packRule != null) minOf(t.timestamp, other.timestamp) else if (hasTo) t.timestamp else other.timestamp,
                    // Once a transfer SMS explains a debit, it's a transfer (not spending).
                    type = if (t.type == TxnType.TRANSFER_OUT || other.type == TxnType.TRANSFER_OUT.name) TxnType.TRANSFER_OUT.name else other.type,
                )
                dao.setSmsResult(smsId, SmsStatus.TRANSACTION, t.bank, r.ruleId, "Same transfer as transaction #${other.id} (merged)")
                if (packRule != null || other.ruleId?.startsWith("pack:") == true) {
                    dao.clearCheckNoteIf(other.id, UNPAIRED_NOTE)
                    if (!reparsing) runCatching { reportMerge(smsId, "pair", other, t.merchant, t.cardLast4, availMinor) }
                }
                return IngestOutcome.MERGED
            }
            // The real debit message for a transfer that was placed from its standing-instruction message: it replaces
            // that row (never both).
            if (!hasTo && placement == null) {
                val inferred = dao.findInferred(key, amountMinor, t.timestamp - 3 * window, t.timestamp + 3 * window, t.timestamp)
                if (inferred != null) {
                    // Same time as when the two messages pair up the other way round: the standing-instruction message's own
                    // time (so a re-read of everything ends exactly where the live message did).
                    val siTime = inferred.smsId?.let { dao.smsById(it) }?.let { m ->
                        (SmsParser.parse(m.sender, m.body, m.receivedAt) as? ParseResult.Transaction)?.txn?.timestamp
                    } ?: inferred.timestamp
                    dao.replaceInferred(inferred.id, smsId, siTime, availMinor)
                    dao.setSmsResult(smsId, SmsStatus.TRANSACTION, t.bank, r.ruleId, "Same transfer as transaction #${inferred.id} (replaces the one placed from the standing-instruction message)")
                    return IngestOutcome.MERGED
                }
            }
        }

        // 2.8 `needsTwin` (spec 16.5): this message counts only together with a transfer-out message for the same money.
        val twinRule = SmsParser.packRuleById(r.ruleId)?.takeIf { it.needsTwin && leverOn(com.uaefinancial.tracker.parser.RulesPack.Lever.NEEDS_TWIN) }
        if (twinRule != null && placement == null) {
            val w = twinRule.twinWindowMinutes.coerceIn(1, 10_080) * 60 * 1000L
            val twin = dao.findTwinTransfer(t.bank, amountMinor, t.currency, t.timestamp - w, t.timestamp + w, t.timestamp)
            if (twin == null) {
                dao.setSmsResult(smsId, SmsStatus.FAILED, t.bank, r.ruleId, NEEDS_TWIN_NOTE)
                return IngestOutcome.FAILED
            }
            dao.setPaired(twin.id, smsId)
            dao.setSmsResult(smsId, SmsStatus.TRANSACTION, t.bank, r.ruleId, "Same transfer as transaction #${twin.id} (merged)")
            if (!reparsing) runCatching { reportMerge(smsId, "twin", twin, t.merchant, t.cardLast4, availMinor) }
            return IngestOutcome.MERGED
        }
        // 2.8 (lever `crossSourceMerge`, spec 7.2/7.3): the same money as an SMS and as an app notification is one row,
        // even when the notification comes from a wallet app (another "bank"). Exactly one candidate, or nothing is merged.
        if (placement == null && r.ruleId != FIX_RULE && leverOn(com.uaefinancial.tracker.parser.RulesPack.Lever.CROSS_SOURCE_MERGE)) {
            val me = dao.smsById(smsId)
            if (me != null) {
                val w = 10 * 60 * 1000L
                val incomingNotif = me.source == SmsSource.NOTIF
                val agg = SmsParser.aggregatorBanks + "wallet"
                fun isAgg(b: String) = b.trim().lowercase() in agg
                // 2.9.1: an account the app would only have guessed is not a name: the other message must supply it.
                val myLast4 = if (needsAnswer) null else t.cardLast4
                val keptApart = undonePartners(dedupKey)
                val cands = dao.crossSourceCandidates(amountMinor, t.currency, t.type.name, me.receivedAt - w, me.receivedAt + w, if (incomingNotif) 1 else 0, smsId)
                    .filter { o ->
                        (keptApart.isEmpty() || o.smsId?.let { dao.smsById(it)?.dedupKey } !in keptApart) &&
                        (o.bank.equals(t.bank, ignoreCase = true) || isAgg(o.bank) || isAgg(t.bank)) &&
                            (!needsAnswer || o.cardLast4 != null) &&
                            (o.cardLast4 == null || myLast4 == null || o.cardLast4 == myLast4) &&
                            (!realMerchant(o.merchant) || !realMerchant(t.merchant) || merchantSimilarity(o.merchant, t.merchant) >= 0.5) &&
                            (o.counterpartyKey == null || counterpartyKey == null || o.counterpartyKey == counterpartyKey)
                    }
                if (cands.size == 1) {
                    val o = cands[0]
                    // Card or account from the side that names one (a bank over a wallet); merchant from a real name (the
                    // wallet's when both have one); balance from the side that has it; the earliest time. Money never changes.
                    val takeMine = myLast4 != null && (o.cardLast4 == null || (isAgg(o.bank) && !isAgg(t.bank)))
                    val mineAgg = isAgg(t.bank)
                    val merchant = when {
                        realMerchant(t.merchant) && !realMerchant(o.merchant) -> t.merchant
                        realMerchant(t.merchant) && realMerchant(o.merchant) && mineAgg && !isAgg(o.bank) -> t.merchant
                        else -> o.merchant
                    }
                    dao.mergeTwin(
                        id = o.id, smsId = smsId, merchant = merchant, merchantKey = CategoryRules.merchantKey(merchant),
                        bank = if (takeMine) t.bank else o.bank,
                        cardKey = if (takeMine) key else o.cardKey, cardLast4 = if (takeMine) t.cardLast4 else o.cardLast4,
                        availableLimitMinor = o.availableLimitMinor ?: availMinor, timestamp = minOf(o.timestamp, t.timestamp),
                    )
                    // The wallet's own card entry made just for this money is removed when it is left empty (never one you named).
                    for (k in listOfNotNull(o.cardKey, key).distinct()) {
                        val c = dao.allCards().firstOrNull { it.cardKey == k } ?: continue
                        if (isAgg(c.bank) && c.nickname == null && dao.countTxnsForCard(k) == 0 && dao.countStatementsForCard(k) == 0) dao.deleteCard(k)
                    }
                    dao.setSmsResult(smsId, SmsStatus.TRANSACTION, t.bank, r.ruleId, "Same transaction as #${o.id} (merged)")
                    if (!reparsing) runCatching { reportMerge(smsId, "twin", o, t.merchant, t.cardLast4, availMinor) }
                    return IngestOutcome.MERGED
                }
                if (cands.size > 1 && !reparsing) runCatching { onShape?.invoke(me.sender, me.bank, me.body, "merged:ambiguous|n=${cands.size}", null) }
            }
        }

        if (needsAnswer) {
            // Not saved to any account: it waits in Needs review as "Which account?" / "Which card?" and is in no total until you answer.
            passTouched += smsId
            dao.setSmsResult(smsId, SmsStatus.FAILED, t.bank, r.ruleId, askKind)
            parkedStanding = true
            return IngestOutcome.FAILED
        }

        val override = dao.overrideFor(dedupKey)
        // Check: the amount read must be written in the message (user fixes are checked by the user).
        val amountNote = if (r.ruleId == FIX_RULE) null else dao.smsBody(smsId)?.let { b ->
            if (com.uaefinancial.tracker.core.Checks.amountAppearsIn(SmsParser.normalizeBody(b), amountMinor)) null
            else "The amount (${t.currency} ${Money.fromMinor(amountMinor).toPlainString()}) isn't written in the message: check it."
        }
        // Completeness: a part of the message that fell back to a default (no merchant, no card) is marked, never hidden.
        val gaps = if (r.ruleId == FIX_RULE) emptyList()
        else (if (guessedMerchant) listOf("merchant-guess") else emptyList()) + com.uaefinancial.tracker.core.ReadingGaps.of(t)
        val gaps2 = gaps + (if (t.inferred == SmsParser.DIRECTION_FROM_BALANCE_INFERRED) listOf("direction-from-balance") else emptyList())
        // A pack-pair message counted on its own (its other half not here yet) is marked Check this until the pair merges.
        val unpaired = packRule?.checkUntilPaired == true && group != null && key != null && placement == null
        val checkNote = amountNote ?: if (gaps2.isNotEmpty()) "gap:" + gaps2.joinToString(",") else if (unpaired) UNPAIRED_NOTE else null
        // Spends on a card you pay for someone else go to the Family category (unless you chose another).
        val family = card?.owner == CardOwner.FAMILY && t.type == TxnType.PURCHASE && override == null
        val entity =
            TransactionEntity(
                smsId = smsId, source = "SMS", timestamp = t.timestamp, bank = t.bank,
                cardLast4 = t.cardLast4, cardKey = key, merchant = t.merchant,
                amountMinor = amountMinor, currency = t.currency,
                amountAedMinor = aed?.first, fxEstimated = aed?.second ?: false,
                type = t.type.name, availableLimitMinor = availMinor,
                ruleId = r.ruleId, counterpartyKey = counterpartyKey,
                merchantKey = merchantKey,
                categoryId = if (family) CategoryRules.FAMILY else resolveCategory(dedupKey, merchantKey, t.merchant, t.type, amountMinor),
                categoryUserSet = override != null,
                checkNote = checkNote,
                inferred = placement != null,
            )
        val newId = dao.insertTxn(entity)
        availMinor?.let { noteBalance(t.bank, t.cardLast4, t.currency, t.timestamp, it) }
        // 2.9.1: a wallet text that was waiting for this bank message joins this row (exactly one fits; otherwise nothing is merged).
        if (!walletIncoming && placement == null && walletSecondary && com.uaefinancial.tracker.core.Pairing.walletMoneyOut(t.type) &&
            leverOn(com.uaefinancial.tracker.parser.RulesPack.Lever.CROSS_SOURCE_MERGE)
        ) bindWaitingWallet(newId, smsId, t, amountMinor)
        // 2.9.1: money that was waiting for "Which account?" and is the other half of this row (same transfer) joins it.
        if (twin == null && !walletIncoming && placement == null && whichAccountPrompt) bindWaitingQuestion(newId, smsId, t, amountMinor, merchantKey)
        // 3.0: the bill or card payment that was waiting for this debit joins it now.
        if (twin != null && !saysPurpose && !reparsing) dao.smsById(twin.purpose)?.takeIf { it.status == SmsStatus.FAILED }?.let { w ->
            applyParse(w.id, w.dedupKey, SmsParser.parse(w.sender, w.body, w.receivedAt), w.receivedAt, w.bank)
        }
        // 2.8 `needsTwin`: a "now on its way" message that was waiting for this transfer joins it now (nearest one only).
        if (t.type == TxnType.TRANSFER_OUT && leverOn(com.uaefinancial.tracker.parser.RulesPack.Lever.NEEDS_TWIN)) bindWaitingTwin(newId, t.bank, amountMinor, t.currency, t.timestamp)
        if (entity.categoryId == CategoryRules.OTHER && !entity.categoryUserSet && !reparsing) onOtherMerchant?.invoke(entity.merchant, t.type)
        if (!reparsing && (placement == null || placement.notify)) synchronized(fresh) { fresh += entity }
        val note = if (aed == null) "No exchange rate for ${t.currency}: add one in More → Currency and export" else null
        dao.setSmsResult(smsId, SmsStatus.TRANSACTION, t.bank, r.ruleId, note ?: if (placement != null) SI_PLACED_NOTE else null)
        return IngestOutcome.TRANSACTION
    }

    /**
     * Places every waiting "standing instructions processed" message (see core/StandingGap) from the balances of the
     * bank's accounts. Safe to run any number of times: it first takes back what it placed before and decides again from
     * the saved messages, so the result depends only on what is stored. A real debit message that has arrived since
     * has already replaced its row (that row is no longer marked as placed).
     */
    private suspend fun resolveStanding() {
        val pending = dao.pendingStanding(SI_RULE, SI_PENDING_NOTE_PREFIX)
        val placedBefore = dao.inferredTxns().mapNotNull { it.smsId }.toSet()
        val ids = (pending.map { it.id } + placedBefore).distinct()
        if (ids.isEmpty()) return
        dao.deleteInferredFor(ids)
        class Item(val sms: SmsEntity, val parsed: ParseResult.Transaction)
        val items = ids.mapNotNull { id ->
            val sms = dao.smsById(id) ?: return@mapNotNull null
            val p = SmsParser.parse(sms.sender, sms.body, sms.receivedAt) as? ParseResult.Transaction ?: return@mapNotNull null
            if (p.ruleId != SI_RULE) null else Item(sms, p)
        }
        for ((group, list) in items.groupBy { it.parsed.txn.bank to it.parsed.txn.currency }) {
            val accounts = dao.accountTxns(group.first, group.second).filter { it.cardKey != null }.groupBy { it.cardKey!! }
                .map { (k, v) -> StandingGap.Account(k, v.map { StandingGap.Entry(it.id, it.timestamp, it.type, it.amountMinor, it.availableLimitMinor) }) }
            val waiting = list.map { StandingGap.Standing(it.sms.id, it.parsed.txn.timestamp, Money.toMinor(it.parsed.txn.amount)) }
            // Placed and already-counted ones first, so a payee's history is complete before a waiting one is judged.
            val outcomes = StandingGap.resolve(accounts, waiting).sortedBy { it is StandingGap.Outcome.Unplaced }
            for (o in outcomes) {
                val item = list.first { it.sms.id == o.standingId }
                val sms = item.sms
                when (o) {
                    is StandingGap.Outcome.AlreadyCounted -> applyTransaction(sms.id, sms.dedupKey, item.parsed, pairOnly = true)
                    is StandingGap.Outcome.Place -> {
                        val last4 = dao.allCards().firstOrNull { it.cardKey == o.accountKey }?.last4
                        applyTransaction(
                            sms.id, sms.dedupKey, item.parsed,
                            placement = Placement(o.accountKey, last4, o.timestamp, o.residualMinor, notify = sms.id !in placedBefore),
                        )
                    }
                    is StandingGap.Outcome.Unplaced -> {
                        // A standing instruction repeats from the same account: if at least two earlier ones to the same payee were
                        // settled (by a debit message or by the balances) and all came from one account, this one did too.
                        val same = recurringAccount(item.sms, item.parsed.txn, group.first, group.second)
                        if (same != null) {
                            val last4 = dao.allCards().firstOrNull { it.cardKey == same }?.last4
                            applyTransaction(
                                sms.id, sms.dedupKey, item.parsed,
                                placement = Placement(same, last4, item.parsed.txn.timestamp, 0L, notify = sms.id !in placedBefore),
                            )
                            dao.setSmsResult(sms.id, SmsStatus.TRANSACTION, group.first, SI_RULE, SI_RECURRING_NOTE)
                        } else {
                            val t = item.parsed.txn
                            val what = "${t.currency} ${t.amount.toPlainString()} to ${t.merchant}"
                            val why = if (o.why == StandingGap.Why.AMBIGUOUS) "the messages fit more than one account, so the app can't tell which."
                            else "no account's balances show it yet. It is placed automatically if a later message settles it."
                            dao.setSmsResult(sms.id, SmsStatus.FAILED, t.bank, SI_RULE, "$SI_PENDING_NOTE_PREFIX ($what): $why")
                        }
                    }
                }
            }
        }
    }

    /** The one account that paid at least two earlier, settled standing instructions to the same payee; null if none or if they disagree. */
    private suspend fun recurringAccount(self: SmsEntity, txn: com.uaefinancial.tracker.parser.ParsedTransaction, bank: String, currency: String): String? {
        val counts = HashMap<String, Int>()
        for (m in dao.smsByRuleDone(SI_RULE)) {
            if (m.id == self.id || m.note == SI_RECURRING_NOTE) continue
            val p = SmsParser.parse(m.sender, m.body, m.receivedAt) as? ParseResult.Transaction ?: continue
            if (p.txn.bank != bank || p.txn.currency != currency || p.txn.merchant != txn.merchant || p.txn.toLast4 != txn.toLast4) continue
            val key = dao.txnsForSmsNow(m.id).firstOrNull()?.cardKey ?: continue
            counts[key] = (counts[key] ?: 0) + 1
        }
        return counts.keys.singleOrNull()?.takeIf { counts.values.sum() >= 2 }
    }

    private suspend fun applyParse(smsId: Long, dedupKey: String, r: ParseResult, receivedAt: Long, bank: String?): IngestOutcome {
        dao.deleteTxnsForSms(smsId)
        dao.deleteStatementsForSms(smsId)
        dao.unpairSms(smsId)
        // Your own reading of this SMS (Needs review → Fix) beats anything the app works out.
        dao.fixFor(dedupKey)?.let { fix -> return applyFix(smsId, dedupKey, fix, bank ?: "Bank", r) }
        return when (r) {
            is ParseResult.Transaction -> applyTransaction(smsId, dedupKey, r)
            is ParseResult.Statement -> storeStatement(smsId, receivedAt, r.statement, r.ruleId)
            is ParseResult.Ignored -> {
                if (reparsing && r.repair) repairIgnored += smsId
                if (!r.store) {
                    // An old SMS that a newer rule now recognises as OTP. During a re-read it is only deleted at the
                    // end, and only if nothing had been read from it (a stored transaction is never deleted by this).
                    if (reparsing) { dao.setSmsResult(smsId, SmsStatus.IGNORED, r.bank, null, r.reason); pendingOtp += smsId }
                    else dao.deleteSms(smsId)
                    IngestOutcome.OTP_SKIPPED
                } else {
                    dao.setSmsResult(smsId, SmsStatus.IGNORED, r.bank, null, r.reason)
                    IngestOutcome.IGNORED
                }
            }
            is ParseResult.Failed -> {
                dao.setSmsResult(smsId, SmsStatus.FAILED, r.bank, null, r.reason)
                IngestOutcome.FAILED
            }
            ParseResult.NotBank -> {
                dao.setSmsResult(smsId, SmsStatus.IGNORED, null, null, "This sender is no longer one of your bank senders")
                IngestOutcome.NOT_BANK
            }
        }
    }

    /** Saves a statement (read by the app or fixed by you) and marks the message as a statement. */
    private suspend fun storeStatement(smsId: Long, receivedAt: Long, s: ParsedStatement, ruleId: String?): IngestOutcome {
        val key = knownKey(cardKeyOf(s.bank, s.cardLast4), s.bank, s.cardLast4, s.cardType)
        ensureCard(key, s.bank, s.cardLast4, s.cardType)
        if (reparsing) readMeta[smsId] = ReadMeta(s.cardType.dbName(), false, SmsParser.packRuleById(ruleId)?.verifiedCorrection == true, false)
        dao.insertStatement(
            StatementEntity(
                smsId = smsId, receivedAt = receivedAt, bank = s.bank, cardLast4 = s.cardLast4, cardKey = key,
                balanceMinor = Money.toMinor(s.statementBalance),
                minimumDueMinor = s.minimumDue?.let { Money.toMinor(it) },
                currency = s.currency, dueDateEpochDay = s.dueDate.toEpochDay(),
                statementDateEpochDay = s.statementDate?.toEpochDay(),
            ),
        )
        dao.setSmsResult(smsId, SmsStatus.STATEMENT, s.bank, ruleId, null)
        return IngestOutcome.STATEMENT
    }

    private suspend fun applyFix(smsId: Long, dedupKey: String, fix: SmsFixEntity, bank: String, reading: ParseResult? = null): IngestOutcome {
        if (fix.type == FIX_IGNORE) {
            dao.setSmsResult(smsId, SmsStatus.IGNORED, bank, null, "You marked this as not a transaction")
            return IngestOutcome.IGNORED
        }
        if (fix.type == FIX_STATEMENT) {
            // Your own statement reading: the fields are packed in "merchant" ("stmt-fix;min=<minor>;due=<epoch day>;stmt=<epoch day>").
            val f = fix.merchant.split(';').drop(1).mapNotNull { it.split('=', limit = 2).takeIf { p -> p.size == 2 }?.let { p -> p[0] to p[1] } }.toMap()
            val due = f["due"]?.toLongOrNull()
            if (due == null) {
                dao.setSmsResult(smsId, SmsStatus.FAILED, bank, null, "The statement fix could not be read")
                return IngestOutcome.FAILED
            }
            val st = ParsedStatement(
                bank = bank, cardLast4 = fix.cardLast4, cardType = CardType.CREDIT, statementBalance = Money.fromMinor(fix.amountMinor),
                minimumDue = f["min"]?.toLongOrNull()?.let { Money.fromMinor(it) }, currency = fix.currency,
                dueDate = CalendarDate.ofEpochDay(due), statementDate = f["stmt"]?.toLongOrNull()?.let { CalendarDate.ofEpochDay(it) }, auto = false,
            )
            return storeStatement(smsId, fix.timestamp, st, FIX_RULE)
        }
        val type = runCatching { TxnType.valueOf(fix.type) }.getOrDefault(TxnType.PURCHASE)
        val cardType = runCatching { CardType.valueOf(fix.cardType) }.getOrDefault(CardType.CREDIT)
        val whole = ParsedTransaction(
            bank = bank, cardLast4 = fix.cardLast4, cardType = cardType, merchant = fix.merchant,
            amount = Money.fromMinor(fix.amountMinor), currency = fix.currency, type = type,
            timestamp = fix.timestamp, dateFromSms = true,
        )
        // Only the fields you confirmed are yours; the rest follow the current reading of the message.
        val locked = fix.lockedFields.split(',').map { it.trim() }.toSet()
        val read = (reading as? ParseResult.Transaction)?.txn
        val txn = if ("ALL" in locked || read == null) whole else read.copy(
            type = if ("TYPE" in locked) whole.type else read.type,
            amount = if ("AMOUNT" in locked) whole.amount else read.amount,
            currency = if ("CURRENCY" in locked) whole.currency else read.currency,
            merchant = if ("MERCHANT" in locked) whole.merchant else read.merchant,
            cardLast4 = if ("CARD" in locked) whole.cardLast4 else read.cardLast4,
            cardType = if ("CARD" in locked) whole.cardType else read.cardType,
            timestamp = if ("TIME" in locked) whole.timestamp else read.timestamp,
            dateFromSms = if ("TIME" in locked) true else read.dateFromSms,
        )
        return applyTransaction(smsId, dedupKey, ParseResult.Transaction(txn, FIX_RULE))
    }

    /**
     * The fields you changed from what the reader says; only these are protected. If the reader has no reading, or
     * you say "not a transaction", or you changed nothing (you confirmed it), the whole reading is yours ("ALL").
     */
    private fun lockedFieldsFor(
        sms: SmsEntity, type: TxnType?, amountMinor: Long, currency: String, merchant: String,
        cardLast4: String?, cardType: CardType, timestamp: Long,
    ): String {
        val read = (SmsParser.parse(sms.sender, sms.body, sms.receivedAt) as? ParseResult.Transaction)?.txn
        if (type == null || read == null) return "ALL"
        val d = mutableListOf<String>()
        if (read.type != type) d += "TYPE"
        if (Money.toMinor(read.amount) != amountMinor) d += "AMOUNT"
        if (!read.currency.equals(currency, ignoreCase = true)) d += "CURRENCY"
        if (!read.merchant.trim().equals(merchant.trim(), ignoreCase = true)) d += "MERCHANT"
        if (read.cardLast4 != cardLast4?.trim()?.takeIf { it.isNotEmpty() } || read.cardType != cardType) d += "CARD"
        if (read.timestamp != timestamp) d += "TIME"
        return if (d.isEmpty()) "ALL" else d.joinToString(",")
    }

    /**
     * Saves your reading of an SMS the app couldn't read (or read wrongly), then applies it. [type] null means
     * "not a transaction": the SMS is ignored from now on.
     */
    suspend fun saveFix(
        smsId: Long, type: TxnType?, amountMinor: Long, currency: String, merchant: String,
        cardLast4: String?, cardType: CardType, timestamp: Long, applyToSimilar: Boolean = false,
    ): FixResult = lock.withLock {
        val sms = dao.smsById(smsId) ?: return@withLock FixResult(IngestOutcome.FAILED, 0)
        val locked = lockedFieldsFor(sms, type, amountMinor, currency, merchant, cardLast4, cardType, timestamp)
        // What the app read before your fix, for the learning record ("unread", or the type it had guessed).
        val wasRead = runCatching { SmsParser.parse(sms.sender, sms.body, sms.receivedAt) }.getOrNull()
            .let { r -> if (r is ParseResult.Transaction) r.txn.type.name else if (r is ParseResult.Statement) "STATEMENT" else "unread" }
        val outcome = db.withTransaction {
            dao.upsertFixes(
                listOf(
                    SmsFixEntity(
                        dedupKey = sms.dedupKey, type = type?.name ?: FIX_IGNORE, amountMinor = amountMinor,
                        currency = currency.uppercase(), merchant = merchant.trim().ifEmpty { "Transaction" },
                        cardLast4 = cardLast4?.trim()?.takeIf { it.isNotEmpty() }, cardType = cardType.name, timestamp = timestamp,
                        lockedFields = locked,
                    ),
                ),
            )
            applyParse(sms.id, sms.dedupKey, SmsParser.parse(sms.sender, sms.body, sms.receivedAt), sms.receivedAt, sms.bank ?: sms.sender)
        }
        // A fix you made teaches the app: offer the masked shape with what you said it is (only if you allowed it).
        runCatching { onShape?.invoke(sms.sender, sms.bank, sms.body, "fixed:" + (type?.name ?: "NOT_A_TRANSACTION") + "|was=" + wasRead + "|card=" + cardType.name, merchant) }
        // Remember (or forget) this fix as a template, then read the other unread messages from this bank again.
        prefs?.let { p ->
            val keys = p.learnedFixKeys
            val wanted = applyToSimilar && canLearn(sms, type, amountMinor, merchant, cardLast4, cardType)
            if (wanted != (sms.dedupKey in keys)) p.learnedFixKeys = if (wanted) keys + sms.dedupKey else keys - sms.dedupKey
        }
        loadLearned()
        var similar = 0
        if (applyToSimilar) {
            val bank = sms.bank ?: sms.sender
            db.withTransaction {
                for (o in dao.failedSmsList()) {
                    if (o.id == sms.id || (o.bank ?: o.sender) != bank) continue
                    val r = applyParse(o.id, o.dedupKey, SmsParser.parse(o.sender, o.body, o.receivedAt), o.receivedAt, o.bank)
                    if (r != IngestOutcome.FAILED) similar++
                }
            }
        }
        FixResult(outcome, similar)
    }

    /**
     * Saves your reading of an SMS as a card statement / payment due notice. Kept like any other fix (survives re-reads and
     * backups); it is never learned for "similar messages" (a new bank wording goes to the rules file instead).
     */
    /** The masked message export (see learn/MaskedExport): one row per stored message, with what the app decided it was. */
    suspend fun maskedExportText(): String {
        val cardTypes = dao.allCards().associate { it.cardKey to it.cardType }
        val rows = ArrayList<com.uaefinancial.tracker.learn.MaskedExport.Row>()
        var unsafe = 0; var otp = 0
        val allTxns = dao.allTxns()
        val txnByPairedSms = allTxns.filter { it.pairedSmsId != null }.associateBy { it.pairedSmsId!! }
        val txnById = allTxns.associateBy { it.id }
        for (sms in dao.allSms()) {
            if (sms.status == SmsStatus.IGNORED && sms.ruleId?.contains("otp", ignoreCase = true) == true) { otp++; continue }
            val bank = com.uaefinancial.tracker.learn.Learning.publicBankName(sms.sender, sms.bank)
            val txn = dao.txnsForSmsNow(sms.id).firstOrNull()
            // Local file only (never sent): every ordinary word stays, so a shape shows what decided the reading. Amounts, card and
            // account numbers, other digits, dates, links, emails and the merchant name are replaced.
            val m = com.uaefinancial.tracker.parser.Masker.mask(sms.body, bank, merchant = txn?.merchant, keepWords = true)
            if (!m.safe) { unsafe++; continue }
            val fixed = dao.fixFor(sms.dedupKey) != null
            val stmt = if (txn == null) dao.statementsForSmsNow(sms.id).firstOrNull() else null
            val kind = when {
                txn != null -> txn.type
                stmt != null -> "STATEMENT"
                sms.status == SmsStatus.IGNORED -> "NOT_TXN"
                // Counted as part of another message's transaction (the debit message and the standing-instruction message of one transfer).
                sms.status == SmsStatus.TRANSACTION -> "MERGED"
                else -> "UNREAD"
            }
            val instrument = when {
                txn != null -> cardTypes[txn.cardKey] ?: "unknown"
                stmt != null -> cardTypes[stmt.cardKey] ?: "unknown"
                else -> "unknown"
            }
            val label = bank ?: com.uaefinancial.tracker.learn.Learning.publicSender(sms.sender)?.let { "Other ($it)" } ?: "Other"
            // The reader's answers on the REAL text, computed here so a measurement never has to rebuild a message from its shape.
            fun answer(r: com.uaefinancial.tracker.parser.ParseResult?): String = when (r) {
                null -> "error"
                is com.uaefinancial.tracker.parser.ParseResult.Transaction -> r.txn.type.name
                is com.uaefinancial.tracker.parser.ParseResult.Statement -> "STATEMENT"
                // Say why nothing was read (an ignore rule's public label, or the result type), so a miss can be traced from the export.
                is com.uaefinancial.tracker.parser.ParseResult.Ignored -> "none:" + r.reason.replace(Regex("[\\s\\t]+"), " ").take(40)
                else -> "none:" + r::class.simpleName
            }
            val nowResult = runCatching { SmsParser.parse(sms.sender, sms.body, sms.receivedAt) }.getOrNull()
            val genericResult = runCatching { SmsParser.parseAsBank("Unknown Test Bank", sms.body, sms.receivedAt) }.getOrNull()
            val now = answer(nowResult)
            val generic = answer(genericResult)
            // 2.8 spec 13: where a merged message went, and whether the app's reading and the generic reader agree.
            val mergedTxn = if (txn == null && sms.status == SmsStatus.TRANSACTION) {
                txnByPairedSms[sms.id] ?: Regex("""#(\d+) \(merged\)""").find(sms.note.orEmpty())?.groupValues?.get(1)?.toLongOrNull()?.let { txnById[it] }
            } else null
            val mergeKind = if (mergedTxn == null) com.uaefinancial.tracker.learn.MaskedExport.MERGE_NONE
                else com.uaefinancial.tracker.learn.MaskedExport.mergeKindOf(sms.note, SmsParser.packRuleById(sms.ruleId)?.needsTwin == true)
                    .let { if (it == com.uaefinancial.tracker.learn.MaskedExport.MERGE_NONE) com.uaefinancial.tracker.learn.MaskedExport.MERGE_PAIR else it }
            val appRead = (nowResult as? com.uaefinancial.tracker.parser.ParseResult.Transaction)?.txn
            val genRead = (genericResult as? com.uaefinancial.tracker.parser.ParseResult.Transaction)?.txn
            val appAmount = txn?.amountMinor ?: appRead?.let { Money.toMinor(it.amount) }
            val appMerchant = txn?.merchant ?: appRead?.merchant
            val counted = txn ?: mergedTxn
            val isTransfer = counted != null && (counted.type == TxnType.TRANSFER_OUT.name || counted.type == TxnType.TRANSFER_IN.name)
            rows += com.uaefinancial.tracker.learn.MaskedExport.Row(
                m.shape, label, kind, com.uaefinancial.tracker.learn.MaskedExport.directionOf(kind), instrument,
                com.uaefinancial.tracker.learn.MaskedExport.sourceOf(sms.ruleId, fixed), now, generic,
                sms.status, (sms.note ?: "").replace(Regex("\\d"), "#").take(90),
                mergedInto = mergedTxn?.id, mergeKind = mergeKind,
                amountCheck = com.uaefinancial.tracker.learn.MaskedExport.amountCheck(appAmount, genRead?.let { Money.toMinor(it.amount) }),
                merchantCheck = com.uaefinancial.tracker.learn.MaskedExport.merchantCheck(appMerchant, genRead?.merchant),
                day = java.time.Instant.ofEpochMilli(sms.receivedAt).atZone(java.time.ZoneId.systemDefault()).toLocalDate().toString(),
                transferTxnId = if (isTransfer) counted?.id else null,
            )
        }
        return com.uaefinancial.tracker.learn.MaskedExport.render(rows, unsafe, otp)
    }

    suspend fun saveStatementFix(
        smsId: Long, totalMinor: Long, minimumMinor: Long?, currency: String, dueEpochDay: Long, statementEpochDay: Long?, cardLast4: String?,
    ): FixResult = lock.withLock {
        val sms = dao.smsById(smsId) ?: return@withLock FixResult(IngestOutcome.FAILED, 0)
        val wasRead = runCatching { SmsParser.parse(sms.sender, sms.body, sms.receivedAt) }.getOrNull()
            .let { r -> if (r is ParseResult.Transaction) r.txn.type.name else if (r is ParseResult.Statement) "STATEMENT" else "unread" }
        val packed = "stmt-fix;min=" + (minimumMinor ?: "") + ";due=$dueEpochDay;stmt=" + (statementEpochDay ?: "")
        val outcome = db.withTransaction {
            dao.upsertFixes(
                listOf(
                    SmsFixEntity(
                        dedupKey = sms.dedupKey, type = FIX_STATEMENT, amountMinor = totalMinor, currency = currency.uppercase(),
                        merchant = packed, cardLast4 = cardLast4?.trim()?.takeIf { it.isNotEmpty() }, cardType = CardType.CREDIT.name,
                        timestamp = sms.receivedAt, lockedFields = "ALL",
                    ),
                ),
            )
            applyParse(sms.id, sms.dedupKey, SmsParser.parse(sms.sender, sms.body, sms.receivedAt), sms.receivedAt, sms.bank ?: sms.sender)
        }
        // What was wrong: the message had no due date (or no reading), and you said it is a statement. Masked shape only, if you allowed it.
        runCatching { onShape?.invoke(sms.sender, sms.bank, sms.body, "fixed:STATEMENT|was=$wasRead|card=" + CardType.CREDIT.name, null) }
        prefs?.let { p -> if (sms.dedupKey in p.learnedFixKeys) p.learnedFixKeys = p.learnedFixKeys - sms.dedupKey }
        loadLearned()
        FixResult(outcome, 0)
    }

    /**
     * You decided: every standing-instruction message still waiting in Needs review (no debit message, no balance
     * evidence) is money that left [cardKey]. Each is saved as your own reading (a fix), so it is kept across re-reads.
     * Returns how many were counted.
     */
    suspend fun countWaitingStandingOn(cardKey: String): Int = lock.withLock {
        ensureLearned()
        val card = dao.allCards().firstOrNull { it.cardKey == cardKey && it.cardType == CardTypes.ACCOUNT } ?: return@withLock 0
        var n = 0
        db.withTransaction {
            for (sms in dao.pendingStanding(SI_RULE, SI_PENDING_NOTE_PREFIX)) {
                if ((sms.bank ?: sms.sender) != card.bank) continue
                val p = SmsParser.parse(sms.sender, sms.body, sms.receivedAt) as? ParseResult.Transaction ?: continue
                val t = p.txn
                if (t.amount.abs() >= Decimal("100000000000")) continue
                dao.upsertFixes(listOf(SmsFixEntity(
                    dedupKey = sms.dedupKey, type = TxnType.TRANSFER_OUT.name, amountMinor = Money.toMinor(t.amount),
                    currency = t.currency, merchant = t.merchant, cardLast4 = card.last4, cardType = CardType.ACCOUNT.name,
                    timestamp = t.timestamp,
                )))
                if (applyParse(sms.id, sms.dedupKey, ParseResult.NotBank, sms.receivedAt, sms.bank) != IngestOutcome.FAILED) n++
            }
        }
        n
    }

    /**
     * 2.9.1 "Which account?" / "Which card?": what Needs review shows for money that names no account or card. [options] are your
     * accounts (or cards) at that bank; [suggestedKey] is the one the app would have guessed (the only one), preselected.
     * Amount, direction, date and bank only: the payee text is not part of it.
     */
    data class WhichInfo(
        val smsId: Long, val isCard: Boolean, val bank: String, val amountMinor: Long, val currency: String, val moneyIn: Boolean,
        val receivedAt: Long, val ruleId: String?, val options: List<CardEntity>, val suggestedKey: String?,
    )

    suspend fun whichInfo(sms: SmsEntity): WhichInfo? {
        if (sms.status != SmsStatus.FAILED || sms.note?.startsWith(WHICH_PREFIX) != true) return null
        val t = (SmsParser.parse(sms.sender, sms.body, sms.receivedAt) as? ParseResult.Transaction)?.txn ?: return null
        val isCard = sms.note == WHICH_CARD
        val bank = sms.bank ?: t.bank
        val options = dao.allCards().filter {
            it.bank.equals(bank, ignoreCase = true) && it.last4 != null && !it.archived &&
                (if (isCard) it.cardType != CardTypes.ACCOUNT else it.cardType == CardTypes.ACCOUNT)
        }
        return WhichInfo(
            sms.id, isCard, bank, Money.toMinor(t.amount), t.currency, t.type == TxnType.REFUND || t.type == TxnType.TRANSFER_IN,
            sms.receivedAt, sms.ruleId, options, options.singleOrNull()?.cardKey,
        )
    }

    /** One line for a waiting wallet text ("AED 45.00 · SOME CAFE"); stays on the phone. */
    suspend fun walletLine(sms: SmsEntity): String? {
        val t = (SmsParser.parse(sms.sender, sms.body, sms.receivedAt) as? ParseResult.Transaction)?.txn ?: return null
        return "${t.currency} ${t.amount.toPlainString()} · ${t.merchant}"
    }

    /**
     * Your answer to "Which account?": the chosen account or card (by [cardKey]), or a new one by its last digits ([newLast4]).
     * Saved as your own fix of the card field only (so it survives every re-read and a backup); the amount, direction and date
     * stay what the message says. [similar] also remembers the choice for later messages of the same rule at this bank (off by default).
     * Returns false when the answer could not be used.
     */
    suspend fun answerWhich(smsId: Long, cardKey: String?, newLast4: String?, similar: Boolean): Boolean = lock.withLock {
        ensureLearned()
        val sms = dao.smsById(smsId) ?: return@withLock false
        if (sms.status != SmsStatus.FAILED || sms.note?.startsWith(WHICH_PREFIX) != true) return@withLock false
        val t = (SmsParser.parse(sms.sender, sms.body, sms.receivedAt) as? ParseResult.Transaction)?.txn ?: return@withLock false
        val isCard = sms.note == WHICH_CARD
        val chosen = cardKey?.let { k -> dao.allCards().firstOrNull { it.cardKey == k && it.last4 != null } }
        val last4 = chosen?.last4 ?: newLast4?.trim()?.takeIf { Regex("""\d{3,4}""").matches(it) } ?: return@withLock false
        val type = chosen?.cardType?.let { ct -> runCatching { CardType.valueOf(ct) }.getOrNull() } ?: if (isCard) CardType.CREDIT else CardType.ACCOUNT
        db.withTransaction {
            dao.upsertFixes(
                listOf(
                    SmsFixEntity(
                        dedupKey = sms.dedupKey, type = t.type.name, amountMinor = Money.toMinor(t.amount), currency = t.currency.uppercase(),
                        merchant = t.merchant.trim().ifEmpty { "Transaction" }, cardLast4 = last4, cardType = type.name, timestamp = t.timestamp,
                        lockedFields = "CARD",
                    ),
                ),
            )
            if (similar && sms.ruleId != null) {
                val key = chosen?.cardKey ?: com.uaefinancial.tracker.core.CardKeys.of(sms.bank ?: t.bank, last4)
                prefs?.let { p -> p.whichDefaults = p.whichDefaults.filterNot { it.substringBefore('|') == sms.ruleId }.toSet() + "${sms.ruleId}|$key" }
            }
            applyParse(sms.id, sms.dedupKey, SmsParser.parse(sms.sender, sms.body, sms.receivedAt), sms.receivedAt, sms.bank ?: sms.sender)
            if (similar && sms.ruleId != null) {
                // The other waiting messages of the same rule at this bank take the same answer.
                for (o in dao.failedSmsList()) {
                    if (o.id == sms.id || o.ruleId != sms.ruleId || o.note?.startsWith(WHICH_PREFIX) != true || (o.bank ?: o.sender) != (sms.bank ?: sms.sender)) continue
                    applyParse(o.id, o.dedupKey, SmsParser.parse(o.sender, o.body, o.receivedAt), o.receivedAt, o.bank)
                }
            }
        }
        true
    }

    /** What saving a fix did: its own outcome, and how many other messages in Needs review it also read. */
    data class FixResult(val outcome: IngestOutcome, val similar: Int)

    /** What the smart reader makes of an SMS: used to pre-fill the Fix form. */
    /**
     * Compares the small on-device model with what the verified rules concluded, for every read message, and stores
     * the result in [AiCheckEntity]. Advisory only: it reads transactions and writes nothing but ai_checks, so the
     * ledger is the same with it on or off. Returns how many messages the model clearly disagrees with the rules on.
     */
    suspend fun updateSecondOpinions(): Int {
        if (prefs?.aiSecondOpinion == false) { dao.clearAiChecks(); return 0 }
        return withContext(Dispatchers.Default) {
            val txnBySms = dao.allTxns().filter { it.smsId != null && !it.inferred }.groupBy { it.smsId!! }
            val stmtSms = dao.allStatements().map { it.smsId }.toSet()
            val now = System.currentTimeMillis()
            val rows = ArrayList<AiCheckEntity>()
            for (s in dao.smsForReparse()) {
                val rule: com.uaefinancial.tracker.intel.Label = when {
                    txnBySms[s.id] != null ->
                        com.uaefinancial.tracker.intel.Label.of(runCatching { TxnType.valueOf(txnBySms[s.id]!!.first().type) }.getOrDefault(TxnType.PURCHASE))
                    s.id in stmtSms -> com.uaefinancial.tracker.intel.Label.STATEMENT
                    else -> continue
                }
                val body = SmsParser.normalizeBody(s.body)
                val top = com.uaefinancial.tracker.intel.MessageIntel.top(body) ?: continue
                val v = com.uaefinancial.tracker.intel.MessageIntel.secondOpinion(body, rule)
                rows += AiCheckEntity(s.id, rule.name, top.first.name, (top.second * 100).toInt(), v.name, now)
            }
            db.withTransaction { dao.pruneAiChecks(); dao.upsertAiChecks(rows) }
            rows.count { it.verdict == "DISAGREE" }
        }
    }

    fun aiDisagreements() = dao.aiDisagreements()
    fun aiVerdictCounts() = dao.aiVerdictCounts()

    fun guess(sms: SmsEntity): ParsedTransaction? {
        val bank = sms.bank ?: sms.sender
        val body = SmsParser.normalizeBody(sms.body)
        val read = (runCatching { com.uaefinancial.tracker.parser.SmartParser.read(bank, body, sms.receivedAt) }.getOrNull() as? ParseResult.Transaction)?.txn
        // Not readable as a whole: still offer what it does say (amount, currency, digits, a likely kind) rather than a blank form.
        return read ?: runCatching { com.uaefinancial.tracker.parser.SmartParser.suggest(bank, body, sms.receivedAt) }.getOrNull()
    }

    /**
     * The model's suggestion for a message the rules could not read (null when it is off, or finds nothing usable).
     * Shown beside the Fix form; it never saves anything by itself.
     */
    suspend fun aiSuggestion(sms: SmsEntity): com.uaefinancial.tracker.intel.Suggestion? {
        return withContext(Dispatchers.Default) {
            runCatching { com.uaefinancial.tracker.intel.MessageIntel.suggest(sms.bank ?: sms.sender, sms.body, sms.receivedAt) }.getOrNull()
        }
    }

    // -------------------------------------------------------------- cards you add by hand

    /** Adds a card or account by hand (e.g. before its first SMS arrives, or a family member's card). Returns its key. */
    suspend fun addCard(bank: String, last4: String?, type: CardType, nickname: String?, family: Boolean): String {
        val key = cardKeyOf(bank.trim(), last4?.trim()?.takeIf { it.isNotEmpty() })
        ensureCard(key, bank.trim(), last4?.trim()?.takeIf { it.isNotEmpty() }, type)
        dao.setCardOwner(key, if (family) CardOwner.FAMILY else null)
        if (!nickname.isNullOrBlank()) {
            val c = dao.allCards().first { it.cardKey == key }
            dao.updateCardProfile(key, nickname.trim(), c.creditLimitMinor, c.statementDay, c.dueDay, c.remindersEnabled)
        }
        return key
    }

    /** Deletes a card only when nothing is recorded on it (e.g. added by mistake). Returns false otherwise. */
    suspend fun deleteEmptyCard(key: String): Boolean = db.withTransaction {
        if (dao.countTxnsForCard(key) > 0 || dao.allStatements().any { it.cardKey == key }) return@withTransaction false
        dao.deleteCard(key)
        true
    }

    companion object {
        const val FIX_IGNORE = "IGNORE"
        const val FIX_STATEMENT = "STATEMENT"
        const val FIX_RULE = "fixed-by-you"
        /** The FAB "standing instructions ... processed" rule (names the payee, not the account). */
        /** 2.9.1: the note of money that names no account or card: it waits in Needs review and is in no total until you answer. */
        const val WHICH_PREFIX = "Which "
        const val WHICH_ACCOUNT = "Which account?"
        const val WHICH_CARD = "Which card?"
        /** 2.9.1: a wallet text waiting for the bank message (status WAITING): not counted. */
        const val WAIT_NOTE = "Waiting for the bank message. Not counted."
        const val WAIT_AMBIGUOUS_NOTE = "More than one bank message could match, so none was joined. Not counted."
        private const val TEN_MINUTES = 10 * 60 * 1000L
        const val SI_RULE = "fab-standing-instruction"
        const val SI_PENDING_NOTE_PREFIX = "Money left one of your accounts"
        const val SI_PENDING_NOTE = "$SI_PENDING_NOTE_PREFIX, but the messages can't tell which one or when yet. It is placed automatically if a later message settles it; otherwise check your statement and use Fix."
        const val SI_RECURRING_NOTE = "Placed on the account that paid the same standing instruction before (at least two earlier ones agree). Use Fix if it is wrong."
        /** Check-this mark of a pack-pair message counted on its own (cleared when its other half merges). */
        const val UNPAIRED_NOTE = "gap:unpaired"
        /** The note every row added from a statement PDF carries (see addStatementLines). */
        const val STATEMENT_NOTE = "From statement PDF"
        /** 2.8 spec 12: Check-this mark of a statement row whose saved shop name is really the place line. */
        const val STMT_NAME_NOTE = "gap:stmt-name"
        /** 2.8 `needsTwin` (spec 16.5): the message waits in Needs review until its transfer-out message is there. */
        const val NEEDS_TWIN_NOTE = "Waiting for the transfer message this one belongs to: it counts only together with it, never on its own."
        const val SI_PLACED_NOTE = "Placed from the standing-instruction message: no debit message arrived. Account and time come from your balances."
    }

    /** The category a typed entry would get. */
    suspend fun categoryFor(e: ManualEntry): Long? =
        resolveCategory(null, CategoryRules.merchantKey(e.description), e.description, e.type, Money.toMinor(e.amount))

    /** [cardKey] and [categoryId]: chosen in the full form; otherwise worked out from the entry. */
    suspend fun addManual(entry: ManualEntry, timestamp: Long = System.currentTimeMillis(), cardKey: String? = null, categoryId: Long? = null) {
        // Attach to a known card if the last 4 digits match exactly one card.
        val card = cardKey?.let { k -> dao.allCards().firstOrNull { it.cardKey == k } } ?: entry.cardLast4?.let { dao.cardsByLast4(it).singleOrNull() }
        val aed = Money.toAedMinor(entry.amount, entry.currency, rates)
        val merchantKey = CategoryRules.merchantKey(entry.description)
        val chosen = categoryId?.takeIf { CategoryRules.canHaveCategory(entry.type) }
        dao.insertTxn(
            TransactionEntity(
                smsId = null, source = "MANUAL", timestamp = timestamp,
                bank = card?.bank ?: "Manual", cardLast4 = card?.last4 ?: entry.cardLast4,
                cardKey = card?.cardKey, merchant = entry.description,
                amountMinor = Money.toMinor(entry.amount), currency = entry.currency,
                amountAedMinor = aed?.first, fxEstimated = aed?.second ?: false, type = entry.type.name,
                merchantKey = merchantKey,
                categoryId = chosen ?: resolveCategory(null, merchantKey, entry.description, entry.type, Money.toMinor(entry.amount)),
                categoryUserSet = chosen != null,
            ),
        )
    }

    // -------------------------------------------------------- categories

    /**
     * Sets a transaction's category. For SMS transactions the choice is remembered per SMS (survives Re-parse).
     * With [applyToMerchant], the app also learns "this merchant = this category" for the past and future.
     */
    /** Told when you change a category (for the optional learning report); set by the app. */
    var onCategory: ((sender: String?, bank: String, body: String?, merchant: String, type: TxnType, fromId: Long?, toId: Long, all: Boolean) -> Unit)? = null

    suspend fun setCategory(t: TransactionEntity, categoryId: Long, applyToMerchant: Boolean) = db.withTransaction {
        val fromId = t.categoryId
        val sms = t.smsId?.let { dao.smsById(it) }
        runCatching {
            onCategory?.invoke(sms?.sender, t.bank, sms?.body, t.merchant, runCatching { TxnType.valueOf(t.type) }.getOrDefault(TxnType.PURCHASE), fromId, categoryId, applyToMerchant)
        }
        dao.setTxnCategory(t.id, categoryId)
        t.smsId?.let { dao.dedupKeyOf(it) }?.let { dao.upsertOverrides(listOf(TxnOverrideEntity(it, categoryId))) }
        val type = runCatching { TxnType.valueOf(t.type) }.getOrDefault(TxnType.PURCHASE)
        if (applyToMerchant) {
            if (CategoryRules.isAmountSpecific(t.merchant, type)) {
                // e.g. "Account debit" of AED 2,450: only debits with the same text and amount (your car EMI, not your rent).
                dao.upsertRules(listOf(MerchantRuleEntity(CategoryRules.learningKey(t.merchant, t.amountMinor, type), categoryId)))
                dao.applyRuleExact(t.merchant, t.amountMinor, t.type, categoryId)
            } else {
                val key = t.merchantKey ?: CategoryRules.merchantKey(t.merchant)
                if (key.isNotEmpty()) {
                    dao.upsertRules(listOf(MerchantRuleEntity(key, categoryId)))
                    dao.applyRule(key, categoryId)
                }
            }
        }
        Unit
    }

    suspend fun addCategory(name: String): Long {
        // Your own categories use ids below 100 (101+ are reserved for built-in ones added later).
        val id = (dao.allCategories().map { it.id }.filter { it < 100 }.maxOrNull() ?: 0L) + 1
        dao.upsertCategories(listOf(CategoryEntity(id, name.trim(), id.toInt())))
        return id
    }

    // -------------------------------------------------------------- cards

    suspend fun updateCardProfile(key: String, nickname: String?, limitMinor: Long?, statementDay: Int?, dueDay: Int?, reminders: Boolean) =
        dao.updateCardProfile(key, nickname?.trim()?.ifEmpty { null }, limitMinor, statementDay, dueDay, reminders)

    // -------------------------------------------------------------- goals

    suspend fun saveGoal(g: GoalEntity) { dao.upsertGoal(g) }
    suspend fun deleteGoal(id: Long) = dao.deleteGoal(id)

    // -------------------------------------------------------------- rates

    /**
     * Saves a rate ("1 [currency] = [rate] AED", AED being the pivot) and recalculates the home-currency amount of every
     * transaction (a change to your home currency's own rate moves every foreign amount).
     */
    suspend fun setRate(currency: String, rate: Decimal) = lock.withLock {
        db.withTransaction {
            dao.upsertRates(listOf(FxRateEntity(currency.uppercase(), rate.toPlainString(), System.currentTimeMillis())))
            loadRates()
            recomputeHomeAmountsLocked()
        }
    }

    /** 1 [currency] in your home currency, from the stored rates; null if either has no rate. */
    fun rateInHome(currency: String): java.math.BigDecimal? {
        val home = SmsParser.homeCurrency
        fun toAed(c: String): java.math.BigDecimal? =
            if (c == com.uaefinancial.tracker.parser.Currencies.PIVOT) java.math.BigDecimal.ONE else rates[c]?.let { java.math.BigDecimal(it.toPlainString()) }
        val c = toAed(currency.uppercase()) ?: return null
        val h = toAed(home)?.takeIf { it.signum() > 0 } ?: return null
        return c.divide(h, 6, java.math.RoundingMode.HALF_UP).stripTrailingZeros()
    }

    /**
     * Saves "1 [currency] = [perHome] in your home currency". Stored against AED: for AED itself (when your home
     * currency isn't AED) that means your home currency's rate.
     */
    suspend fun setRateInHome(currency: String, perHome: java.math.BigDecimal) {
        val home = SmsParser.homeCurrency
        val pivot = com.uaefinancial.tracker.parser.Currencies.PIVOT
        val c = currency.uppercase()
        require(perHome.signum() > 0 && c != home)
        val (code, toAed) = when {
            home == pivot -> c to perHome
            c == pivot -> home to java.math.BigDecimal.ONE.divide(perHome, 10, java.math.RoundingMode.HALF_UP)
            else -> {
                val h = rates[home]?.let { java.math.BigDecimal(it.toPlainString()) } ?: throw IllegalStateException("No rate for $home")
                c to perHome.multiply(h)
            }
        }
        val text = toAed.setScale(10, java.math.RoundingMode.HALF_UP).stripTrailingZeros().toPlainString()
        setRate(code, text.toDecimalOrNull() ?: throw IllegalArgumentException(text))
    }

    /**
     * Changes your home currency: messages are read again (a "$" or "Rs" means your currency) and every amount is
     * recalculated in it. Budgets, goals and alert amounts keep their numbers.
     */
    suspend fun setHomeCurrency(code: String) {
        val c = code.trim().uppercase()
        require(com.uaefinancial.tracker.parser.Currencies.isCode(c)) { "Unknown currency $c" }
        prefs?.homeCurrency = c
        SmsParser.setHomeCurrency(c)
        reparseAll()
        recomputeHomeAmounts()
    }

    /** Recalculates every transaction's amount in your home currency (after it or a rate changes, or a restore). */
    suspend fun recomputeHomeAmounts() = lock.withLock { db.withTransaction { recomputeHomeAmountsLocked() } }

    private suspend fun recomputeHomeAmountsLocked() {
        for (t in dao.allTxns()) {
            val home = runCatching { Money.toAedMinor(Money.fromMinor(t.amountMinor), t.currency, rates) }.getOrNull()
            if (home?.first != t.amountAedMinor || (home?.second ?: false) != t.fxEstimated) {
                dao.setHomeAmount(t.id, home?.first, home?.second ?: false)
            }
        }
    }

    /** Deleting an SMS transaction also dismisses its SMS, so Re-parse doesn't bring it back. */
    suspend fun deleteTransaction(t: TransactionEntity) = db.withTransaction {
        dao.deleteTxn(t.id)
        t.smsId?.let { dao.setSmsStatus(it, SmsStatus.DISMISSED) }
        t.pairedSmsId?.let { dao.setSmsStatus(it, SmsStatus.DISMISSED) }
    }

    // ---- 3.0: purchases an older version saved twice. What was joined is kept in Prefs as "state<TAB>SMS key<TAB>notification key".

    private fun savedMerges(state: String): List<Pair<String, String>> =
        prefs?.duplicateMerges.orEmpty().map { it.split('\t') }.filter { it.size == 3 && it[0] == state }.map { it[1] to it[2] }

    /** Messages you said (Undo) are not the same purchase as this one. */
    private fun undonePartners(dedupKey: String): Set<String> =
        savedMerges("undone").mapNotNull { (a, b) -> if (a == dedupKey) b else if (b == dedupKey) a else null }.toSet()

    private suspend fun joinDuplicate(keep: TransactionEntity, drop: TransactionEntity) {
        val note = drop.smsId ?: return
        dao.deleteTxn(drop.id)
        dao.setPaired(keep.id, note)
        dao.setSmsResult(note, SmsStatus.TRANSACTION, drop.bank, drop.ruleId, "Same transaction as #${keep.id} (merged)")
    }

    /** Joins purchases saved twice, once from the SMS and once from the app's notification (Duplicates.clearPairs). Returns how many. */
    suspend fun mergeClearDuplicates(): Int = lock.withLock {
        val p = prefs ?: return@withLock 0
        db.withTransaction {
            val sms = dao.allSms().associateBy { it.id }
            val rows = dao.allTxns().filter { it.smsId in sms }.associateBy { it.id }
            val undone = savedMerges("undone").toSet()
            val items = rows.values.map { t ->
                val s = sms.getValue(t.smsId!!)
                com.uaefinancial.tracker.core.Duplicates.Item(
                    t.id, t.bank, t.cardKey, t.amountMinor, t.currency, t.type, s.receivedAt, s.source == SmsSource.NOTIF, untouched(t, s),
                )
            }
            val done = com.uaefinancial.tracker.core.Duplicates.clearPairs(items).mapNotNull { m ->
                val keep = rows.getValue(m.keep); val drop = rows.getValue(m.drop)
                val keys = sms.getValue(keep.smsId!!).dedupKey to sms.getValue(drop.smsId!!).dedupKey
                // Two real shop names that do not agree are two purchases.
                val otherShop = realMerchant(keep.merchant) && realMerchant(drop.merchant) && merchantSimilarity(keep.merchant, drop.merchant) < 0.5
                if (keys in undone || otherShop) null else { joinDuplicate(keep, drop); keys }
            }
            if (done.isNotEmpty()) p.duplicateMerges = p.duplicateMerges + done.map { "merged\t${it.first}\t${it.second}" }
            done.size
        }
    }

    /** A re-read rebuilt every row: what [mergeClearDuplicates] joined is joined again. */
    private suspend fun rejoinDuplicates() {
        for ((a, b) in savedMerges("merged")) {
            val found = dao.smsByDedupKeys(listOf(a, b)).associateBy { it.dedupKey }
            val keep = found[a]?.let { dao.txnsForSmsNow(it.id).singleOrNull() } ?: continue
            val drop = found[b]?.let { dao.txnsForSmsNow(it.id).singleOrNull() } ?: continue
            if (keep.pairedSmsId == null && keep.amountMinor == drop.amountMinor && keep.currency == drop.currency && keep.type == drop.type) joinDuplicate(keep, drop)
        }
    }

    /** Puts back every purchase [mergeClearDuplicates] joined; those are never joined again. */
    suspend fun undoDuplicateMerges() = lock.withLock {
        val p = prefs ?: return@withLock
        val merged = savedMerges("merged")
        if (merged.isEmpty()) return@withLock
        ensureLearned()
        val before = p.duplicateMerges
        p.duplicateMerges = before.map { it.replaceFirst("merged\t", "undone\t") }.toSet()
        // As in a re-read: the row comes back where it was (it asks nothing and raises no alert).
        reparsing = true
        try {
            db.withTransaction {
                val notes = dao.smsByDedupKeys(merged.map { it.second })
                reparseHadRow = notes.map { it.id }.toSet()
                for (s in notes) applyParse(s.id, s.dedupKey, SmsParser.parse(s.sender, s.body, s.receivedAt), s.receivedAt, s.bank)
            }
        } catch (e: Exception) {
            p.duplicateMerges = before
            throw e
        } finally { reparsing = false; reparseHadRow = emptySet(); readMeta.clear(); repairIgnored.clear(); passTouched.clear() }
    }

    /** Saves the Cards-tab order: [keys] top to bottom. */
    suspend fun setCardOrder(keys: List<String>) = db.withTransaction {
        keys.forEachIndexed { i, k -> dao.setCardOrder(k, i) }
    }

    /**
     * Adds statement lines that were missing from the app as typed entries on [cardKey] (kept in backups,
     * untouched by Re-parse). Spends become purchases; credits become card payments / refunds (cards) or money in (accounts).
     */
    suspend fun addStatementLines(cardKey: String, lines: List<com.uaefinancial.tracker.core.StatementLine>): Int = db.withTransaction {
        val card = dao.allCards().firstOrNull { it.cardKey == cardKey } ?: return@withTransaction 0
        val zone = java.time.ZoneId.systemDefault()
        var added = 0
        for (l in lines) {
            val type = when {
                !l.isCredit -> TxnType.PURCHASE
                card.cardType == CardTypes.ACCOUNT -> TxnType.TRANSFER_IN
                Regex("PAYMENT|THANK YOU", RegexOption.IGNORE_CASE).containsMatchIn(l.description) -> TxnType.PAYMENT
                else -> TxnType.REFUND
            }
            val ts = l.date.toJava().atTime(12, 0).atZone(zone).toInstant().toEpochMilli()
            if (dao.countManual(ts, l.amountMinor, l.description) > 0) continue
            val key = CategoryRules.merchantKey(l.description)
            dao.insertTxn(
                TransactionEntity(
                    smsId = null, source = "MANUAL", timestamp = ts, bank = card.bank, cardLast4 = card.last4, cardKey = card.cardKey,
                    merchant = l.description, amountMinor = l.amountMinor, currency = BankRules.BASE_CURRENCY, amountAedMinor = l.amountMinor,
                    fxEstimated = false, type = type.name, merchantKey = key,
                    categoryId = if (card.owner == CardOwner.FAMILY && type == TxnType.PURCHASE) CategoryRules.FAMILY
                        else resolveCategory(null, key, l.description, type, l.amountMinor),
                    categoryUserSet = card.owner == CardOwner.FAMILY && type == TxnType.PURCHASE,
                    note = STATEMENT_NOTE,
                ),
            )
            added++
        }
        added
    }

    /** Creates a card you add from a statement PDF (e.g. a family member's), or returns the existing one. */
    suspend fun ensureStatementCard(bank: String, last4: String, family: Boolean, nickname: String?): String {
        val key = cardKeyOf(bank.trim(), last4)
        ensureCard(key, bank.trim(), last4, CardType.CREDIT)
        if (family) dao.setCardOwner(key, CardOwner.FAMILY)
        if (!nickname.isNullOrBlank()) {
            val c = dao.allCards().first { it.cardKey == key }
            dao.updateCardProfile(key, nickname.trim(), c.creditLimitMinor, c.statementDay, c.dueDay, c.remindersEnabled)
        }
        return key
    }

    suspend fun setCardOwner(key: String, family: Boolean) = db.withTransaction {
        dao.setCardOwner(key, if (family) CardOwner.FAMILY else null)
        Unit
    }

    /**
     * Saves the key figures read from a statement PDF: credit limit, statement / due day, and (when no SMS statement
     * with that due date exists) the statement itself so it shows in Payments due. Returns what was saved.
     */
    /** Replaces a card's instalment plans with the ones the newest statement shows (nothing changes if it shows none). */
    suspend fun savePlans(cardKey: String, plans: List<com.uaefinancial.tracker.core.InstalmentPlan>, readEpochDay: Long): Boolean {
        if (plans.isEmpty()) return false
        db.withTransaction {
            dao.deletePlansFor(cardKey)
            dao.insertPlans(plans.map {
                InstalmentPlanEntity(
                    cardKey = cardKey, kind = it.kind, bookedEpochDay = it.bookedEpochDay, originalMinor = it.originalMinor,
                    outstandingMinor = it.outstandingMinor, instalmentsLeft = it.instalmentsLeft, tenure = it.tenure,
                    monthlyMinor = it.monthlyMinor, endEpochDay = it.endEpochDay, readEpochDay = readEpochDay,
                )
            })
        }
        return true
    }

    suspend fun applyStatementSummary(cardKey: String, s: com.uaefinancial.tracker.core.StatementSummary, receivedAt: Long): List<String> = db.withTransaction {
        val card = dao.allCards().firstOrNull { it.cardKey == cardKey } ?: return@withTransaction emptyList()
        val done = mutableListOf<String>()
        if (s.isAccount) return@withTransaction done // account statements have no limit / due date to save
        s.creditLimitMinor?.takeIf { it > 0 }?.let { dao.setCreditLimit(cardKey, it); done += "credit limit" }
        val sd = s.statementDate?.dayOfMonth
        val dd = s.dueDate?.dayOfMonth
        if (sd != null || dd != null) {
            dao.updateCardProfile(cardKey, card.nickname, s.creditLimitMinor ?: card.creditLimitMinor, sd ?: card.statementDay, dd ?: card.dueDay, card.remindersEnabled)
            done += "statement / due day"
        }
        val avail = s.availableLimitMinor
        val stDate = s.statementDate
        if (avail != null && stDate != null) {
            dao.setStatementAvailable(cardKey, avail, stDate.toEpochDay())
            done += "available limit"
        }
        val due = s.dueDate
        val total = s.totalDueMinor
        if (due != null && stDate != null && dao.countStatements(cardKey, due.toEpochDay()) > 0) {
            dao.setStatementDate(cardKey, due.toEpochDay(), stDate.toEpochDay())
        }
        if (due != null && total != null && dao.countStatements(cardKey, due.toEpochDay()) == 0) {
            dao.insertStatement(
                StatementEntity(
                    smsId = 0, receivedAt = receivedAt, bank = card.bank, cardLast4 = card.last4, cardKey = cardKey,
                    balanceMinor = total, minimumDueMinor = s.minimumDueMinor, currency = BankRules.BASE_CURRENCY,
                    dueDateEpochDay = due.toEpochDay(), statementDateEpochDay = s.statementDate?.toEpochDay(),
                ),
            )
            done += "statement for due date ${due}"
        }
        done
    }

    /** Pre-fills each card's statement day and due day from its statement SMS of the last 30 days (never overwrites yours). */
    suspend fun autoFillCardDays(today: java.time.LocalDate = java.time.LocalDate.now()) {
        val zone = java.time.ZoneId.systemDefault()
        val byCard = dao.allStatements().groupBy { it.cardKey }
        for (c in dao.allCards()) {
            if (c.statementDay != null && c.dueDay != null) continue
            val list = byCard[c.cardKey].orEmpty().map {
                Triple(
                    it.statementDateEpochDay?.let { d -> java.time.LocalDate.ofEpochDay(d) },
                    java.time.LocalDate.ofEpochDay(it.dueDateEpochDay),
                    java.time.Instant.ofEpochMilli(it.receivedAt).atZone(zone).toLocalDate(),
                )
            }
            val days = com.uaefinancial.tracker.core.CardDays.fromStatements(list, today) ?: continue
            dao.fillCardDays(c.cardKey, days.statementDay, days.dueDay)
        }
    }

    suspend fun setCardTheme(key: String, theme: String?) = dao.setCardTheme(key, theme)

    // ------------------------------------------------------------ budgets & fixed payments

    suspend fun setBudgets(limits: Map<Long, Long?>) = db.withTransaction {
        limits.forEach { (cat, v) -> if (v == null || v <= 0) dao.deleteBudget(cat) else dao.upsertBudgets(listOf(BudgetEntity(cat, v))) }
    }

    suspend fun saveFixedPayment(f: FixedPaymentEntity) { dao.upsertFixedPayment(f) }
    suspend fun deleteFixedPayment(id: Long) = dao.deleteFixedPayment(id)

    /** Records this month's payment as a typed transaction (so it counts in spending) and marks it paid. */
    suspend fun markFixedPaid(f: FixedPaymentEntity, ym: String, timestamp: Long = System.currentTimeMillis()) = db.withTransaction {
        val card = f.cardKey?.let { k -> dao.allCards().firstOrNull { it.cardKey == k } }
        dao.insertTxn(
            TransactionEntity(
                smsId = null, source = "MANUAL", timestamp = timestamp,
                bank = card?.bank ?: "Manual", cardLast4 = card?.last4, cardKey = card?.cardKey, merchant = f.name,
                amountMinor = f.amountMinor, currency = BankRules.BASE_CURRENCY, amountAedMinor = f.amountMinor, fxEstimated = false,
                type = TxnType.PURCHASE.name, merchantKey = CategoryRules.merchantKey(f.name),
                categoryId = f.categoryId ?: CategoryRules.guess(f.name, TxnType.PURCHASE), categoryUserSet = f.categoryId != null,
                note = "Fixed payment",
            ),
        )
        dao.upsertFixedPayment(f.copy(lastPaidYm = ym))
        Unit
    }

    suspend fun setCardType(key: String, type: CardType) =
        dao.setCardType(key, type.dbName(), Spending.defaultCountInSpending(type))
}
