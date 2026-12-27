package com.uaefinancial.tracker.learn

import android.content.Context
import android.util.Base64
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.uaefinancial.tracker.TrackerApp
import com.uaefinancial.tracker.core.RulesFetch
import com.uaefinancial.tracker.data.Prefs
import com.uaefinancial.tracker.parser.RulesPack
import com.uaefinancial.tracker.parser.SmsParser
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.withContext
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.security.KeyFactory
import java.security.Signature
import java.security.spec.X509EncodedKeySpec
import java.util.concurrent.TimeUnit

/**
 * The signed rules file: new banks and reading rules as DATA. 2.9.1: looked for in the background about every 6 hours, when
 * the app is opened and when a message could not be read (both at most every 15 minutes), see RulesFetch. The phone checks the file's
 * signature against the developer's public key built into the app, then validates every rule (RulesPack). A file that
 * fails any check changes nothing; the app keeps what it had. Rules only add formats for their own bank after its
 * built-in rules, so they can never override a verified built-in rule. Removing a rule from the file removes it from
 * every phone at its next check.
 */
object RulesUpdater {
    private const val BASE = "https://rjunaidtahir.github.io/CardTracker/"
    /** The developer's public key (ECDSA P-256, X.509). The matching private key never leaves the developer. */
    private const val PUBLIC_KEY = "MFkwEwYHKoZIzj0CAQYIKoZIzj0DAQcDQgAEDhbE+lYKHG5KTFC2MWDPBZY12aa9pRjnGaPGCSQslRwCQFiQcmx9AopZkleuIJLbOUaTqDgzZ7C1Ba1GefiivQ=="
    private const val WORK = "rules-check"
    private val running = Mutex()

    private fun dir(context: Context) = File(context.filesDir, "rules").apply { mkdirs() }

    /** True when [sigBase64] is a valid signature of [data] by the developer's key. */
    fun verify(data: ByteArray, sigBase64: String, publicKeyBase64: String = PUBLIC_KEY): Boolean = try {
        val key = KeyFactory.getInstance("EC").generatePublic(X509EncodedKeySpec(Base64.decode(publicKeyBase64, Base64.DEFAULT)))
        Signature.getInstance("SHA256withECDSA").run {
            initVerify(key)
            update(data)
            verify(Base64.decode(sigBase64.trim(), Base64.DEFAULT))
        }
    } catch (e: Exception) { false }

    /** Puts the rules saved from the last good download to work (checking the signature again, in case the file was altered). */
    fun loadSaved(context: Context, prefs: Prefs) {
        runCatching {
            val json = File(dir(context), "pack.json").takeIf { it.exists() } ?: return
            val sig = File(dir(context), "pack.sig").takeIf { it.exists() } ?: return
            val bytes = json.readBytes()
            if (!verify(bytes, sig.readText())) return
            (RulesPack.parse(bytes.toString(Charsets.UTF_8), 0, lenient = true) as? RulesPack.Outcome.Ok)?.let { RulesPack.apply(it.pack) }
        }
    }

    /**
     * 2.9.1: looks for a newer rules file when [trigger] is due (RulesFetch.shouldCheck: background about every 6 hours, app
     * opened or an unread message at most every 15 minutes, the "Check now" button always). Fetches only the small pack.sig
     * first; pack.json only when it changed. Runs on the IO dispatcher (the 2.9 "Check now" button ran the download on the
     * main thread, so it always failed). Returns null when skipped (not due, or another check is running), else the result.
     * A failed download does not count as a check, so the next trigger tries again.
     */
    suspend fun check(app: TrackerApp, prefs: Prefs, trigger: RulesFetch.Trigger): RulesFetch.Result? = withContext(Dispatchers.IO) {
        if (!RulesFetch.shouldCheck(trigger, prefs.lastPackCheck, System.currentTimeMillis(), prefs.lastPackAttempt)) {
            return@withContext null
        }
        // One check at a time. The button waits for a running check and then checks itself; any other trigger just skips.
        if (trigger == RulesFetch.Trigger.MANUAL) running.lock() else if (!running.tryLock()) return@withContext null
        try {
            val now = System.currentTimeMillis()
            // Still due after waiting: a check that just finished may have made this one unnecessary.
            if (!RulesFetch.shouldCheck(trigger, prefs.lastPackCheck, now, prefs.lastPackAttempt)) return@withContext null
            prefs.lastPackAttempt = now
            val outcome = runCatching { download(app, prefs) }.getOrNull()
            val result = outcome?.result ?: RulesFetch.Result.FAILED
            if (outcome != null) {
                outcome.liveVersion?.let { prefs.liveRulesVersion = it }
                outcome.settled?.let { prefs.packSigSettled = it.encode() }
            }
            if (RulesFetch.countsAsChecked(result)) prefs.lastPackCheck = now
            result
        } finally {
            running.unlock()
        }
    }

    /** Starts [check] in the background (app opened, a message could not be read). Never blocks the caller. */
    fun checkSoon(app: TrackerApp, trigger: RulesFetch.Trigger) {
        // Cheap pre-test on the caller's thread, so messages within 15 minutes of a check cost nothing.
        if (!RulesFetch.shouldCheck(trigger, app.prefs.lastPackCheck, System.currentTimeMillis(), app.prefs.lastPackAttempt)) return
        app.appScope.launch { runCatching { check(app, app.prefs, trigger) } }
    }

    /** The background check: a WorkManager job about every 6 hours, only on a connection (WorkManager keeps it across restarts). */
    fun schedule(context: Context) {
        val req = PeriodicWorkRequestBuilder<RulesCheckWorker>(RulesFetch.BACKGROUND_PERIOD_HOURS, TimeUnit.HOURS)
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 15, TimeUnit.MINUTES)
            .build()
        WorkManager.getInstance(context).enqueueUniquePeriodicWork(WORK, ExistingPeriodicWorkPolicy.KEEP, req)
    }

    /** How many versions this phone is behind the live rules file as last seen by a check; null when not known. */
    fun versionsBehind(prefs: Prefs): Int? = RulesFetch.versionsBehind(prefs.packVersion, prefs.liveRulesVersion)

    /**
     * Small check first (pack.sig), then pack.json only when it changed; the signature and the validator are exactly as
     * before. On UPDATED the new file has been saved and put to work; any exception is turned into FAILED by [check].
     */
    private suspend fun download(app: TrackerApp, prefs: Prefs): RulesFetch.Outcome {
        val havePack = File(dir(app), "pack.json").exists()
        val sigFile = File(dir(app), "pack.sig")
        val savedSig = if (havePack && sigFile.exists()) runCatching { sigFile.readText() }.getOrNull() else null
        var data: ByteArray? = null
        var sig: String? = null
        var accepted: RulesPack.Pack? = null
        val outcome = RulesFetch.check(
            currentVersion = prefs.packVersion,
            haveSavedPack = havePack,
            savedSig = savedSig,
            settled = RulesFetch.Settled.decode(prefs.packSigSettled),
            engine = SmsParser.ENGINE_VERSION,
            fetchSig = { fetch(BASE + "pack.sig", 1024)?.toString(Charsets.UTF_8)?.also { sig = it } },
            fetchPack = { fetch(BASE + "pack.json", RulesPack.MAX_BYTES)?.also { data = it } },
            verify = { bytes, s -> verify(bytes, s) },
            // The validator refuses a file older than the rules in use.
            validate = { bytes ->
                (RulesPack.parse(bytes.toString(Charsets.UTF_8), prefs.packVersion, lenient = true) as? RulesPack.Outcome.Ok)?.pack?.also { accepted = it }?.version
            },
        )
        if (outcome.result != RulesFetch.Result.UPDATED) return outcome
        val newData = data ?: return RulesFetch.Outcome(RulesFetch.Result.FAILED)
        val newSig = sig ?: return RulesFetch.Outcome(RulesFetch.Result.FAILED)
        val pack = accepted ?: return RulesFetch.Outcome(RulesFetch.Result.FAILED)
        applyNew(app, prefs, newData, newSig, RulesPack.Outcome.Ok(pack))
        return outcome
    }

    /** Saves a verified, validated, newer rules file and puts it to work (the 2.9 steps, unchanged). */
    private suspend fun applyNew(app: TrackerApp, prefs: Prefs, data: ByteArray, sig: String, out: RulesPack.Outcome.Ok) {
        File(dir(app), "pack.json.tmp").writeBytes(data)
        File(dir(app), "pack.sig.tmp").writeText(sig)
        File(dir(app), "pack.json.tmp").renameTo(File(dir(app), "pack.json"))
        File(dir(app), "pack.sig.tmp").renameTo(File(dir(app), "pack.sig"))
        val trackedBefore = SmsParser.trackedIds()
        RulesPack.apply(out.pack)
        prefs.packVersion = out.pack.version
        // 2.8: tell the accuracy check when the file switched safe mode on or its ext section was refused (counts only).
        runCatching { Reports.packEvents(app, prefs, out.pack) }
        // A sender the rules file now tracks: its older messages come in on the next Sync (only that sender's, not the
        // whole inbox; nothing duplicates: every message has a unique key).
        val newlyTracked = SmsParser.trackedIds() - trackedBefore
        if (newlyTracked.isNotEmpty()) {
            runCatching { app.repo.adoptTrackedCandidates() }
            prefs.pendingSenderReads = prefs.pendingSenderReads + newlyTracked
        }
        // Messages that could not be read before may be readable now. The snapshot of Needs review taken before and compared
        // after feeds the 2.8 `cleared` and `event:update-result` reports (sharing ON only).
        runCatching {
            // 3.0: marked done only when it finished; a re-read cut short is done again at the next start (TrackerApp).
            com.uaefinancial.tracker.core.Reread.run(out.pack.version, { prefs.rereadDoneVersion = it }) { app.repo.reparseWithReport() }
        }.getOrNull()?.let { r -> runCatching { Reports.afterReparse(app, prefs, r) } }
        // Whatever the new rules still could not read goes to the accuracy check again (the loop continues until Needs review is clear).
        if (com.uaefinancial.tracker.learn.Learning.enabled(prefs)) runCatching {
            // A message the rules file asked for with more words goes out in fuller form; the rest of what is still unread goes out as before.
            val ask = out.pack.sendMore
            for (m in app.repo.unreadMessages()) {
                val kind = if (com.uaefinancial.tracker.learn.Learning.wantsMore(prefs, m.sender, m.bank, m.body, ask) ||
                    com.uaefinancial.tracker.learn.Learning.takeAutoMore(prefs, m.sender, m.bank, m.body)) "unread-more" else "unread-again"
                com.uaefinancial.tracker.learn.Learning.queue(app, prefs, m.sender, m.bank, m.body, kind)
            }
        }
        // New category words in the rules file: re-check what the app itself filed under Other.
        runCatching { app.repo.reapplyAutoCategories() }
    }

    private fun fetch(url: String, maxBytes: Int): ByteArray? = try {
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = 15_000; c.readTimeout = 15_000
        c.instanceFollowRedirects = true
        if (c.responseCode != 200) null else c.inputStream.use { ins ->
            val buf = java.io.ByteArrayOutputStream()
            val chunk = ByteArray(8192)
            while (true) {
                val n = ins.read(chunk)
                if (n < 0) break
                buf.write(chunk, 0, n)
                if (buf.size() > maxBytes) return null // too large: refuse
            }
            buf.toByteArray()
        }
    } catch (e: Exception) { null }
}

/** 2.9.1: the background rules check (about every 6 hours, on a connection). A failed download is retried with backoff. */
class RulesCheckWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {
    override suspend fun doWork(): Result {
        val app = applicationContext as TrackerApp
        val r = runCatching { RulesUpdater.check(app, app.prefs, RulesFetch.Trigger.BACKGROUND) }.getOrDefault(RulesFetch.Result.FAILED)
        return if (r == RulesFetch.Result.FAILED) Result.retry() else Result.success()
    }
}
