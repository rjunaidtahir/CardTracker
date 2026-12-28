package com.uaefinancial.tracker.ui

import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Intent
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.HelpOutline
import androidx.compose.material.icons.outlined.AccountBalance
import androidx.compose.material.icons.outlined.BarChart
import androidx.compose.material.icons.outlined.CreditCard
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.automirrored.outlined.EventNote
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material.icons.outlined.Palette
import androidx.compose.material.icons.outlined.Payments
import androidx.compose.material.icons.outlined.RateReview
import androidx.compose.material.icons.outlined.Replay
import androidx.compose.material.icons.outlined.Explore
import androidx.compose.material.icons.outlined.TouchApp
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.uaefinancial.tracker.BuildConfig
import com.uaefinancial.tracker.R
import com.uaefinancial.tracker.core.HomeLayout
import com.uaefinancial.tracker.feedback.FeedbackConfig
import com.uaefinancial.tracker.learn.Learning
import com.uaefinancial.tracker.notify.NotifApps
import com.uaefinancial.tracker.parser.BankRules
import com.uaefinancial.tracker.widget.SummaryWidget

private val Sky = Color(0xFF2A8FCB)

/** One scrolling column of cards, the body of most settings pages. */
@Composable
private fun PageColumn(content: @Composable ColumnScope.() -> Unit) = Column(
    Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = Gutter).padding(top = 12.dp, bottom = 28.dp),
    verticalArrangement = Arrangement.spacedBy(12.dp), content = content,
)

@Composable
private fun Note(text: String, modifier: Modifier = Modifier) = Text(text, modifier, style = MaterialTheme.typography.bodySmall, color = Ink.muted)

// ================================================================ More

/** 3.0 More: you, your data, settings and help. */
@Composable
fun MoreScreen(vm: MainViewModel, reviewCount: Int, versionName: String, onOpen: (Route) -> Unit) {
    val name by vm.displayName.collectAsStateWithLifecycle()
    val counts by vm.smsCounts.collectAsStateWithLifecycle()
    val cards by vm.cards.collectAsStateWithLifecycle()
    val banks = cards.filter { !it.archived }.map { it.bank }.distinct().size
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        HeaderWash { TitleRow("More") }
        Column(Modifier.padding(horizontal = Gutter).padding(top = 12.dp, bottom = 28.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Panel(Modifier.fillMaxWidth()) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(56.dp).clip(CircleShape).background(Ink.hero), contentAlignment = Alignment.Center) {
                        Text((name.trim().firstOrNull() ?: 'F').uppercase(), style = MaterialTheme.typography.titleLarge, color = Ink.onAccent)
                    }
                    Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                        Text(name.trim().ifEmpty { "Your Fils" }, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        val total = counts.values.sum()
                        Note(if (total == 0) "No bank messages read yet" else "${counts["TRANSACTION"] ?: 0} transactions from $total bank messages")
                        Note("Stays on this phone")
                    }
                    SoftButton("Edit", { onOpen(Route.Appearance) })
                }
            }
            SectionTitle("Your data")
            TileRow {
                ToneTile(Icons.Outlined.WarningAmber, "Needs review", if (reviewCount == 0) "All clear" else "$reviewCount ${if (reviewCount == 1) "thing" else "things"} waiting", Ink.amber, { onOpen(Route.Review) }, Modifier.weight(1f), reviewCount)
                ToneTile(Icons.AutoMirrored.Outlined.EventNote, "Plan", "Budgets, fixed, goals", Ink.violet, { onOpen(Route.Plan(0)) }, Modifier.weight(1f))
            }
            TileRow {
                ToneTile(Icons.Outlined.BarChart, "Insights", "Days, months, merchants", Sky, { onOpen(Route.Insights(0)) }, Modifier.weight(1f))
                ToneTile(Icons.Outlined.Description, "Check a statement", "Add what is missing", Ink.green, { onOpen(Route.StatementCheck(null)) }, Modifier.weight(1f))
            }
            TileRow {
                ToneTile(Icons.Outlined.AccountBalance, "Bank senders", if (banks == 0) "Find your banks" else "$banks ${if (banks == 1) "bank" else "banks"} tracked", Ink.muted, { onOpen(Route.Senders) }, Modifier.weight(1f))
                ToneTile(Icons.Outlined.Payments, "Currency and export", "${Home.code}, PDF or Excel", Ink.red, { onOpen(Route.CurrencyExport(0)) }, Modifier.weight(1f))
            }
            SectionTitle("Settings")
            Panel(Modifier.fillMaxWidth(), padding = PaddingValues(horizontal = 14.dp, vertical = 6.dp)) {
                NavRow(Icons.Outlined.Notifications, "Messages and alerts", "Recording, notifications, limits", Ink.amber) { onOpen(Route.MessagesAlerts(0)) }
                NavRow(Icons.Outlined.Lock, "Security and backup", "App lock, privacy, restore", Ink.green) { onOpen(Route.SecurityBackup(0)) }
                NavRow(Icons.Outlined.Palette, "Appearance", "Theme, home layout, your name", Ink.violet) { onOpen(Route.Appearance) }
                NavRow(Icons.Outlined.CreditCard, "Lock and widget", "What you see outside the app", Sky) { onOpen(Route.LockWidget) }
            }
            SectionTitle("Help")
            Panel(Modifier.fillMaxWidth(), padding = PaddingValues(horizontal = 14.dp, vertical = 6.dp)) {
                NavRow(Icons.Outlined.Explore, "Take the tour", "Where everything is, in a minute", Ink.green) { onOpen(Route.Tour) }
                NavRow(Icons.Outlined.TouchApp, "Practise Fils", "Try four things safely", Ink.violet) { onOpen(Route.Practise) }
                NavRow(Icons.AutoMirrored.Outlined.HelpOutline, "Help and questions", "Is my data safe?", Sky) { onOpen(Route.Help) }
                NavRow(Icons.Outlined.Replay, "Run the setup again", "Banks and permissions", Ink.muted) { vm.restartOnboarding() }
                // Hidden whenever the form constants are not real, so a build never shows a dead button.
                if (FeedbackConfig.enabled) NavRow(Icons.Outlined.RateReview, stringResource(R.string.feedback_title), stringResource(R.string.feedback_row_subtitle), Ink.red) { onOpen(Route.Feedback) }
            }
            Note("Fils works offline. Your data stays on this phone.\nVersion $versionName", Modifier.padding(horizontal = 4.dp, vertical = 4.dp))
        }
    }
}

@Composable
private fun TileRow(content: @Composable androidx.compose.foundation.layout.RowScope.() -> Unit) =
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp), content = content)

// ================================================================ messages and alerts

/** [startTab]: 0 Messages, 1 Bank apps, 2 Alerts. */
@Composable
fun MessagesAlertsScreen(
    vm: MainViewModel, startTab: Int, liveOn: Boolean, onBack: () -> Unit, onLiveToggle: (Boolean) -> Unit, onSync: () -> Unit, onShowBatteryTip: () -> Unit,
    onRemindersToggle: (Boolean) -> Unit, onAlertsToggle: (Boolean) -> Unit,
) {
    var tab by rememberSaveable { mutableIntStateOf(startTab) }
    SubPage("Messages and alerts", "Choose what Fils reads and when it nudges you.", onBack) {
        Column(Modifier.fillMaxSize()) {
            Segments(listOf("Messages", "Bank apps", "Alerts"), tab, { tab = it }, Modifier.padding(horizontal = Gutter).padding(top = 12.dp))
            when (tab) {
                0 -> MessagesTab(vm, liveOn, onLiveToggle, onSync, onShowBatteryTip)
                1 -> BankAppsTab(vm)
                else -> {
                    val remindersOn by vm.remindersOn.collectAsStateWithLifecycle()
                    PageColumn {
                        Panel(Modifier.fillMaxWidth()) {
                            SettingSwitchRow("Card due-date reminders", "3 days before, 1 day before and on the due day while the minimum isn't paid.", remindersOn, onRemindersToggle)
                        }
                        Panel(Modifier.fillMaxWidth()) { AlertsSettings(vm, onAlertsToggle) }
                    }
                }
            }
        }
    }
}

@Composable
private fun MessagesTab(vm: MainViewModel, liveOn: Boolean, onLiveToggle: (Boolean) -> Unit, onSync: () -> Unit, onShowBatteryTip: () -> Unit) {
    val lastSyncAt by vm.lastSyncAt.collectAsStateWithLifecycle()
    val syncing by vm.syncing.collectAsStateWithLifecycle()
    var confirmReparse by remember { mutableStateOf(false) }
    if (confirmReparse) AlertDialog(
        onDismissRequest = { confirmReparse = false }, containerColor = Ink.surface,
        title = { Text("Re-read stored messages?") },
        text = { Text("Every bank SMS already stored is read again with the current rules. Your categories, fixes and typed entries are kept. Use this after updating the app.") },
        confirmButton = { TextButton(onClick = { confirmReparse = false; vm.reparseAll() }) { Text("Re-read") } },
        dismissButton = { TextButton(onClick = { confirmReparse = false }) { Text("Cancel") } },
    )
    PageColumn {
        Panel(Modifier.fillMaxWidth()) {
            SettingSwitchRow(
                "Record new messages automatically",
                if (liveOn) "On: each bank SMS is read as it arrives." else "Off: nothing runs in the background. Tap Sync to import.", liveOn, onLiveToggle,
            )
            Note(
                lastSyncAt?.let { "Last sync ${fmtDateTime(it)}. The next Sync reads newer messages." } ?: "Not synced yet. The first Sync imports all bank SMS on the phone.",
                Modifier.padding(top = 6.dp),
            )
            HeroButton(if (syncing) "Reading your messages…" else "Sync now", onSync, Modifier.fillMaxWidth().padding(top = 12.dp), enabled = !syncing)
        }
        if (liveOn) Panel(Modifier.fillMaxWidth(), onClick = onShowBatteryTip) {
            Text("Stop the phone putting Fils to sleep", style = MaterialTheme.typography.titleSmall)
            Note("Some phones put apps to sleep, and then new SMS are missed until you Sync. Tap to see how to stop it.")
        }
        Panel(Modifier.fillMaxWidth()) {
            Text("Something missing or old?", style = MaterialTheme.typography.titleSmall)
            SoftButton("Re-import whole inbox", { vm.resetSyncPointer() }, Modifier.fillMaxWidth().padding(top = 10.dp))
            Note("The next Sync then reads every bank SMS on the phone again. Nothing is added twice.", Modifier.padding(top = 4.dp))
            SoftButton("Re-read stored", { confirmReparse = true }, Modifier.fillMaxWidth().padding(top = 10.dp))
            Note("Reads the messages already in Fils again with the newest rules.", Modifier.padding(top = 4.dp))
        }
    }
}

/** "Choose bank apps": whose notifications may be read. The list is loaded away from the main thread. */
@Composable
private fun BankAppsTab(vm: MainViewModel) {
    val ctx = LocalContext.current
    val picked by vm.notifApps.collectAsStateWithLifecycle()
    val installed by vm.installedApps.collectAsStateWithLifecycle()
    var access by remember { mutableStateOf(NotifApps.hasAccess(ctx)) }
    val settingsLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        access = NotifApps.hasAccess(ctx)
        vm.refreshNotifApps()
    }
    LaunchedEffect(Unit) { vm.refreshNotifApps() }
    LaunchedEffect(access) { if (access) vm.loadInstalledApps() }
    var query by rememberSaveable { mutableStateOf("") }
    var showAll by rememberSaveable { mutableStateOf(false) }
    // An app Fils can't name a bank for: ask, so its alerts and your bank's SMS end up on the same bank.
    var asking by remember { mutableStateOf<Pair<String, String>?>(null) }
    asking?.let { (pkg, label) -> WhichBankDialog(label, onPick = { bank -> vm.setNotifApp("$pkg\t$label", true, bank); asking = null }, onDismiss = { asking = null }) }
    fun toggle(pkg: String, label: String, on: Boolean) {
        if (on && NotifApps.bankFor(pkg, label) == null) asking = pkg to label else vm.setNotifApp("$pkg\t$label", on)
    }
    val pickedPkgs = picked.map { it.substringBefore('\t') }.toSet()
    val apps = installed
    val q = query.trim().lowercase()
    val noLikely = apps != null && apps.none { (pkg, label) -> pkg in pickedPkgs || NotifApps.looksLikeBank(pkg, label) }
    val everything = showAll || noLikely
    val rows = remember(apps, q, everything, pickedPkgs) {
        apps.orEmpty().filter { (pkg, label) -> if (q.isNotEmpty()) label.lowercase().contains(q) else everything || pkg in pickedPkgs || NotifApps.looksLikeBank(pkg, label) }
            .sortedWith(compareByDescending<Pair<String, String>> { it.first in pickedPkgs }.thenBy { it.second.lowercase() })
    }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = Gutter, end = Gutter, top = 12.dp, bottom = 28.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        item(key = "intro") {
            Panel(Modifier.fillMaxWidth()) {
                Text("Bank app notifications", style = MaterialTheme.typography.titleMedium)
                Note("Some banks tell you about a spend only inside their app, not by SMS. Allow notification access, then tick your bank apps. Only the apps you tick are read; every other notification is ignored. Nothing leaves your phone.", Modifier.padding(top = 4.dp))
                SoftButton(
                    if (access) "Notification access: on (change)" else "Turn on notification access",
                    { settingsLauncher.launch(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)) }, Modifier.fillMaxWidth().padding(top = 10.dp),
                )
            }
        }
        if (!access) return@LazyColumn
        if (apps == null) {
            item(key = "loading") {
                Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp); Spacer(Modifier.width(10.dp)); Text("Loading apps…", color = Ink.muted)
                }
            }
            return@LazyColumn
        }
        item(key = "search") {
            OutlinedTextField(query, { query = it }, singleLine = true, label = { Text("Search your apps (Mashreq, Samsung Wallet…)") }, modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(18.dp))
        }
        item(key = "heading") { SectionTitle(if (q.isNotEmpty()) "Matching apps" else if (everything) "All your apps" else "Likely bank and wallet apps") }
        if (rows.isEmpty()) item(key = "none") { Note("No match. Try another name, or show all apps.") }
        items(rows, key = { it.first }) { (pkg, label) ->
            val on = pkg in pickedPkgs
            Panel(Modifier.fillMaxWidth(), onClick = { toggle(pkg, label, !on) }, padding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    AppLogo(pkg)
                    Text(label, Modifier.weight(1f).padding(horizontal = 12.dp), style = MaterialTheme.typography.titleSmall)
                    Checkbox(on, { toggle(pkg, label, it) })
                }
            }
        }
        if (q.isEmpty() && !noLikely) item(key = "all") { SoftButton(if (showAll) "Show only likely bank apps" else "Show all my apps", { showAll = !showAll }, Modifier.fillMaxWidth()) }
    }
}

@Composable
private fun WhichBankDialog(app: String, onPick: (String?) -> Unit, onDismiss: () -> Unit) {
    var query by remember { mutableStateOf("") }
    val names = remember { BankRules.banks.map { it.name }.distinct().sorted() }
    val list = names.filter { query.isBlank() || it.contains(query.trim(), ignoreCase = true) }
    AlertDialog(
        onDismissRequest = onDismiss, containerColor = Ink.surface,
        title = { Text("Which bank is $app?") },
        text = {
            Column {
                Note("Fils doesn't know this app. Choose its bank, so its alerts and the bank's SMS are read the same way and count once.")
                OutlinedTextField(query, { query = it }, label = { Text("Search banks") }, singleLine = true, modifier = Modifier.fillMaxWidth().padding(top = 8.dp))
                LazyColumn(Modifier.height(280.dp).padding(top = 8.dp)) {
                    item(key = "none") {
                        Text("Not listed, or a wallet: use \"$app\"", Modifier.fillMaxWidth().clickable { onPick(null) }.padding(vertical = 12.dp), style = MaterialTheme.typography.titleSmall, color = Ink.green)
                    }
                    items(list, key = { it }) { b -> Text(b, Modifier.fillMaxWidth().clickable { onPick(b) }.padding(vertical = 12.dp), style = MaterialTheme.typography.bodyLarge) }
                }
            }
        },
        confirmButton = {}, dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

// ================================================================ security and backup

/** [startTab]: 0 Lock, 1 Privacy, 2 Backup. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SecurityBackupScreen(
    vm: MainViewModel, startTab: Int, biometricAvailable: Boolean, onBack: () -> Unit, onExportBackup: () -> Unit, onImportBackup: () -> Unit, onExportMasked: () -> Unit,
) {
    var tab by rememberSaveable { mutableIntStateOf(startTab) }
    SubPage("Security and backup", "Your money is your business.", onBack) {
        Column(Modifier.fillMaxSize()) {
            Segments(listOf("Lock", "Privacy", "Backup"), tab, { tab = it }, Modifier.padding(horizontal = Gutter).padding(top = 12.dp))
            when (tab) {
                0 -> LockTab(vm, biometricAvailable)
                1 -> PrivacyTab(vm, onExportMasked)
                else -> BackupTab(onExportBackup, onImportBackup)
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun LockTab(vm: MainViewModel, biometricAvailable: Boolean) {
    val lockOn by vm.lockEnabled.collectAsStateWithLifecycle()
    val bioOn by vm.biometricOn.collectAsStateWithLifecycle()
    val timeout by vm.lockTimeoutMs.collectAsStateWithLifecycle()
    var settingPin by remember { mutableStateOf(false) }
    if (settingPin) SetPinDialog(onSet = { pin -> if (vm.enableLock(pin)) settingPin = false }, onDismiss = { settingPin = false })
    PageColumn {
        Panel(Modifier.fillMaxWidth()) {
            SettingSwitchRow("App lock", "A PIN (4–8 digits), with fingerprint or face if your phone has it.", lockOn) { on -> if (on) settingPin = true else vm.disableLock() }
            if (lockOn) {
                if (biometricAvailable) SettingSwitchRow("Use fingerprint / face", "The PIN still works as a fallback.", bioOn) { vm.setBiometric(it) }
                Text("Lock again after", style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = 12.dp, bottom = 8.dp))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(0L to "Immediately", 60_000L to "1 minute", 300_000L to "5 minutes", 900_000L to "15 minutes").forEach { (ms, label) -> Pill(label, timeout == ms, onClick = { vm.setLockTimeout(ms) }) }
                }
                SoftButton("Change PIN", { settingPin = true }, Modifier.fillMaxWidth().padding(top = 14.dp))
            }
        }
    }
}

@Composable
private fun PrivacyTab(vm: MainViewModel, onExportMasked: () -> Unit) {
    val share by vm.shareConsent.collectAsStateWithLifecycle()
    val rulesVersion by vm.rulesVersion.collectAsStateWithLifecycle()
    val rulesChecked by vm.rulesCheckedAt.collectAsStateWithLifecycle()
    val unread by vm.failedSms.collectAsStateWithLifecycle()
    val held by vm.heldReadings.collectAsStateWithLifecycle()
    PageColumn {
        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(28.dp)).background(Ink.hero).padding(20.dp)) {
            Text("Private by design", style = MaterialTheme.typography.labelLarge, color = Ink.onAccent)
            Text("Your messages, amounts and cards stay on this phone.", style = MaterialTheme.typography.titleLarge, color = Ink.onAccent, modifier = Modifier.padding(top = 4.dp))
        }
        Panel(Modifier.fillMaxWidth()) {
            SettingSwitchRow(
                "Help Fils learn", "When a bank message can't be read, or you fix one, only its shape is shared: no amounts, names, numbers or card digits. Never OTPs, never tied to you.",
                share == Learning.ON,
            ) { vm.setShareConsent(it) }
        }
        Panel(Modifier.fillMaxWidth()) {
            Text("Reading rules", style = MaterialTheme.typography.titleSmall)
            Note("Fils downloads a signed list of banks and reading rules (data only) about once a day, so it can read new bank formats without an update.", Modifier.padding(top = 4.dp))
            Note("Version $rulesVersion, last checked ${if (rulesChecked > 0) fmtDateTime(rulesChecked) else "not yet"}. Needs review: ${unread.size} not read, ${held.size} on hold.", Modifier.padding(top = 8.dp))
            SoftButton("Check for new rules now", { vm.checkRulesNow() }, Modifier.fillMaxWidth().padding(top = 10.dp))
        }
        // Test-only tool: debug and beta builds only, never in the Play build (2.8 spec 18.2).
        if (BuildConfig.TEST_TOOLS) Panel(Modifier.fillMaxWidth()) {
            Text("Export masked messages for testing", style = MaterialTheme.typography.titleSmall)
            Note("Saves a text file on this phone, only when you tap. Each line is a message shape (no amounts, names, merchants, card digits or dates) next to what the app decided it was. Read it, then share it only if you want to. Nothing is uploaded.", Modifier.padding(top = 4.dp))
            SoftButton("Export masked messages", onExportMasked, Modifier.fillMaxWidth().padding(top = 10.dp))
        }
    }
}

@Composable
private fun BackupTab(onExport: () -> Unit, onImport: () -> Unit) {
    var confirm by remember { mutableStateOf(false) }
    if (confirm) AlertDialog(
        onDismissRequest = { confirm = false }, containerColor = Ink.surface,
        title = { Text("Restore a backup?") },
        text = { Text("Messages, typed entries and settings from the backup are added to what's already here (nothing is deleted). Then everything is re-read.") },
        confirmButton = { TextButton(onClick = { confirm = false; onImport() }) { Text("Choose file") } },
        dismissButton = { TextButton(onClick = { confirm = false }) { Text("Cancel") } },
    )
    PageColumn {
        Panel(Modifier.fillMaxWidth()) {
            Text("Back up", style = MaterialTheme.typography.titleMedium)
            Note("A .zip you save where you like (Drive, Files, email). Includes messages, typed entries, cards, categories and settings. all_transactions.csv inside opens in Excel.", Modifier.padding(top = 4.dp))
            HeroButton("Back up", onExport, Modifier.fillMaxWidth().padding(top = 12.dp))
        }
        Panel(Modifier.fillMaxWidth()) {
            Text("Restore", style = MaterialTheme.typography.titleMedium)
            Note("Restoring adds to what is here; nothing is deleted.", Modifier.padding(top = 4.dp))
            SoftButton("Choose a file", { confirm = true }, Modifier.fillMaxWidth().padding(top = 12.dp))
        }
    }
}

// ================================================================ appearance

@Composable
fun AppearanceScreen(vm: MainViewModel, onBack: () -> Unit) {
    val themeId by vm.themeId.collectAsStateWithLifecycle()
    val layout by vm.homeLayoutId.collectAsStateWithLifecycle()
    val name by vm.displayName.collectAsStateWithLifecycle()
    var nameText by remember(name) { mutableStateOf(name) }
    SubPage("Appearance", "Make Fils yours.", onBack) {
        PageColumn {
            SectionTitle("Theme")
            AppThemes.all.chunked(4).forEach { row ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    row.forEach { p -> ThemeTile(p, p.id == themeId, Modifier.weight(1f)) { vm.setTheme(p.id) } }
                    repeat(4 - row.size) { Spacer(Modifier.weight(1f)) }
                }
            }
            Note("Colours for the whole app. Card tiles keep their own looks.")
            SectionTitle("Home layout")
            Panel(Modifier.fillMaxWidth(), padding = PaddingValues(horizontal = 14.dp, vertical = 6.dp)) {
                HomeLayout.presets.forEachIndexed { i, p ->
                    val on = p.id == layout
                    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).clickable(role = Role.RadioButton) { vm.setHomeLayout(p.id) }.padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                        IconBadge(Icons.Outlined.BarChart, listColor(i + 2), 44.dp)
                        Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                            Text(p.name, style = MaterialTheme.typography.titleSmall)
                            Note(p.note)
                        }
                        if (on) Icon(Icons.Rounded.Check, "In use", tint = Ink.green) else Text("Use", style = MaterialTheme.typography.labelLarge, color = Ink.green)
                    }
                }
            }
            SectionTitle("Your name")
            Panel(Modifier.fillMaxWidth()) {
                OutlinedTextField(nameText, { nameText = it.take(40) }, label = { Text("Shown on Home and on reports") }, singleLine = true, modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(16.dp))
                HeroButton("Save", { vm.setDisplayName(nameText) }, Modifier.fillMaxWidth().padding(top = 12.dp), enabled = nameText.trim() != name)
            }
        }
    }
}

@Composable
private fun ThemeTile(p: Palette, on: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val shape = RoundedCornerShape(18.dp)
    Column(
        modifier.clip(shape).border(2.dp, if (on) Ink.text else Color.Transparent, shape).clickable(role = Role.RadioButton, onClick = onClick)
            .semantics { contentDescription = p.name + if (on) ", in use" else "" }.padding(6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Column(Modifier.fillMaxWidth().height(62.dp).clip(RoundedCornerShape(14.dp)).background(p.bg).border(1.dp, Ink.border, RoundedCornerShape(14.dp)).padding(10.dp), verticalArrangement = Arrangement.Center) {
            Box(Modifier.fillMaxWidth().height(14.dp).clip(RoundedCornerShape(6.dp)).background(p.accent))
            Box(Modifier.padding(top = 6.dp).fillMaxWidth(0.6f).height(6.dp).clip(RoundedCornerShape(3.dp)).background(p.accent2))
        }
        Text(p.name, style = MaterialTheme.typography.labelMedium, textAlign = TextAlign.Center, maxLines = 2, modifier = Modifier.padding(top = 6.dp))
    }
}

// ================================================================ currency and export

/** [startTab]: 0 Currency, 1 Rates, 2 Export. */
@Composable
fun CurrencyExportScreen(vm: MainViewModel, startTab: Int, onBack: () -> Unit, onPdf: () -> Unit, onCsv: () -> Unit) {
    var tab by rememberSaveable { mutableIntStateOf(startTab) }
    val rates by vm.rates.collectAsStateWithLifecycle()
    val period by vm.period.collectAsStateWithLifecycle()
    var pickHome by remember { mutableStateOf(false) }
    var pickPeriod by remember { mutableStateOf(false) }
    if (pickHome) HomeCurrencyDialog(Home.code, onPick = { pickHome = false; if (it != Home.code) vm.setHomeCurrency(it) }, onDismiss = { pickHome = false })
    if (pickPeriod) PeriodSheet(period, vm) { pickPeriod = false }
    SubPage("Currency and export", "For spends at home and away.", onBack) {
        Column(Modifier.fillMaxSize()) {
            Segments(listOf("Currency", "Rates", "Export"), tab, { tab = it }, Modifier.padding(horizontal = Gutter).padding(top = 12.dp))
            when (tab) {
                0 -> PageColumn {
                    Panel(Modifier.fillMaxWidth()) {
                        Text("Home currency", style = MaterialTheme.typography.bodySmall, color = Ink.muted)
                        Text(Home.code, style = MaterialTheme.typography.displaySmall)
                        Note("Totals, budgets, alerts and reports use it. Changing it reads your messages again.")
                        SoftButton("Change home currency", { pickHome = true }, Modifier.fillMaxWidth().padding(top = 12.dp))
                    }
                }
                1 -> RatesScreen(rates, inHome = { vm.rateInHome(it) }, onSave = { c, r -> vm.setRate(c, r) })
                else -> PageColumn {
                    Panel(Modifier.fillMaxWidth()) {
                        Text("Report for", style = MaterialTheme.typography.bodySmall, color = Ink.muted)
                        FilterPill(period.pillName(), { pickPeriod = true }, Modifier.padding(top = 6.dp))
                        Note("All counted cards are included.", Modifier.padding(top = 6.dp))
                    }
                    Panel(Modifier.fillMaxWidth()) {
                        Text("PDF report", style = MaterialTheme.typography.titleSmall)
                        Note("Summary, category chart, budgets, cards and every transaction")
                        HeroButton("Make PDF", onPdf, Modifier.fillMaxWidth().padding(top = 12.dp))
                    }
                    Panel(Modifier.fillMaxWidth()) {
                        Text("Excel (CSV)", style = MaterialTheme.typography.titleSmall)
                        Note("The same figures as a spreadsheet")
                        SoftButton("Make CSV", onCsv, Modifier.fillMaxWidth().padding(top = 12.dp))
                    }
                }
            }
        }
    }
}

// ================================================================ lock and widget

@Composable
fun LockWidgetScreen(vm: MainViewModel, onBack: () -> Unit, onLock: () -> Unit) {
    val ctx = LocalContext.current
    val lockOn by vm.lockEnabled.collectAsStateWithLifecycle()
    val manager = remember { AppWidgetManager.getInstance(ctx) }
    SubPage("Lock and widget", "Fils outside the app.", onBack) {
        PageColumn {
            SectionTitle("Lock")
            Panel(Modifier.fillMaxWidth()) {
                Text(if (lockOn) "App lock is on" else "App lock is off", style = MaterialTheme.typography.titleMedium)
                Note(if (lockOn) "Fils asks for your PIN, fingerprint or face when you open it." else "Anyone holding your unlocked phone can open Fils.")
                SoftButton(if (lockOn) "Change the lock" else "Set up a lock", onLock, Modifier.fillMaxWidth().padding(top = 12.dp))
            }
            SectionTitle("Widget")
            Panel(Modifier.fillMaxWidth()) {
                Text("Your spending on the home screen", style = MaterialTheme.typography.titleMedium)
                Note("The Fils widget shows this month's total and what is due next. Its amounts can be seen without unlocking Fils.")
                if (manager.isRequestPinAppWidgetSupported) HeroButton("Add the widget", { manager.requestPinAppWidget(ComponentName(ctx, SummaryWidget::class.java), null, null) }, Modifier.fillMaxWidth().padding(top = 12.dp))
                else Note("Hold an empty spot on your home screen, choose Widgets, then Fils.", Modifier.padding(top = 8.dp))
            }
        }
    }
}
