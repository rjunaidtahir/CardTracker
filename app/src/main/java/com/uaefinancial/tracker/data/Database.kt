package com.uaefinancial.tracker.data

import android.content.Context
import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

/*
 * Schema v1 of Fils. Every schema change from here on needs a Room Migration in
 * Migrations.kt: never a destructive fallback (it would wipe people's history on update).
 */

object SmsStatus {
    const val PENDING = "PENDING"
    const val TRANSACTION = "TRANSACTION"
    const val STATEMENT = "STATEMENT"
    const val IGNORED = "IGNORED"
    const val FAILED = "FAILED"
    /** 2.9.1: a wallet text waiting for its bank message. Quiet: not in Needs review, never counted. */
    const val WAITING = "WAITING"
    /** Failed SMS you chose to dismiss on the Review tab. Re-parse skips these. */
    const val DISMISSED = "DISMISSED"
}

object SmsSource {
    const val SYNC = "SYNC"
    const val LIVE = "LIVE"
    /** A bank-app notification (Android notification access). */
    const val NOTIF = "NOTIF"
}

/** Every bank SMS is kept raw (except OTPs, which are never stored). */
@Entity(
    tableName = "sms",
    indices = [Index(value = ["dedupKey"], unique = true), Index(value = ["bank", "bodyHash"]), Index(value = ["status"])],
)
data class SmsEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    /** sender | sent-time | body hash: see core/SmsKey.kt */
    val dedupKey: String,
    val sender: String,
    val body: String,
    /** SHA-256 hex of the normalized body */
    val bodyHash: String,
    /** When the phone received it (inbox DATE, or clock time for live capture). */
    val receivedAt: Long,
    /** Service-centre timestamp (inbox DATE_SENT / SmsMessage.timestampMillis). Null if unknown. */
    val sentAt: Long?,
    /** SYNC or LIVE */
    val source: String,
    val bank: String?,
    val status: String,
    val ruleId: String? = null,
    val note: String? = null,
)

@Entity(
    tableName = "transactions",
    indices = [
        Index(value = ["smsId"]), Index(value = ["timestamp"]), Index(value = ["cardKey"]), Index(value = ["categoryId"]),
        Index(value = ["merchantKey"]),
    ],
)
data class TransactionEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    /** Null for manual entries. */
    val smsId: Long?,
    /** "SMS" or "MANUAL" */
    val source: String,
    val timestamp: Long,
    val bank: String,
    val cardLast4: String?,
    val cardKey: String?,
    val merchant: String,
    /** Original amount in minor units of [currency]. */
    val amountMinor: Long,
    val currency: String,
    /**
     * The amount in your home currency, in minor units (the column keeps its original name; the app was UAE-only).
     * Null if the currency has no rate.
     */
    val amountAedMinor: Long?,
    val fxEstimated: Boolean,
    /** PURCHASE / REFUND / PAYMENT */
    val type: String,
    val availableLimitMinor: Long? = null,
    val ruleId: String? = null,
    /** Category, and whether you set it yourself (feeds the learning). */
    val categoryId: Long? = null,
    val categoryUserSet: Boolean = false,
    /** Reserved for grouping recurring payments. */
    val recurringGroupId: Long? = null,
    val note: String? = null,
    /** For transfers/card payments to one of your own cards: that card's key (shows as a payment on it). */
    val counterpartyKey: String? = null,
    /** A second SMS describing the same money movement, merged into this transaction. */
    val pairedSmsId: Long? = null,
    /** Normalised merchant (CategoryRules.merchantKey) used to learn categories. */
    val merchantKey: String? = null,
    /** Set when a check found something to look at at the time of reading (e.g. the amount isn't written in the message). */
    val checkNote: String? = null,
    /**
     * Placed from a "standing instruction processed" message that had no matching debit message: the account and time
     * come from the balance gap it fills (see core/StandingGap). Replaced by the real debit message if it arrives.
     */
    @ColumnInfo(defaultValue = "0") val inferred: Boolean = false,
)

/** An instalment plan (EPP, easy payment, balance transfer...) read from a card statement. Not spending: the purchase is already counted. */
@Entity(tableName = "instalment_plans", indices = [Index(value = ["cardKey"])])
data class InstalmentPlanEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val cardKey: String,
    val kind: String,
    val bookedEpochDay: Long?,
    val originalMinor: Long?,
    val outstandingMinor: Long?,
    val instalmentsLeft: Int?,
    val tenure: Int?,
    val monthlyMinor: Long?,
    val endEpochDay: Long?,
    /** The day this was read (the statement that showed it). */
    val readEpochDay: Long,
)

@Entity(tableName = "categories")
data class CategoryEntity(
    @PrimaryKey val id: Long,
    val name: String,
    val sortOrder: Int,
    val archived: Boolean = false,
)

/** Learned when you re-categorise a merchant with "apply to all". */
@Entity(tableName = "merchant_rules")
data class MerchantRuleEntity(
    @PrimaryKey val merchantKey: String,
    val categoryId: Long,
)

/** Your category choice for one SMS transaction, keyed by the SMS dedupKey so it survives Re-parse and backups. */
@Entity(tableName = "txn_overrides")
data class TxnOverrideEntity(
    @PrimaryKey val dedupKey: String,
    val categoryId: Long?,
)

@Entity(tableName = "savings_goals")
data class GoalEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val targetMinor: Long,
    val savedMinor: Long,
    val targetDateEpochDay: Long?,
    val createdAt: Long,
)

/**
 * Editable exchange rates, as "1 unit = x AED" (AED is the pivot whatever your home currency is; seeded from
 * BankRules.fxToAed). Stored as text to keep BigDecimal precision.
 */
@Entity(tableName = "fx_rates")
data class FxRateEntity(
    @PrimaryKey val currency: String,
    val rateToAed: String,
    val updatedAt: Long,
)

/**
 * A re-read of a message that would have changed what you already have (amount, type, currency, or a reading that
 * disappeared). The old reading is kept; this row asks you to decide. State is HELD until you choose.
 */
@Entity(tableName = "sms_readings", indices = [Index(value = ["smsId"])])
data class SmsReadingEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val smsId: Long,
    val engineVersion: Int,
    val createdAt: Long,
    /** What the app holds now, in words. */
    val keptSummary: String,
    /** What the newer reading says, in words. */
    val newSummary: String,
    val state: String = "HELD",
)

/**
 * A message from a sender the app doesn't know yet that could be financial (it has an amount and is not a one-time
 * code). Kept locally and shown in Needs review until you decide. Open candidates are never removed automatically.
 * Once accepted (the message is then read like any other) or dismissed, the text is cleared and only the key stays,
 * so the same message is not offered twice.
 */
@Entity(
    tableName = "sms_candidates",
    indices = [Index(value = ["dedupKey"], unique = true), Index(value = ["senderKey"])],
)
data class SmsCandidateEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val dedupKey: String,
    val sender: String,
    val senderKey: String,
    val body: String,
    val receivedAt: Long,
    val sentAt: Long?,
    val source: String,
    /** RECOGNISABLE (the generic reader found a transaction) or UNFAMILIAR (an amount, but no readable format). */
    val kind: String,
    /** What the generic reader found, in words (RECOGNISABLE only). */
    val reading: String?,
    /** Masked wording with nothing personal in it; lets a verified sender+format pair be recognised later. */
    val shapeKey: String,
    val createdAt: Long,
    /** OPEN until you choose; then ACCEPTED or DISMISSED. */
    val state: String,
)

@Entity(tableName = "statements", indices = [Index(value = ["smsId"]), Index(value = ["cardKey"])])
data class StatementEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val smsId: Long,
    val receivedAt: Long,
    val bank: String,
    val cardLast4: String?,
    val cardKey: String,
    val balanceMinor: Long,
    val minimumDueMinor: Long?,
    val currency: String,
    val dueDateEpochDay: Long,
    val statementDateEpochDay: Long?,
    /** Reserved: paid status is worked out on the fly (core/CardStatus.kt). */
    val paidAt: Long? = null,
    val paidByTxnId: Long? = null,
)

object CardTypes {
    const val CREDIT = "CREDIT"
    const val DEBIT = "DEBIT"
    const val ACCOUNT = "ACCOUNT"
}

/** "These two are one card": messages that would create [fromKey] go to [toKey] (set when you merge two cards). */
@Entity(tableName = "card_aliases")
data class CardAliasEntity(
    @PrimaryKey val fromKey: String,
    val toKey: String,
)

@Entity(tableName = "cards")
data class CardEntity(
    @PrimaryKey val cardKey: String,
    val bank: String,
    val last4: String?,
    /** CREDIT, DEBIT or ACCOUNT (bank account) */
    val cardType: String,
    /** Default ON for credit, OFF for debit. Excluded cards stay in lists but not in totals/charts. */
    val countInSpending: Boolean,
    val nickname: String? = null,
    /** Card profile */
    val creditLimitMinor: Long? = null,
    val statementDay: Int? = null,
    val dueDay: Int? = null,
    val remindersEnabled: Boolean = true,
    val archived: Boolean = false,
    val createdAt: Long = System.currentTimeMillis(),
    /** Card look (see ui/CardArt.kt); null = automatic from the last 4 digits / bank. */
    val themeKey: String? = null,
    /** Your order on the Cards tab (drag to change). New cards go to the end. */
    @ColumnInfo(defaultValue = "1000") val sortOrder: Int = 1000,
    /** null = yours; "FAMILY" = someone else's card you pay for (a family member's). Its spends go to the Family category. */
    val owner: String? = null,
    /** Available limit printed on the latest statement you saved, and the statement date it is true for (see core/AvailableLimit.kt). */
    val statementAvailMinor: Long? = null,
    val statementAvailEpochDay: Long? = null,
)

object CardOwner {
    const val FAMILY = "FAMILY"
}

/** Monthly limit per category. */
@Entity(tableName = "budgets")
data class BudgetEntity(
    @PrimaryKey val categoryId: Long,
    val monthlyLimitMinor: Long,
)

/** A fixed monthly payment you add by hand (rent, school fees, a loan without SMS). */
@Entity(tableName = "fixed_payments")
data class FixedPaymentEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val amountMinor: Long,
    /** 1-31; 31 means the last day in shorter months. */
    val dayOfMonth: Int,
    val categoryId: Long? = null,
    /** Card/account it is paid from (optional). */
    val cardKey: String? = null,
    val remind: Boolean = true,
    val active: Boolean = true,
    /** "2026-09" once marked paid for that month. */
    val lastPaidYm: String? = null,
    val createdAt: Long = System.currentTimeMillis(),
)

/**
 * A bank sender ID you added (More → Bank senders), for a bank the app doesn't know or a new sender ID of one it
 * does. [sender] is stored as typed; matching ignores case, spaces and dashes.
 */
@Entity(tableName = "bank_senders")
data class SenderEntity(
    @PrimaryKey val sender: String,
    val bankName: String,
    val addedAt: Long = System.currentTimeMillis(),
)

/**
 * Your hand-made reading of an SMS the app couldn't read (Needs review → Fix). Keyed by the SMS dedupKey so it
 * survives "Re-read stored messages" and backups.
 */
@Entity(tableName = "sms_fixes")
data class SmsFixEntity(
    @PrimaryKey val dedupKey: String,
    /** PURCHASE / REFUND / PAYMENT / TRANSFER_IN / TRANSFER_OUT, or IGNORE ("not a transaction") */
    val type: String,
    val amountMinor: Long,
    val currency: String,
    val merchant: String,
    val cardLast4: String?,
    val cardType: String,
    val timestamp: Long,
    /**
     * Which fields you confirmed yourself: "ALL" (the whole reading, also for fixes made before this existed) or a
     * comma list of TYPE, AMOUNT, CURRENCY, MERCHANT, CARD, TIME. Only these are protected from later readings;
     * the other fields follow the reader as before.
     */
    @ColumnInfo(defaultValue = "ALL") val lockedFields: String = "ALL",
)

fun cardKeyOf(bank: String, last4: String?) = com.uaefinancial.tracker.core.CardKeys.of(bank, last4)

/**
 * The second opinion on a message the rules already read: what the small on-device model thinks it is, beside what the
 * rules concluded. Advisory only; nothing here changes a transaction. One row per message, rebuilt at any time.
 */
@Entity(tableName = "ai_checks")
data class AiCheckEntity(
    @PrimaryKey val smsId: Long,
    /** What the rules concluded: PURCHASE, REFUND, ... */
    val ruleLabel: String,
    /** What the model thinks. */
    val aiLabel: String,
    val confidencePct: Int,
    /** AGREE, DISAGREE or UNSURE. */
    val verdict: String,
    val createdAt: Long,
)

@Dao
interface AppDao {
    // --- SMS
    /** Returns -1 when the dedupKey already exists. */
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertSms(sms: SmsEntity): Long

    /** Fallback de-dup, only relevant when one of the two copies has no sent time. */
    @Query(
        "SELECT COUNT(*) FROM sms WHERE bank = :bank AND bodyHash = :hash AND receivedAt BETWEEN :from AND :to " +
            "AND (:sentAt IS NULL OR sentAt IS NULL)",
    )
    suspend fun countNearDuplicates(bank: String, hash: String, from: Long, to: Long, sentAt: Long?): Int

    /**
     * The same money movement arriving twice, once as an SMS and once as a bank-app notification (different wording,
     * so the body hash can't match): same bank, amount and kind within the window, from the other source.
     */
    @Query(
        "SELECT COUNT(*) FROM transactions t JOIN sms s ON s.id = t.smsId " +
            "WHERE t.bank = :bank AND t.amountMinor = :amountMinor AND t.type = :type " +
            "AND s.receivedAt BETWEEN :from AND :to " +
            "AND ((:incomingNotif = 1 AND s.source != 'NOTIF') OR (:incomingNotif = 0 AND s.source = 'NOTIF'))",
    )
    suspend fun countCrossSourceTwins(bank: String, amountMinor: Long, type: String, from: Long, to: Long, incomingNotif: Int): Int

    /** 3.0: rows read from the very same app notification (same event time): the app rewrote its text, it is not a second purchase. */
    @Query(
        "SELECT COUNT(*) FROM transactions t JOIN sms s ON (s.id = t.smsId OR s.id = t.pairedSmsId) " +
            "WHERE t.bank = :bank AND t.amountMinor = :amountMinor AND t.currency = :currency AND t.type = :type " +
            "AND s.source = 'NOTIF' AND s.sentAt = :sentAt AND s.receivedAt BETWEEN :from AND :to",
    )
    suspend fun countSameNotification(bank: String, amountMinor: Long, currency: String, type: String, sentAt: Long, from: Long, to: Long): Int

    /** 2.8 (lever crossSourceMerge): rows from the OTHER source (SMS vs notification) that could be the same money; checked in code. */
    @Query(
        "SELECT t.* FROM transactions t JOIN sms s ON s.id = t.smsId " +
            "WHERE t.amountMinor = :amountMinor AND t.currency = :currency AND t.type = :type AND t.pairedSmsId IS NULL AND t.inferred = 0 " +
            "AND s.receivedAt BETWEEN :from AND :to AND t.smsId != :smsId " +
            "AND ((:incomingNotif = 1 AND s.source != 'NOTIF') OR (:incomingNotif = 0 AND s.source = 'NOTIF'))",
    )
    suspend fun crossSourceCandidates(amountMinor: Long, currency: String, type: String, from: Long, to: Long, incomingNotif: Int, smsId: Long): List<TransactionEntity>

    /**
     * 2.9.1 wallet pairing: every row of the same money in the window, from any source (a bank SMS, a bank-app notification, or
     * the two already merged). The wallet text never adds money: it only joins a row that is already counted. Checked in code.
     */
    @Query(
        "SELECT t.* FROM transactions t JOIN sms s ON s.id = t.smsId " +
            "WHERE t.amountMinor = :amountMinor AND t.currency = :currency AND t.type = :type AND t.inferred = 0 " +
            "AND s.receivedAt BETWEEN :from AND :to AND t.smsId != :smsId",
    )
    suspend fun walletCandidates(amountMinor: Long, currency: String, type: String, from: Long, to: Long, smsId: Long): List<TransactionEntity>

    /**
     * A wallet text (or a waiting question) joins an existing row: the row keeps its money, card and balance. The pairing link is not
     * touched, so the bank's own second message can still join the row; the joined message records "Same transaction as #id (merged)".
     */
    @Query("UPDATE transactions SET merchant = :merchant, merchantKey = :merchantKey, timestamp = :timestamp WHERE id = :id")
    suspend fun mergeWallet(id: Long, merchant: String, merchantKey: String?, timestamp: Long)

    /** Wallet texts waiting for their bank message (status WAITING): quiet, never counted. */
    @Query("SELECT * FROM sms WHERE status = 'WAITING' AND receivedAt BETWEEN :from AND :to ORDER BY receivedAt ASC")
    suspend fun waitingWallets(from: Long, to: Long): List<SmsEntity>

    @Query("SELECT * FROM sms WHERE status = 'WAITING' ORDER BY receivedAt DESC")
    fun waitingSms(): Flow<List<SmsEntity>>

    /** Money waiting for "Which account?" / "Which card?" at a bank, near a time (checked in code). */
    @Query("SELECT * FROM sms WHERE status = 'FAILED' AND note IN ('Which account?', 'Which card?') AND bank = :bank AND receivedAt BETWEEN :from AND :to ORDER BY receivedAt ASC")
    suspend fun whichWaiting(bank: String, from: Long, to: Long): List<SmsEntity>

    /** Messages recorded as merged into transaction [note] ("Same transaction as #id (merged)"). */
    @Query("SELECT * FROM sms WHERE status = 'TRANSACTION' AND note = :note")
    suspend fun smsByNote(note: String): List<SmsEntity>

    /** 2.8 merge of two messages into one row: the row keeps its money, takes the best of the other fields, and records both sources. */
    @Query(
        "UPDATE transactions SET pairedSmsId = :smsId, merchant = :merchant, merchantKey = :merchantKey, bank = :bank, cardKey = :cardKey, cardLast4 = :cardLast4, " +
            "availableLimitMinor = :availableLimitMinor, timestamp = :timestamp WHERE id = :id",
    )
    suspend fun mergeTwin(id: Long, smsId: Long, merchant: String, merchantKey: String?, bank: String, cardKey: String?, cardLast4: String?, availableLimitMinor: Long?, timestamp: Long)

    /** 2.8 needsTwin: the transfer-out a "now on its way" message belongs to (same bank, amount, currency; nearest unpaired). */
    @Query(
        "SELECT * FROM transactions WHERE bank = :bank AND type = 'TRANSFER_OUT' AND amountMinor = :amountMinor AND currency = :currency " +
            "AND pairedSmsId IS NULL AND inferred = 0 AND timestamp BETWEEN :from AND :to ORDER BY ABS(timestamp - :ts) LIMIT 1",
    )
    suspend fun findTwinTransfer(bank: String, amountMinor: Long, currency: String, from: Long, to: Long, ts: Long): TransactionEntity?

    @Query("SELECT * FROM sms WHERE status = 'FAILED' AND note = :note AND bank = :bank AND receivedAt BETWEEN :from AND :to ORDER BY receivedAt ASC")
    suspend fun waitingTwins(note: String, bank: String, from: Long, to: Long): List<SmsEntity>

    @Query("UPDATE transactions SET pairedSmsId = :smsId WHERE id = :id")
    suspend fun setPaired(id: Long, smsId: Long)

    @Query("UPDATE transactions SET checkNote = NULL WHERE id = :id AND checkNote = :note")
    suspend fun clearCheckNoteIf(id: Long, note: String)

    /** Rows added from a statement PDF that you have not categorised and that carry no Check-this mark yet (2.8 spec 12). */
    @Query("SELECT * FROM transactions WHERE source = 'MANUAL' AND note = :note AND categoryUserSet = 0 AND checkNote IS NULL")
    suspend fun statementRowsWithoutMark(note: String): List<TransactionEntity>

    /** Sets a Check-this mark only where none is set; returns 1 when it was set. */
    @Query("UPDATE transactions SET checkNote = :note WHERE id = :id AND checkNote IS NULL")
    suspend fun setCheckNoteIfEmpty(id: Long, note: String): Int

    /** Latest known balances of accounts (for 2.8 directionFromBalance): rows with a balance, newest last. */
    @Query("SELECT * FROM transactions WHERE availableLimitMinor IS NOT NULL AND cardLast4 IS NOT NULL ORDER BY timestamp ASC")
    suspend fun txnsWithBalance(): List<TransactionEntity>

    @Query("SELECT * FROM sms WHERE status != 'DISMISSED' ORDER BY receivedAt ASC")
    suspend fun smsForReparse(): List<SmsEntity>

    @Query("SELECT body FROM sms WHERE id = :id")
    suspend fun smsBody(id: Long): String?

    @Query("DELETE FROM sms WHERE id = :id")
    suspend fun deleteSms(id: Long)

    @Query("UPDATE sms SET status = :status, bank = :bank, ruleId = :ruleId, note = :note WHERE id = :id")
    suspend fun setSmsResult(id: Long, status: String, bank: String?, ruleId: String?, note: String?)

    @Query("UPDATE sms SET status = :status WHERE id = :id")
    suspend fun setSmsStatus(id: Long, status: String)

    @Query("SELECT * FROM sms WHERE status = 'FAILED' ORDER BY receivedAt DESC")
    fun failedSms(): Flow<List<SmsEntity>>

    @Query("SELECT * FROM sms WHERE status = 'FAILED' ORDER BY receivedAt DESC")
    suspend fun failedSmsList(): List<SmsEntity>

    @Query("SELECT status, COUNT(*) AS n FROM sms GROUP BY status")
    fun smsStatusCounts(): Flow<List<StatusCount>>

    // --- transactions
    @Insert
    suspend fun insertTxn(t: TransactionEntity): Long

    @Query("DELETE FROM transactions WHERE smsId = :smsId")
    suspend fun deleteTxnsForSms(smsId: Long)

    @Query("DELETE FROM transactions WHERE id = :id")
    suspend fun deleteTxn(id: Long)

    @Query("UPDATE transactions SET pairedSmsId = NULL WHERE pairedSmsId = :smsId")
    suspend fun unpairSms(smsId: Long)

    /** The other half of a two-SMS transfer: same account, same amount, other rule of the same pair group, ±window. */
    @Query(
        "SELECT * FROM transactions WHERE cardKey = :cardKey AND type IN ('TRANSFER_OUT', 'PURCHASE') AND amountMinor = :amountMinor " +
            "AND pairedSmsId IS NULL AND inferred = 0 AND ruleId IN (:ruleIds) AND ruleId != :ruleId " +
            "AND timestamp BETWEEN :from AND :to ORDER BY ABS(timestamp - :ts) LIMIT 1",
    )
    suspend fun findTransferPair(
        cardKey: String, amountMinor: Long, ruleIds: List<String>, ruleId: String, from: Long, to: Long, ts: Long,
    ): TransactionEntity?

    @Query(
        "UPDATE transactions SET pairedSmsId = :smsId, merchant = :merchant, counterpartyKey = :counterpartyKey, " +
            "availableLimitMinor = :availableLimitMinor, timestamp = :timestamp, type = :type WHERE id = :id",
    )
    suspend fun mergePair(
        id: Long, smsId: Long, merchant: String, counterpartyKey: String?, availableLimitMinor: Long?, timestamp: Long, type: String,
    )

    /** 3.0: FAB's two messages for one payment or bill are one entry (AccountTwins). */
    @Query(
        "UPDATE transactions SET pairedSmsId = :smsId, type = :type, merchant = :merchant, merchantKey = :merchantKey, cardKey = :cardKey, " +
            "cardLast4 = :cardLast4, counterpartyKey = :counterpartyKey, availableLimitMinor = :availableLimitMinor, timestamp = :timestamp, " +
            "categoryId = :categoryId, categoryUserSet = :categoryUserSet, checkNote = NULL WHERE id = :id",
    )
    suspend fun joinAccountTwin(
        id: Long, smsId: Long, type: String, merchant: String, merchantKey: String?, cardKey: String, cardLast4: String?, counterpartyKey: String?,
        availableLimitMinor: Long?, timestamp: Long, categoryId: Long?, categoryUserSet: Boolean,
    )

    @Query("SELECT * FROM sms WHERE bank = :bank AND status != 'DISMISSED' AND receivedAt BETWEEN :from AND :to ORDER BY receivedAt ASC")
    suspend fun smsNear(bank: String, from: Long, to: Long): List<SmsEntity>

    /** Debits that could be the other half of a transfer message that doesn't name the account (any account at the bank). */
    @Query(
        "SELECT * FROM transactions WHERE bank = :bank AND type IN ('TRANSFER_OUT', 'PURCHASE') AND amountMinor = :amountMinor " +
            "AND pairedSmsId IS NULL AND inferred = 0 AND cardKey IS NOT NULL AND ruleId IN (:ruleIds) AND ruleId != :ruleId " +
            "AND timestamp BETWEEN :from AND :to ORDER BY ABS(timestamp - :ts)",
    )
    suspend fun pairCandidates(
        bank: String, amountMinor: Long, ruleIds: List<String>, ruleId: String, from: Long, to: Long, ts: Long,
    ): List<TransactionEntity>

    /** A transaction placed from a standing-instruction message that the real debit message now explains. */
    @Query(
        "SELECT * FROM transactions WHERE cardKey = :cardKey AND inferred = 1 AND amountMinor = :amountMinor " +
            "AND timestamp BETWEEN :from AND :to ORDER BY ABS(timestamp - :ts) LIMIT 1",
    )
    suspend fun findInferred(cardKey: String, amountMinor: Long, from: Long, to: Long, ts: Long): TransactionEntity?

    @Query(
        "UPDATE transactions SET inferred = 0, pairedSmsId = :smsId, timestamp = :timestamp, " +
            "availableLimitMinor = :availableLimitMinor, checkNote = NULL WHERE id = :id",
    )
    suspend fun replaceInferred(id: Long, smsId: Long, timestamp: Long, availableLimitMinor: Long?)

    /** Standing-instruction messages waiting for a place (kept in Needs review until one is found). */
    @Query("SELECT * FROM sms WHERE ruleId = :ruleId AND status = 'FAILED' AND note LIKE :notePrefix || '%' ORDER BY receivedAt ASC")
    suspend fun pendingStanding(ruleId: String, notePrefix: String): List<SmsEntity>

    /** Standing-instruction messages that already have a place (own transaction, or counted inside a debit message). */
    @Query("SELECT * FROM sms WHERE ruleId = :ruleId AND status = 'TRANSACTION'")
    suspend fun smsByRuleDone(ruleId: String): List<SmsEntity>

    @Query("SELECT * FROM transactions WHERE inferred = 1 AND smsId IS NOT NULL")
    suspend fun inferredTxns(): List<TransactionEntity>

    @Query("DELETE FROM transactions WHERE inferred = 1 AND smsId IN (:smsIds)")
    suspend fun deleteInferredFor(smsIds: List<Long>)

    /** Saved transactions on a bank's accounts (not cards), without the placed ones: the chain of balances. */
    @Query(
        "SELECT t.* FROM transactions t JOIN cards c ON c.cardKey = t.cardKey " +
            "WHERE t.bank = :bank AND c.cardType = 'ACCOUNT' AND t.inferred = 0 AND t.currency = :currency",
    )
    suspend fun accountTxns(bank: String, currency: String): List<TransactionEntity>

    @Query("DELETE FROM transactions WHERE smsId IS NOT NULL")
    suspend fun deleteAllSmsTxns()

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertCandidate(c: SmsCandidateEntity): Long

    @Query("SELECT * FROM sms_candidates WHERE state = 'OPEN' AND kind = 'RECOGNISABLE' ORDER BY receivedAt DESC")
    fun openCandidates(): Flow<List<SmsCandidateEntity>>

    @Query("SELECT * FROM sms_candidates WHERE state = 'OPEN' AND kind = 'RECOGNISABLE' ORDER BY receivedAt ASC")
    suspend fun openCandidatesNow(): List<SmsCandidateEntity>

    @Query("SELECT * FROM sms_candidates WHERE state = 'OPEN' AND senderKey = :senderKey ORDER BY receivedAt ASC")
    suspend fun openCandidatesFor(senderKey: String): List<SmsCandidateEntity>

    @Query("SELECT COUNT(*) FROM sms_candidates WHERE state = 'OPEN'")
    suspend fun openCandidateCount(): Int

    @Query("SELECT COUNT(*) FROM sms_candidates WHERE dedupKey = :dedupKey")
    suspend fun candidateKnown(dedupKey: String): Int

    /** Accepted or dismissed: the text is cleared (only the key stays so it is not offered again). */
    @Query("UPDATE sms_candidates SET state = :state, body = '', reading = NULL WHERE id = :id")
    suspend fun closeCandidate(id: Long, state: String)

    @Query("UPDATE sms_candidates SET state = :state, body = '', reading = NULL WHERE senderKey = :senderKey AND state = 'OPEN'")
    suspend fun closeCandidatesFor(senderKey: String, state: String)

    /** One-time cleanup: closes every waiting candidate (accepted, muted and dismissed rows are left as they are). */
    @Query("UPDATE sms_candidates SET state = 'DISMISSED', body = '', reading = NULL WHERE state = 'OPEN'")
    suspend fun closeAllOpenCandidates(): Int

    @Query("SELECT COUNT(*) FROM sms_candidates WHERE state = 'OPEN' AND senderKey = :senderKey")
    suspend fun openCandidateCountFor(senderKey: String): Int

    @Query("SELECT COUNT(*) FROM sms_candidates WHERE senderKey = :senderKey AND state = 'MUTED'")
    suspend fun senderMutedCount(senderKey: String): Int

    @Query("SELECT * FROM sms_candidates WHERE state = 'MUTED' ORDER BY sender")
    fun mutedSenders(): Flow<List<SmsCandidateEntity>>

    @Query("DELETE FROM sms_candidates WHERE senderKey = :senderKey AND state = 'MUTED'")
    suspend fun deleteMute(senderKey: String)

    @Query("SELECT * FROM sms_candidates")
    suspend fun allCandidates(): List<SmsCandidateEntity>

    @Query("DELETE FROM sms_readings WHERE smsId = :smsId")
    suspend fun clearReadings(smsId: Long)

    @Insert
    suspend fun insertReading(r: SmsReadingEntity)

    @Query("SELECT * FROM sms_readings WHERE state = 'HELD' ORDER BY createdAt DESC")
    fun heldReadings(): Flow<List<SmsReadingEntity>>

    @Query("SELECT * FROM sms_readings WHERE state = 'HELD'")
    suspend fun heldReadingsNow(): List<SmsReadingEntity>

    @Query("SELECT * FROM transactions WHERE smsId = :smsId AND inferred = 0")
    suspend fun txnsForSmsNow(smsId: Long): List<TransactionEntity>

    @Query("SELECT * FROM statements WHERE smsId = :smsId")
    suspend fun statementsForSmsNow(smsId: Long): List<StatementEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun restoreStatement(s: StatementEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun restoreTxn(t: TransactionEntity)

    /** SMS statements only: statements saved from a PDF (smsId = 0) survive Re-parse. */
    @Query("DELETE FROM statements WHERE smsId > 0")
    suspend fun deleteAllStatements()

    @Query("SELECT COUNT(*) FROM statements WHERE cardKey = :cardKey AND dueDateEpochDay = :dueDay")
    suspend fun countStatements(cardKey: String, dueDay: Long): Int

    @Query("UPDATE cards SET owner = :owner WHERE cardKey = :key")
    suspend fun setCardOwner(key: String, owner: String?)

    @Query("UPDATE cards SET creditLimitMinor = :limitMinor WHERE cardKey = :key")
    suspend fun setCreditLimit(key: String, limitMinor: Long)

    /** Keeps the newest statement's figure: an older statement never replaces a newer one. */
    @Query("UPDATE cards SET statementAvailMinor = :minor, statementAvailEpochDay = :epochDay WHERE cardKey = :key AND (statementAvailEpochDay IS NULL OR statementAvailEpochDay <= :epochDay)")
    suspend fun setStatementAvailable(key: String, minor: Long, epochDay: Long)

    /** The statement PDF's own date is the bank's: correct a date that came from an SMS (the day it was sent). */
    @Query("UPDATE statements SET statementDateEpochDay = :statementDay WHERE cardKey = :key AND dueDateEpochDay = :dueDay")
    suspend fun setStatementDate(key: String, dueDay: Long, statementDay: Long)

    @Query(
        "SELECT * FROM transactions WHERE timestamp >= :from AND timestamp < :to " +
            "AND (:cardKey IS NULL OR cardKey = :cardKey) ORDER BY timestamp DESC",
    )
    fun txns(from: Long, to: Long, cardKey: String?): Flow<List<TransactionEntity>>

    @Query("SELECT * FROM transactions WHERE id = :id")
    fun txnById(id: Long): Flow<List<TransactionEntity>>

    @Query("SELECT * FROM transactions WHERE timestamp >= :from AND timestamp < :to")
    fun txnsBetween(from: Long, to: Long): Flow<List<TransactionEntity>>

    // --- statements
    @Insert
    suspend fun insertStatement(s: StatementEntity): Long

    @Query("DELETE FROM statements WHERE smsId = :smsId")
    suspend fun deleteStatementsForSms(smsId: Long)

    @Query("SELECT * FROM statements ORDER BY receivedAt DESC")
    fun statements(): Flow<List<StatementEntity>>

    // --- cards
    /** IGNORE keeps any settings you've changed on an existing card. */
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertCard(c: CardEntity)

    /** 2.8 key change: the new card takes the settings you gave the old one (no delete, so nothing else is touched). */
    @Update
    suspend fun updateCard(c: CardEntity)

    @Query("SELECT * FROM cards WHERE archived = 0 ORDER BY sortOrder, cardType, bank, last4")
    fun cards(): Flow<List<CardEntity>>

    @Query("SELECT * FROM cards WHERE last4 = :last4")
    suspend fun cardsByLast4(last4: String): List<CardEntity>

    @Query("UPDATE cards SET countInSpending = :counted WHERE cardKey = :key")
    suspend fun setCardCounted(key: String, counted: Boolean)

    @Query("UPDATE cards SET cardType = :type, countInSpending = :counted WHERE cardKey = :key")
    suspend fun setCardType(key: String, type: String, counted: Boolean)

    @Query(
        "UPDATE cards SET nickname = :nickname, creditLimitMinor = :limitMinor, statementDay = :statementDay, " +
            "dueDay = :dueDay, remindersEnabled = :reminders WHERE cardKey = :key",
    )
    suspend fun updateCardProfile(key: String, nickname: String?, limitMinor: Long?, statementDay: Int?, dueDay: Int?, reminders: Boolean)

    @Query("SELECT * FROM cards")
    suspend fun allCards(): List<CardEntity>

    /** Fills statement / due day only where you haven't set them. */
    @Query("UPDATE cards SET statementDay = COALESCE(statementDay, :statementDay), dueDay = COALESCE(dueDay, :dueDay) WHERE cardKey = :key")
    suspend fun fillCardDays(key: String, statementDay: Int?, dueDay: Int)

    @Query("UPDATE cards SET sortOrder = :order WHERE cardKey = :key")
    suspend fun setCardOrder(key: String, order: Int)

    @Query("UPDATE cards SET themeKey = :theme WHERE cardKey = :key")
    suspend fun setCardTheme(key: String, theme: String?)

    // --- budgets
    @Query("SELECT * FROM budgets")
    fun budgets(): Flow<List<BudgetEntity>>

    @Query("SELECT * FROM budgets")
    suspend fun allBudgets(): List<BudgetEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertBudgets(b: List<BudgetEntity>)

    @Query("DELETE FROM budgets WHERE categoryId = :categoryId")
    suspend fun deleteBudget(categoryId: Long)

    // --- instalment plans
    @Query("SELECT * FROM instalment_plans ORDER BY endEpochDay IS NULL, endEpochDay")
    fun instalmentPlans(): Flow<List<InstalmentPlanEntity>>

    @Query("DELETE FROM instalment_plans WHERE cardKey = :cardKey")
    suspend fun deletePlansFor(cardKey: String)

    @Insert
    suspend fun insertPlans(plans: List<InstalmentPlanEntity>)

    // --- fixed payments
    @Query("SELECT * FROM fixed_payments ORDER BY dayOfMonth, name")
    fun fixedPayments(): Flow<List<FixedPaymentEntity>>

    @Query("SELECT * FROM fixed_payments")
    suspend fun allFixedPayments(): List<FixedPaymentEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertFixedPayment(f: FixedPaymentEntity): Long

    @Query("DELETE FROM fixed_payments WHERE id = :id")
    suspend fun deleteFixedPayment(id: Long)

    @Query("SELECT * FROM transactions WHERE timestamp >= :from AND timestamp < :to ORDER BY timestamp DESC")
    suspend fun txnsListBetween(from: Long, to: Long): List<TransactionEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertCards(c: List<CardEntity>)

    // --- categories & learning
    @Query("SELECT * FROM categories WHERE archived = 0 ORDER BY sortOrder, name")
    fun categories(): Flow<List<CategoryEntity>>

    @Query("SELECT * FROM categories")
    suspend fun allCategories(): List<CategoryEntity>

    @Query("SELECT COUNT(*) FROM categories")
    suspend fun categoryCount(): Int

    @Query("SELECT COALESCE(MAX(id), 0) FROM categories")
    suspend fun maxCategoryId(): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertCategories(c: List<CategoryEntity>)

    @Query("SELECT categoryId FROM merchant_rules WHERE merchantKey = :key")
    suspend fun ruleFor(key: String): Long?

    @Query("SELECT * FROM merchant_rules")
    suspend fun allRules(): List<MerchantRuleEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertRules(r: List<MerchantRuleEntity>)

    @Query("SELECT * FROM txn_overrides WHERE dedupKey = :dedupKey")
    suspend fun overrideFor(dedupKey: String): TxnOverrideEntity?

    @Query("SELECT * FROM txn_overrides")
    suspend fun allOverrides(): List<TxnOverrideEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertOverrides(o: List<TxnOverrideEntity>)

    @Query("SELECT dedupKey FROM sms WHERE id = :smsId")
    suspend fun dedupKeyOf(smsId: Long): String?

    @Query("UPDATE transactions SET categoryId = :categoryId, categoryUserSet = 1 WHERE id = :id")
    suspend fun setTxnCategory(id: Long, categoryId: Long?)

    /** Apply a learned rule to other transactions from the same merchant that you haven't set by hand. */
    @Query(
        "UPDATE transactions SET categoryId = :categoryId WHERE merchantKey = :key AND categoryUserSet = 0 " +
            "AND type IN ('PURCHASE', 'REFUND')",
    )
    suspend fun applyRule(key: String, categoryId: Long)

    /** Amount-specific rule: same text, same amount, same type (generic account debits and transfers). */
    @Query(
        "UPDATE transactions SET categoryId = :categoryId WHERE merchant = :merchant AND amountMinor = :amountMinor " +
            "AND type = :type AND categoryUserSet = 0",
    )
    suspend fun applyRuleExact(merchant: String, amountMinor: Long, type: String, categoryId: Long)

    /** Purchases and refunds the app filed under Other by itself (never one you set by hand). */
    @Query("SELECT * FROM transactions WHERE categoryUserSet = 0 AND categoryId = :otherId AND type IN ('PURCHASE', 'REFUND')")
    suspend fun autoOtherTxns(otherId: Long): List<TransactionEntity>

    @Query("UPDATE transactions SET categoryId = :categoryId WHERE id = :id AND categoryUserSet = 0")
    suspend fun setAutoCategory(id: Long, categoryId: Long)

    @Query("SELECT * FROM transactions WHERE merchantKey IS NULL")
    suspend fun txnsWithoutMerchantKey(): List<TransactionEntity>

    @Query("UPDATE transactions SET merchantKey = :key, categoryId = :categoryId WHERE id = :id")
    suspend fun setMerchantKeyAndCategory(id: Long, key: String, categoryId: Long?)

    @Query("SELECT * FROM transactions WHERE timestamp >= :from ORDER BY timestamp")
    suspend fun txnsSince(from: Long): List<TransactionEntity>

    // --- goals
    @Query("SELECT * FROM savings_goals ORDER BY createdAt")
    fun goals(): Flow<List<GoalEntity>>

    @Query("SELECT * FROM savings_goals")
    suspend fun allGoals(): List<GoalEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertGoal(g: GoalEntity): Long

    @Query("DELETE FROM savings_goals WHERE id = :id")
    suspend fun deleteGoal(id: Long)

    // --- exchange rates
    @Query("SELECT * FROM fx_rates ORDER BY currency")
    fun rates(): Flow<List<FxRateEntity>>

    @Query("SELECT * FROM fx_rates")
    suspend fun allRates(): List<FxRateEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertRates(r: List<FxRateEntity>)

    /** Sets a transaction's amount in your home currency (and whether it is an estimate from a rate). */
    @Query("UPDATE transactions SET amountAedMinor = :homeMinor, fxEstimated = :estimated WHERE id = :id")
    suspend fun setHomeAmount(id: Long, homeMinor: Long?, estimated: Boolean)

    // --- backup
    @Query("SELECT * FROM sms ORDER BY receivedAt")
    suspend fun allSms(): List<SmsEntity>

    @Query("SELECT * FROM transactions ORDER BY timestamp")
    suspend fun allTxns(): List<TransactionEntity>

    // ---- second opinion (advisory)
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAiChecks(rows: List<AiCheckEntity>)

    @Query("DELETE FROM ai_checks")
    suspend fun clearAiChecks()

    @Query("DELETE FROM ai_checks WHERE smsId NOT IN (SELECT id FROM sms)")
    suspend fun pruneAiChecks()

    @Query("SELECT * FROM ai_checks WHERE verdict = 'DISAGREE' ORDER BY confidencePct DESC")
    fun aiDisagreements(): Flow<List<AiCheckEntity>>

    @Query("SELECT verdict AS status, COUNT(*) AS n FROM ai_checks GROUP BY verdict")
    fun aiVerdictCounts(): Flow<List<StatusCount>>


    @Query("SELECT * FROM transactions WHERE source = 'MANUAL' ORDER BY timestamp")
    suspend fun manualTxns(): List<TransactionEntity>

    @Query("SELECT COUNT(*) FROM transactions WHERE source = 'MANUAL' AND timestamp = :ts AND amountMinor = :amountMinor AND merchant = :merchant")
    suspend fun countManual(ts: Long, amountMinor: Long, merchant: String): Int

    @Query("SELECT * FROM statements")
    suspend fun allStatements(): List<StatementEntity>

    // --- bank senders you added
    @Query("SELECT * FROM bank_senders ORDER BY bankName, sender")
    fun senders(): Flow<List<SenderEntity>>

    @Query("SELECT * FROM bank_senders")
    suspend fun allSenders(): List<SenderEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertSenders(s: List<SenderEntity>)

    @Query("DELETE FROM bank_senders WHERE sender = :sender")
    suspend fun deleteSender(sender: String)

    // --- hand fixes of unread SMS
    @Query("SELECT * FROM sms_fixes WHERE dedupKey = :dedupKey")
    suspend fun fixFor(dedupKey: String): SmsFixEntity?

    @Query("SELECT * FROM sms_fixes")
    suspend fun allFixes(): List<SmsFixEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertFixes(f: List<SmsFixEntity>)

    @Query("SELECT * FROM sms WHERE id = :id")
    suspend fun smsById(id: Long): SmsEntity?

    /** The messages behind the fixes you asked the app to learn from (a query only: no schema change). */
    @Query("SELECT * FROM sms WHERE dedupKey IN (:keys)")
    suspend fun smsByDedupKeys(keys: List<String>): List<SmsEntity>

    @Query("SELECT * FROM cards WHERE bank = :bank AND cardType = :type AND archived = 0")
    suspend fun cardsOfBank(bank: String, type: String): List<CardEntity>

    @Query("UPDATE cards SET archived = :archived WHERE cardKey = :key")
    suspend fun setCardArchived(key: String, archived: Boolean)

    @Query("SELECT * FROM cards WHERE archived = 1 ORDER BY bank, last4")
    fun archivedCards(): Flow<List<CardEntity>>

    @Query("SELECT COUNT(*) FROM transactions WHERE cardKey = :key")
    suspend fun countTxnsForCard(key: String): Int

    @Query("SELECT COUNT(*) FROM statements WHERE cardKey = :key")
    suspend fun countStatementsForCard(key: String): Int

    @Query("DELETE FROM cards WHERE cardKey = :key")
    suspend fun deleteCard(key: String)

    /** 2.9.1 re-read guard: what still points at a card before a card the re-read created is removed as empty. */
    @Query("SELECT COUNT(*) FROM instalment_plans WHERE cardKey = :key")
    suspend fun countPlansForCard(key: String): Int

    @Query("SELECT COUNT(*) FROM fixed_payments WHERE cardKey = :key")
    suspend fun countFixedForCard(key: String): Int

    @Query("SELECT COUNT(*) FROM transactions WHERE counterpartyKey = :key")
    suspend fun countCounterpartyForCard(key: String): Int

    /** 2.9.1 re-read guard: the stored date and time of a re-read row is put back (the date is a money field). */
    @Query("UPDATE transactions SET timestamp = :ts WHERE id = :id")
    suspend fun setTxnTimestamp(id: Long, ts: Long)

    // ---- merging two cards that are really one
    @Query("SELECT * FROM card_aliases")
    suspend fun cardAliases(): List<CardAliasEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertCardAlias(alias: CardAliasEntity)

    @Query("UPDATE card_aliases SET toKey = :to WHERE toKey = :from")
    suspend fun repointAliases(from: String, to: String)

    @Query("UPDATE transactions SET cardKey = :to WHERE cardKey = :from")
    suspend fun moveTransactions(from: String, to: String)

    @Query("UPDATE transactions SET counterpartyKey = :to WHERE counterpartyKey = :from")
    suspend fun moveCounterparty(from: String, to: String)

    @Query("UPDATE statements SET cardKey = :to WHERE cardKey = :from")
    suspend fun moveStatements(from: String, to: String)

    @Query("UPDATE instalment_plans SET cardKey = :to WHERE cardKey = :from")
    suspend fun movePlans(from: String, to: String)

    @Query("UPDATE fixed_payments SET cardKey = :to WHERE cardKey = :from")
    suspend fun moveFixedPayments(from: String, to: String)
}

data class StatusCount(val status: String, val n: Int)

@Database(
    entities = [
        SmsEntity::class, TransactionEntity::class, StatementEntity::class, CardEntity::class,
        CategoryEntity::class, MerchantRuleEntity::class, TxnOverrideEntity::class, GoalEntity::class, FxRateEntity::class,
        BudgetEntity::class, FixedPaymentEntity::class, SenderEntity::class, SmsFixEntity::class, InstalmentPlanEntity::class, CardAliasEntity::class, SmsReadingEntity::class,
        SmsCandidateEntity::class, AiCheckEntity::class,
    ],
    version = 8,
    exportSchema = true,
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun dao(): AppDao

    companion object {
        fun create(context: Context): AppDatabase =
            Room.databaseBuilder(context, AppDatabase::class.java, "financial-tracker.db")
                .addMigrations(*Migrations.ALL)
                .build()
    }
}
