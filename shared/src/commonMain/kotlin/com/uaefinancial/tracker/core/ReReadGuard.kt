package com.uaefinancial.tracker.core

import com.uaefinancial.tracker.parser.TxnType

/**
 * 2.9.1 re-read guard: compares the stored (old) reading of a message with the new reading after a rules or engine update and
 * decides, field by field and never by bank name, whether the new reading is applied, kept out silently, or held for you.
 * Then [verify] checks an applied change (money, direction, date, type, key, no duplicate or orphan, totals) before it stays.
 * Pure logic so every case is unit-tested; the app only stores and restores rows.
 *
 * Applied without any rules-file setting, and only when every money field (kind, amount, currency, type, direction) is equal:
 *  - blank card or account becoming a named card, account or product (key read from the message, never one the app assumed);
 *  - a not-named account becoming a named one; a not-named key becoming a product key ("Tabby ·????" to "Tabby ·Tabby Card");
 *  - an unknown bank (blank, "Other" or a name you typed for a sender) becoming a known bank with the SAME digits;
 *  - two digit forms of one account of the same bank ("789" and "6XXX789"), when exactly one account of that bank matches;
 *  - a generic merchant ("Card purchase", "Account debit") becoming a real one.
 * With a gate-passed rules-file rule (`verifiedCorrection`), type and direction may also change (amount, currency, bank equal).
 * 3.0: a rules entry marked `repair` may also remove or correct one entry you never touched; anything you touched is held for you.
 * Always held: a known card or account turning blank or not named, a known key changing to a different known key (unless the
 * rules file says so: applyKeyChangeFor / heldPolicy), a money change, a removed reading, more than one message or reading.
 */
object ReReadGuard {
    /** One stored reading, reduced to what matters. [cardType] is the type of the card the row is on ("" for none); [counted] its "count in spending". */
    data class Row(
        val kind: String,
        val type: String,
        val amountMinor: Long,
        val currency: String,
        val timestamp: Long = 0,
        val bank: String = "",
        val cardKey: String = "",
        val last4: String = "",
        val merchant: String = "",
        val cardType: String = "",
        val counted: Boolean = true,
    ) {
        val direction: String get() = when (type) {
            "REFUND", "TRANSFER_IN" -> "IN"
            "STATEMENT" -> "NONE"
            else -> "OUT"
        }
        internal fun text() = listOf(kind, type, direction, amountMinor, currency, timestamp, bank, cardKey, last4, merchant.trim().lowercase()).joinToString("|")
        internal fun money() = listOf(kind, type, direction, amountMinor, currency).joinToString("|")
    }

    /** Who applied a change (report `by=`). */
    object By {
        const val INFO_ADDED = "info-added"
        const val VERIFIED_RULE = "verified-rule"
        const val KEY_CHANGE_LEVER = "applyKeyChangeFor"
        const val HELD_POLICY = "heldPolicy"
        const val SOFT_NEW = "softNew"
        const val MERCHANT = "merchant-named"
        const val REPAIR = "repair"
        const val ACCOUNT_TWINS = "account-twins"
    }

    /** Reason codes (report `held:<reason>`). Plain words, no digits. */
    object Reason {
        const val READING_REMOVED = "reading-removed"
        const val SEVERAL = "several-readings"
        const val PAIRED = "paired"
        const val KIND = "kind"
        const val AMOUNT = "amount"
        const val CURRENCY = "currency"
        const val TYPE = "type"
        const val DIRECTION = "direction"
        const val BANK = "bank"
        const val KEY_REMOVED = "key-removed"
        const val KEY_CHANGED = "key-changed"
        const val NOT_NAMED = "account-not-named"
        const val ASSUMED = "assumed-account"
        const val ALIAS_AMBIGUOUS = "alias-ambiguous"
        const val CARD_TYPE = "card-type"
        const val SOFT = "soft"
        const val POLICY_KEEP = "policy-keep"
    }

    enum class CardOp {
        /** Nothing to do with cards (the row already sits on the new key; the old card keeps its other rows). */
        NONE,
        /** Same card under a better bank label: if the old card ends with no rows, your settings move to the new one (no alias). */
        RETIRE_IF_EMPTY,
        /** Two forms of one account: the old card merges into the new one and later readings of the old form land there. */
        ALIAS,
        /** applyKeyChangeFor / heldPolicy (rules file): the old card merges into the new one, as in 2.8. */
        MERGE,
    }

    data class Move(val from: String, val to: String, val op: CardOp)

    /** A card whose stored type differs from what a gate-passed rule now reads for it (same key): the type is corrected, never the counted setting. */
    data class TypeMove(val key: String, val from: String, val to: String)

    sealed interface Decision {
        /** Nothing material changed. */
        data object Unchanged : Decision
        /** The new reading stays. [keepOldTime]: the stored date and time are put back (the date is a money field). */
        data class Apply(
            val by: String,
            val moves: List<Move> = emptyList(),
            val keepOldTime: Boolean = true,
            val allowCountedChange: Boolean = false,
            val changes: List<String> = emptyList(),
        ) : Decision
        /** 3.0: a rules entry marked `repair` says this saved entry was never a transaction, and you never touched it: it goes. */
        data object Remove : Decision
        /** The old reading is put back. [review]: a Needs review card is shown (held); false = kept silently. */
        data class Keep(val reason: String, val review: Boolean, val changes: List<String> = emptyList()) : Decision
    }

    /** What the app knows about the group beyond the rows (all from the phone, nothing guessed). */
    data class Context(
        /** True for a built-in or rules-file bank name; a name you typed for a sender, "Other" or blank is unknown. */
        val knownBank: (String) -> Boolean = { false },
        /** Number of messages in the group (pairs, twins). */
        val messages: Int = 1,
        /** The new reading comes from a gate-passed rules-file rule (`verifiedCorrection`). */
        val verifiedRule: Boolean = false,
        /** The new key was filled in by the app (your only account at that bank, a balance placement), not read from the message. */
        val assumedKey: Boolean = false,
        /** The card type the new reading gives ("" when unknown). */
        val newCardType: String = "",
        /** Every digit-form card key of the new bank, before and after the re-read (to prove an alias has one candidate only). */
        val bankKeys: Set<String> = emptySet(),
        /** The rules file lists this bank in applyKeyChangeFor (lever on). */
        val keyChangeBank: Boolean = false,
        /** heldPolicy action for (bank, changed fields), or null. */
        val heldAction: (Set<String>) -> String? = { null },
        /** The rules file lists this bank in softNew (date or merchant only changes take the new reading). */
        val softNewBank: Boolean = false,
        /** 3.0: the new reading comes from a rules-file entry marked `repair`. */
        val repairRule: Boolean = false,
        /** 3.0: you never edited, categorised, noted or fixed this entry, and no other message is joined to it. */
        val untouched: Boolean = false,
        /** 3.0: the group is exactly the two messages of one payment, and one of them names the account ([AccountTwins]). */
        val accountTwins: Boolean = false,
    )

    val placeholderMerchants = ReadingGaps.placeholderMerchants

    fun isUnknownBank(bank: String?, knownBank: (String) -> Boolean): Boolean =
        bank.isNullOrBlank() || bank.trim().equals("Other", ignoreCase = true) || !knownBank(bank.trim())

    fun isMaterial(before: List<Row>, after: List<Row>): Boolean =
        before.isNotEmpty() && before.map { it.text() }.sorted() != after.map { it.text() }.sorted()

    /** Field names that differ (first reading of each side), hyphenated as the rules file's heldPolicy names them. */
    fun changedFields(before: List<Row>, after: List<Row>): List<String> {
        val b = before.firstOrNull() ?: return emptyList()
        val a = after.firstOrNull() ?: return listOf(Reason.READING_REMOVED)
        if (before.size != after.size) return listOf("number-of-readings")
        val out = mutableListOf<String>()
        if (b.kind != a.kind) out += "kind"
        if (b.type != a.type) out += "type"
        if (b.direction != a.direction) out += "direction"
        if (b.amountMinor != a.amountMinor) out += "amount"
        if (b.currency != a.currency) out += "currency"
        if (b.timestamp != a.timestamp) out += "date-and-time"
        if (b.bank != a.bank) out += "bank"
        if (b.cardKey != a.cardKey) out += "card-or-account"
        if (b.last4 != a.last4) out += "card-digits"
        if (!b.merchant.trim().equals(a.merchant.trim(), ignoreCase = true)) out += "merchant"
        return out
    }

    private fun realMerchant(m: String) = m.isNotBlank() && m.trim() !in placeholderMerchants

    /** 2.8 applyKeyChangeFor pairs (old key -> new key): money and bank equal (or bank unknown to known), both keys named, some key differs. */
    fun leverPairs(before: List<Row>, after: List<Row>, knownBank: (String) -> Boolean): List<Pair<String, String>>? {
        if (before.isEmpty() || before.size != after.size) return null
        val b = before.sortedWith(compareBy({ it.money() }, { it.timestamp }))
        val a = after.sortedWith(compareBy({ it.money() }, { it.timestamp }))
        if (b.map { it.money() } != a.map { it.money() }) return null
        if (!b.zip(a).all { (x, y) -> x.bank == y.bank || isUnknownBank(x.bank, knownBank) && !isUnknownBank(y.bank, knownBank) }) return null
        val pairs = b.zip(a).filter { (x, y) -> x.cardKey != y.cardKey || x.last4 != y.last4 }.map { (x, y) -> x.cardKey to y.cardKey }
        // A named key turning blank or not named is never a key change: it stays held.
        return pairs.takeIf { p -> p.isNotEmpty() && p.all { (o, n) -> named(o) && named(n) } }
    }

    private fun named(key: String) = CardKeys.formOf(key).let { it == CardKeys.Form.DIGITS || it == CardKeys.Form.PRODUCT }

    /** True when the change removes a named card or account (known to blank or not named). */
    private fun removesKey(before: List<Row>, after: List<Row>): Boolean =
        before.size == after.size && before.sortedBy { it.money() }.zip(after.sortedBy { it.money() }).any { (b, a) -> named(b.cardKey) && !named(a.cardKey) }

    /**
     * A gate-passed rule reads the SAME card or account with another card type (CBD debit card saved as ACCOUNT): the card's type
     * is corrected. Only for one message with one reading on each side, the same key, and a decision that did not hold the change
     * for review ([decision] Unchanged, Apply, or a silent Keep). The counted setting is never touched, so totals cannot move.
     */
    fun typeMoveOf(before: List<Row>, after: List<Row>, ctx: Context, decision: Decision): TypeMove? {
        if (!ctx.verifiedRule || ctx.messages != 1) return null
        if (decision is Decision.Keep && (decision.review || decision.reason == Reason.READING_REMOVED)) return null
        val b = before.singleOrNull() ?: return null
        val a = after.singleOrNull() ?: return null
        if (b.cardKey.isBlank() || b.cardKey != a.cardKey) return null
        if (b.cardType.isBlank() || ctx.newCardType.isBlank() || b.cardType == ctx.newCardType) return null
        return TypeMove(b.cardKey, b.cardType, ctx.newCardType)
    }

    fun decide(before: List<Row>, after: List<Row>, ctx: Context): Decision {
        if (before.isEmpty()) return Decision.Unchanged
        val changes = changedFields(before, after)
        if (!isMaterial(before, after)) return Decision.Unchanged
        // 3.0: two messages of one payment become one entry on the account one of them names. The money must be the same everywhere.
        val one = after.singleOrNull()
        if (ctx.accountTwins && one != null && before.size <= 2 && CardKeys.formOf(one.cardKey) == CardKeys.Form.DIGITS &&
            before.all { it.kind == one.kind && it.amountMinor == one.amountMinor && it.currency == one.currency && it.bank == one.bank && it.direction == one.direction }
        ) return Decision.Apply(By.ACCOUNT_TWINS, keepOldTime = false, allowCountedChange = true, changes = changes)
        val repairable = ctx.repairRule && ctx.untouched && ctx.messages == 1 && before.size == 1
        if (after.isEmpty()) return if (repairable) Decision.Remove else Decision.Keep(Reason.READING_REMOVED, review = ctx.repairRule, changes)
        // 3.0: a `repair` rule may correct the money of one entry you never touched, on the same card of the same bank.
        if (repairable && after.size == 1) {
            val b = before.single(); val a = after.single()
            if (b.money() != a.money() && b.kind == a.kind && b.bank == a.bank && b.cardKey == a.cardKey) {
                return Decision.Apply(By.REPAIR, keepOldTime = true, allowCountedChange = true, changes = changes)
            }
        }
        // Money first: no setting of any kind applies a change of amount, currency or kind.
        if (before.size == after.size) {
            val b = before.sortedWith(compareBy({ it.amountMinor }, { it.currency }, { it.timestamp }))
            val a = after.sortedWith(compareBy({ it.amountMinor }, { it.currency }, { it.timestamp }))
            for ((x, y) in b.zip(a)) {
                if (x.amountMinor != y.amountMinor) return Decision.Keep(Reason.AMOUNT, true, changes)
                if (x.currency != y.currency) return Decision.Keep(Reason.CURRENCY, true, changes)
                if (x.kind != y.kind) return Decision.Keep(Reason.KIND, true, changes)
            }
        }
        val auto = autoDecision(before, after, ctx, changes)
        if (auto is Decision.Apply) return auto
        val reason = (auto as Decision.Keep).reason
        // Soft change (only date and/or merchant) that is not "generic merchant named": as before 2.9.1.
        if (reason == Reason.SOFT) {
            val action = ctx.heldAction(changes.toSet())
            if (action == "keep") return Decision.Keep(Reason.POLICY_KEEP, false, changes)
            if (ctx.softNewBank || action == "apply") return Decision.Apply(if (action == "apply") By.HELD_POLICY else By.SOFT_NEW, keepOldTime = false, changes = changes)
            return Decision.Keep(Reason.SOFT, false, changes)
        }
        // Money, several readings and paired messages are never applied by a rules-file setting either (ambiguity always holds).
        val moneyHeld = reason in setOf(Reason.AMOUNT, Reason.CURRENCY, Reason.KIND, Reason.TYPE, Reason.DIRECTION, Reason.SEVERAL, Reason.PAIRED)
        if (!moneyHeld && !removesKey(before, after)) {
            // Rules-file levers, kept as in 2.8 / 2.9, now only on top of the proof above and followed by [verify].
            val pairs = leverPairs(before, after, ctx.knownBank)
            if (ctx.keyChangeBank && pairs != null) {
                return Decision.Apply(By.KEY_CHANGE_LEVER, pairs.distinct().filter { it.first != it.second }.map { Move(it.first, it.second, CardOp.MERGE) }, keepOldTime = true, changes = changes)
            }
            when (ctx.heldAction(changes.toSet())) {
                "apply" -> {
                    val moves = pairs?.distinct()?.filter { it.first != it.second }?.map { Move(it.first, it.second, CardOp.MERGE) }.orEmpty()
                    return Decision.Apply(By.HELD_POLICY, moves, keepOldTime = "date-and-time" !in changes, changes = changes)
                }
                "keep" -> return Decision.Keep(Reason.POLICY_KEEP, false, changes)
            }
        }
        return Decision.Keep(reason, true, changes)
    }

    /** The proven cases (no rules-file setting needed). Returns Apply, or Keep with the first reason it is not proven. */
    private fun autoDecision(before: List<Row>, after: List<Row>, ctx: Context, changes: List<String>): Decision {
        if (before.size != after.size || before.size != 1) return Decision.Keep(Reason.SEVERAL, true, changes)
        val b = before.single(); val a = after.single()
        // Type or direction: only a gate-passed rule may correct them, and then the bank must be the same.
        val typeChanged = b.type != a.type || b.direction != a.direction
        if (typeChanged && !(ctx.verifiedRule && b.kind == "TXN" && b.bank == a.bank)) {
            return Decision.Keep(if (b.direction != a.direction) Reason.DIRECTION else Reason.TYPE, true, changes)
        }
        if (ctx.messages != 1) return Decision.Keep(Reason.PAIRED, true, changes)
        // Bank: equal, or unknown becoming known.
        val bankNamed = b.bank != a.bank
        if (bankNamed && !(isUnknownBank(b.bank, ctx.knownBank) && !isUnknownBank(a.bank, ctx.knownBank))) return Decision.Keep(Reason.BANK, true, changes)
        val fo = CardKeys.formOf(b.cardKey); val fn = CardKeys.formOf(a.cardKey)
        val moves = mutableListOf<Move>()
        var keyChanged = false
        if (b.cardKey != a.cardKey) {
            keyChanged = true
            val so = CardKeys.suffixOf(b.cardKey); val sn = CardKeys.suffixOf(a.cardKey)
            when {
                // A named card or account never turns blank or not named by itself.
                (fo == CardKeys.Form.DIGITS || fo == CardKeys.Form.PRODUCT) && (fn == CardKeys.Form.BLANK || fn == CardKeys.Form.NOT_NAMED) ->
                    return Decision.Keep(Reason.KEY_REMOVED, true, changes)
                fo == CardKeys.Form.NOT_NAMED && fn == CardKeys.Form.BLANK -> return Decision.Keep(Reason.KEY_REMOVED, true, changes)
                // Nothing is filed under an unnamed or assumed account.
                fn == CardKeys.Form.NOT_NAMED -> return Decision.Keep(Reason.NOT_NAMED, true, changes)
                ctx.assumedKey -> return Decision.Keep(Reason.ASSUMED, true, changes)
                // Same card or account, the bank now known: same digits (or same product).
                bankNamed && fo == fn && so == sn && so != null -> moves += Move(b.cardKey, a.cardKey, CardOp.RETIRE_IF_EMPTY)
                bankNamed && fo != CardKeys.Form.BLANK && fo != CardKeys.Form.NOT_NAMED -> return Decision.Keep(Reason.KEY_CHANGED, true, changes)
                // Blank or not named becoming a named card, account or product: information added, nothing to move.
                (fo == CardKeys.Form.BLANK || fo == CardKeys.Form.NOT_NAMED) && (fn == CardKeys.Form.DIGITS || fn == CardKeys.Form.PRODUCT) -> {
                    // A not-named key splits only into a key of the same bank (Tabby ·???? -> Tabby ·Tabby Card).
                    if (fo == CardKeys.Form.NOT_NAMED && !bankNamed && CardKeys.bankOf(b.cardKey) != CardKeys.bankOf(a.cardKey)) return Decision.Keep(Reason.KEY_CHANGED, true, changes)
                }
                // Two forms of one account of the same bank.
                !bankNamed && fo == CardKeys.Form.DIGITS && fn == CardKeys.Form.DIGITS && CardKeys.digitsAgree(so, sn) -> {
                    val others = ctx.bankKeys.filter { CardKeys.formOf(it) == CardKeys.Form.DIGITS && CardKeys.bankOf(it) == a.bank }
                    val forNew = others.filter { it != a.cardKey && CardKeys.digitsAgree(CardKeys.suffixOf(it), sn) }.toSet()
                    val forOld = others.filter { it != b.cardKey && CardKeys.digitsAgree(so, CardKeys.suffixOf(it)) }.toSet()
                    if (forNew != setOf(b.cardKey) || forOld != setOf(a.cardKey)) return Decision.Keep(Reason.ALIAS_AMBIGUOUS, true, changes)
                    if (b.cardType.isNotBlank() && ctx.newCardType.isNotBlank() && b.cardType != ctx.newCardType && !ctx.verifiedRule) {
                        return Decision.Keep(Reason.CARD_TYPE, true, changes)
                    }
                    moves += Move(b.cardKey, a.cardKey, CardOp.ALIAS)
                }
                else -> return Decision.Keep(Reason.KEY_CHANGED, true, changes)
            }
        } else if (bankNamed) {
            // The bank changed but the key text did not (only possible for a blank key).
            if (fo != CardKeys.Form.BLANK) return Decision.Keep(Reason.BANK, true, changes)
        }
        val merchantNamed = !realMerchant(b.merchant) && realMerchant(a.merchant)
        if (!typeChanged && !keyChanged && !bankNamed) {
            // Only date and/or merchant differ.
            return if (merchantNamed) Decision.Apply(By.MERCHANT, keepOldTime = true, changes = changes) else Decision.Keep(Reason.SOFT, false, changes)
        }
        return Decision.Apply(
            by = if (typeChanged) By.VERIFIED_RULE else By.INFO_ADDED,
            moves = moves, keepOldTime = true,
            allowCountedChange = ctx.verifiedRule, changes = changes,
        )
    }

    /**
     * Plans the card-level steps of applied changes. [cards] holds each card key as it stands after the rows were rebuilt:
     * whether it existed before the re-read, its counted setting and how many rows it still holds. Returns the steps to take and
     * the counted setting every touched key will have, so [verify] can check the totals before anything is written.
     * A RETIRE whose old card still has rows (other messages) is dropped: the row moved, the card stays. An ALIAS or MERGE between
     * two cards counted differently is dropped (your setting decides totals; never changed by a merge) and the change is not applied.
     */
    data class CardInfo(val existedBefore: Boolean, val counted: Boolean, val rows: Int, val type: String)
    data class Plan(val steps: List<Move>, val counted: Map<String, Boolean>, val refused: Set<Move>)

    fun planCardSteps(moves: List<Move>, cards: Map<String, CardInfo>): Plan {
        val steps = mutableListOf<Move>(); val refused = mutableSetOf<Move>()
        val counted = cards.mapValues { it.value.counted }.toMutableMap()
        val targetsOf = moves.groupBy { it.from }.mapValues { (_, v) -> v.map { it.to }.toSet() }
        for (m in moves.distinct()) {
            if (m.op == CardOp.NONE || m.from == m.to) continue
            val from = cards[m.from]; val to = cards[m.to]
            if (to == null) { refused += m; continue }
            if (from == null) { if (m.op != CardOp.RETIRE_IF_EMPTY) steps += m; continue }   // only an alias record is written
            if ((targetsOf[m.from]?.size ?: 0) > 1) { if (m.op != CardOp.RETIRE_IF_EMPTY) refused += m; continue }
            // A card that existed before keeps its own counted setting; a card this re-read created takes the old card's.
            // Two existing cards counted differently are never merged (totals would change): the change is not applied.
            when (m.op) {
                CardOp.RETIRE_IF_EMPTY -> {
                    if (from.rows > 0) continue
                    if (!to.existedBefore) counted[m.to] = from.counted
                    steps += m
                }
                CardOp.ALIAS, CardOp.MERGE -> {
                    if (to.existedBefore && from.counted != to.counted) { refused += m; continue }
                    if (!to.existedBefore) counted[m.to] = from.counted
                    steps += m
                }
                CardOp.NONE -> Unit
            }
        }
        return Plan(steps, counted, refused)
    }

    /**
     * Self-check of one applied change. [stored] is what the group holds after applying (or the prediction of it);
     * [expectedKey] maps a new key to the key it must end on (after an alias); [cardExists] says whether a key has a card.
     * Null when everything holds; otherwise the first failure, as a reason code.
     */
    fun verify(
        before: List<Row>, stored: List<Row>, apply: Decision.Apply,
        expected: List<Row>, cardExists: (String) -> Boolean,
    ): String? {
        if (stored.size > before.size) return "duplicate"
        if (apply.by == By.ACCOUNT_TWINS) {
            val n = stored.singleOrNull() ?: return "duplicate"
            val x = expected.singleOrNull() ?: return "missing"
            return when {
                before.any { it.amountMinor != n.amountMinor } -> "amount"
                before.any { it.currency != n.currency } -> "currency"
                n.kind != x.kind -> "kind"
                n.type != x.type || before.any { it.direction != n.direction } -> "type"
                n.cardKey != x.cardKey -> "key"
                n.bank != x.bank -> "bank"
                !cardExists(n.cardKey) -> "orphan"
                else -> null
            }
        }
        if (stored.size < before.size) return "missing"
        val repair = apply.by == By.REPAIR
        val typeOk = repair || apply.by == By.VERIFIED_RULE
        fun order(l: List<Row>) = l.sortedWith(compareBy({ it.amountMinor }, { it.currency }, { it.timestamp }, { it.cardKey }))
        val b = order(before); val s = order(stored); val e = order(expected)
        for (i in b.indices) {
            val o = b[i]; val n = s[i]; val x = e[i]
            if ((if (repair) x else o).amountMinor != n.amountMinor) return "amount"
            if ((if (repair) x else o).currency != n.currency) return "currency"
            if (o.kind != n.kind) return "kind"
            if (!typeOk && (o.type != n.type || o.direction != n.direction)) return "type"
            if (typeOk && (n.type != x.type)) return "type"
            if (apply.keepOldTime && o.timestamp != n.timestamp) return "date"
            if (n.cardKey != x.cardKey) return "key"
            if (n.bank != x.bank) return "bank"
            if (n.cardKey.isNotBlank() && !cardExists(n.cardKey)) return "orphan"
            if (!apply.allowCountedChange && contribution(o) != contribution(n)) return "totals"
        }
        return null
    }

    /** What a row adds to spending (same currency on both sides, so equal amounts compare directly). */
    fun contribution(r: Row): Long {
        val t = runCatching { TxnType.valueOf(r.type) }.getOrNull() ?: return 0L
        return Spending.contributionAedMinor(t, r.amountMinor, r.counted)
    }

    /**
     * The masked old and new state for a report (2.9.1, 6 Dec 13-30 and 17-30): key forms, bank class, type and direction in
     * words, whether amount, currency, merchant and date are equal, merge involvement, who decided. Never digits or amounts.
     */
    fun reportFields(
        before: List<Row>, after: List<Row>, decision: Decision, ctx: Context,
        aliasTarget: Boolean = false, source: String = "", rule: String? = null,
    ): List<Pair<String, String?>> {
        val b = before.firstOrNull(); val a = after.firstOrNull()
        val out = mutableListOf<Pair<String, String?>>()
        out += "ok" to (b?.cardKey?.let { CardKeys.maskedForm(it) } ?: "none")
        out += "nk" to (a?.cardKey?.let { CardKeys.maskedForm(it) } ?: "none")
        if (b != null && a != null) {
            out += "kf" to when {
                b.cardKey == a.cardKey -> "same"
                CardKeys.bankOf(b.cardKey) == CardKeys.bankOf(a.cardKey) -> "same-bank-prefix"
                else -> "other-bank-prefix"
            }
            out += "l4" to when {
                b.last4.isBlank() && a.last4.isBlank() -> "none"
                b.last4.isBlank() -> "added"
                a.last4.isBlank() -> "removed"
                b.last4 == a.last4 -> "same"
                b.last4.takeLast(3) == a.last4.takeLast(3) -> "same-end"
                else -> "different"
            }
            out += "bk" to when {
                b.bank == a.bank -> "same"
                isUnknownBank(b.bank, ctx.knownBank) && !isUnknownBank(a.bank, ctx.knownBank) -> "unknown-known"
                isUnknownBank(a.bank, ctx.knownBank) -> "known-unknown"
                else -> "known-other"
            }
            out += "ty" to "${b.type}/${a.type}"
            out += "dr" to "${b.direction}/${a.direction}"
            out += "ct" to "${b.cardType.ifBlank { "none" }}/${ctx.newCardType.ifBlank { a.cardType.ifBlank { "none" } }}"
            out += "am" to if (b.amountMinor == a.amountMinor) "eq" else "ne"
            out += "cu" to if (b.currency == a.currency) "eq" else "ne"
            out += "mc" to when {
                b.merchant.trim().equals(a.merchant.trim(), ignoreCase = true) -> "same"
                !realMerchant(b.merchant) && realMerchant(a.merchant) -> "generic-named"
                else -> "changed"
            }
            out += "dt" to if (b.timestamp == a.timestamp) "same" else "changed"
        }
        out += "ch" to changedFields(before, after).joinToString(",").take(80)
        out += "mg" to when (decision) {
            is Decision.Apply -> decision.moves.map { it.op.name.lowercase() }.distinct().ifEmpty { listOf("none") }.joinToString(",")
            else -> "none"
        } + if (aliasTarget) ",alias-target" else ""
        out += "grp" to if (ctx.messages > 1) "paired" else "single"
        if (source.isNotBlank()) out += "src" to source
        out += "by" to when (decision) {
            is Decision.Apply -> decision.by
            is Decision.Keep -> "held"
            is Decision.Remove -> By.REPAIR
            is Decision.Unchanged -> "none"
        }
        if (ctx.verifiedRule) out += "vr" to "yes"
        if (rule != null) out += "nr" to rule
        return out
    }

    /** The report kind: `cleared:verified` for an applied change that passed [verify], `held:<reason>` otherwise. */
    fun outcomeKind(decision: Decision, failure: String? = null): String = when {
        failure != null -> "held:verify-$failure"
        decision is Decision.Apply -> "cleared:verified"
        decision is Decision.Keep -> "held:${decision.reason}"
        else -> "held:none"
    }
}
