package com.uaefinancial.tracker.notify

import android.app.Notification
import android.content.Context
import android.content.pm.PackageManager
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import androidx.core.app.NotificationManagerCompat
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.workDataOf
import com.uaefinancial.tracker.TrackerApp
import com.uaefinancial.tracker.data.Prefs
import com.uaefinancial.tracker.data.SmsSource
import com.uaefinancial.tracker.parser.ParseResult
import com.uaefinancial.tracker.parser.SmsParser
import com.uaefinancial.tracker.sms.ProcessSmsWorker

/**
 * Reads notifications from the bank apps you ticked (More → Messages and alerts → Bank apps), for banks that
 * announce spends only inside their app. Every other app's notification is ignored: only its name is noted, so it
 * can be offered in the list. The text goes through the same reader as an SMS and is never uploaded.
 */
class BankNotificationService : NotificationListenerService() {

    /** On connect, note the apps that already have notifications showing, so the list isn't empty. */
    override fun onListenerConnected() {
        runCatching {
            val prefs = (applicationContext as TrackerApp).prefs
            activeNotifications?.forEach { sbn ->
                val pkg = sbn.packageName ?: return@forEach
                if (pkg != packageName && pkg != "android" && pkg != "com.android.systemui") {
                    NotifApps.noteSeen(prefs, pkg, NotifApps.labelOf(applicationContext, pkg))
                }
            }
        }
    }

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        if (sbn == null) return
        runCatching { handle(sbn) }
    }

    private fun handle(sbn: StatusBarNotification) {
        val pkg = sbn.packageName ?: return
        if (pkg == packageName || pkg == "android" || pkg == "com.android.systemui") return
        val n = sbn.notification ?: return
        if (n.flags and Notification.FLAG_GROUP_SUMMARY != 0) return
        if (sbn.isOngoing) return
        val prefs = (applicationContext as TrackerApp).prefs
        val chosen = prefs.notifApps.firstOrNull { it.substringBefore('\t') == pkg }
        if (chosen == null) {
            NotifApps.noteSeen(prefs, pkg, NotifApps.labelOf(applicationContext, pkg))
            return
        }
        val extras = n.extras ?: return
        val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty().trim()
        // 2.8 (lever notificationBanks): the rules file may name the bank of an app you chose (a wallet, e& money...), so its
        // notifications are read with that bank's rules. Only apps you ticked are ever read; otherwise the app's name is used.
        val label = com.uaefinancial.tracker.parser.RulesPack.notificationBankFor(pkg, title)?.bank ?: chosen.substringAfter('\t', pkg)
        val text = (extras.getCharSequence(Notification.EXTRA_BIG_TEXT) ?: extras.getCharSequence(Notification.EXTRA_TEXT))
            ?.toString().orEmpty().trim()
        if (text.isEmpty()) return
        val body = if (title.isNotEmpty() && !text.contains(title, ignoreCase = true)) "$title. $text" else text
        val now = System.currentTimeMillis()
        // One-time codes never reach the work queue.
        val quick = SmsParser.parse(label, body, now)
        if (quick is ParseResult.Ignored && !quick.store) return
        // The event's own time, which stays the same when the app rewrites its notification (an update is not a second purchase).
        val sent = n.`when`.takeIf { it > 0 && kotlin.math.abs(sbn.postTime - it) < 24 * 60 * 60 * 1000L } ?: sbn.postTime
        val req = OneTimeWorkRequestBuilder<ProcessSmsWorker>()
            .setInputData(workDataOf("sender" to label, "body" to body, "receivedAt" to now, "sentAt" to sent, "source" to SmsSource.NOTIF))
            .build()
        WorkManager.getInstance(applicationContext).enqueue(req)
    }
}

/** Which apps' notifications are read. Lists hold "package<TAB>app name". */
object NotifApps {
    fun hasAccess(context: Context): Boolean =
        context.packageName in NotificationManagerCompat.getEnabledListenerPackages(context)

    fun labelOf(context: Context, pkg: String): String = runCatching {
        val pm = context.packageManager
        pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString()
    }.getOrDefault(pkg)

    /** Every app with a launcher icon (needs the <queries> entry in the manifest, not the all-packages permission). Label first, own app left out. */
    fun installed(context: Context): List<Pair<String, String>> = runCatching {
        val pm = context.packageManager
        val intent = android.content.Intent(android.content.Intent.ACTION_MAIN).addCategory(android.content.Intent.CATEGORY_LAUNCHER)
        pm.queryIntentActivities(intent, 0)
            .map { it.activityInfo.packageName to it.loadLabel(pm).toString() }
            .filter { it.first != context.packageName }
            .distinctBy { it.first }
            .sortedBy { it.second.lowercase() }
    }.getOrDefault(emptyList())

    private val bankish = Regex(
        "bank|mashreq|wio|enbd|emirates nbd|adcb|hsbc|rakbank|\\bcbd\\b|\\bdib\\b|\\bfab\\b|\\bliv\\b|wallet|samsung pay|\\bpay\\b|card|finance|money|islamic|credit|hbl|meezan|\\bubl\\b|alfalah|jazzcash|easypaisa|sadapay|nayapay|hdfc|icici|\\bsbi\\b|axis|kotak|paytm|phonepe|revolut|monzo|wise|chase|citi|barclays|lloyds|natwest|santander|payit|ruya|nbf|nbad|noor|carrefour|mclaren",
        RegexOption.IGNORE_CASE,
    )

    /** A guess at which apps are banks or wallets, only to list them first. */
    fun looksLikeBank(pkg: String, label: String): Boolean = bankish.containsMatchIn(label) || bankish.containsMatchIn(pkg)

    /** The bank an app belongs to, when Fils knows it (from the rules file or the app's name); null = ask. */
    fun bankFor(pkg: String, label: String): String? =
        com.uaefinancial.tracker.parser.RulesPack.notificationBankFor(pkg, "")?.bank ?: com.uaefinancial.tracker.parser.SmsParser.anyBankFor(label)?.name

    fun noteSeen(prefs: Prefs, pkg: String, label: String) {
        val seen = prefs.seenNotifApps
        if (seen.any { it.substringBefore('\t') == pkg }) return
        if (seen.size >= 80) return
        prefs.seenNotifApps = seen + "$pkg\t$label"
    }
}
