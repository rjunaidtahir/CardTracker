package com.uaefinancial.tracker.ui

import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.HelpOutline
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.AccountBalance
import androidx.compose.material.icons.filled.Backup
import androidx.compose.material.icons.filled.CurrencyExchange
import androidx.compose.material.icons.filled.Payments
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.EventRepeat
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.IosShare
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material.icons.filled.RateReview
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Badge
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.uaefinancial.tracker.data.SmsEntity
import com.uaefinancial.tracker.parser.BankRules
import com.uaefinancial.tracker.parser.CardType
import com.uaefinancial.tracker.parser.TxnType

// ================================================================== More tab

/** Everything that isn't a daily screen: data tools, settings and help, in plain sections. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun MoreScreen(
    vm: MainViewModel,
    reviewCount: Int,
    liveOn: Boolean,
    lastSyncAt: Long?,
    biometricAvailable: Boolean,
    versionName: String,
    onOpen: (Route) -> Unit,
    onLiveToggle: (Boolean) -> Unit,
    onShowBatteryTip: () -> Unit,
    onRemindersToggle: (Boolean) -> Unit,
    onAlertsToggle: (Boolean) -> Unit,
    onExportBackup: () -> Unit,
    onExportMasked: () -> Unit,
    onImportBackup: () -> Unit,
    onExportReport: () -> Unit,
) {
    val themeId by vm.themeId.collectAsStateWithLifecycle()
    val remindersOn by vm.remindersOn.collectAsStateWithLifecycle()
    val lockOn by vm.lockEnabled.collectAsStateWithLifecycle()
    val bioOn by vm.biometricOn.collectAsStateWithLifecycle()
    val timeout by vm.lockTimeoutMs.collectAsStateWithLifecycle()
    val name by vm.displayName.collectAsStateWithLifecycle()
    var settingPin by remember { mutableStateOf(false) }
    var confirmImport by remember { mutableStateOf(false) }
    var confirmReparse by remember { mutableStateOf(false) }
    var pickHome by remember { mutableStateOf(false) }

    if (pickHome) HomeCurrencyDialog(current = Home.code, onPick = { pickHome = false; if (it != Home.code) vm.setHomeCurrency(it) }, onDismiss = { pickHome = false })
    if (settingPin) SetPinDialog(onSet = { pin -> if (vm.enableLock(pin)) settingPin = false }, onDismiss = { settingPin = false })
    if (confirmImport) {
        AlertDialog(
            onDismissRequest = { confirmImport = false },
            containerColor = Ink.surface,
            title = { Text("Restore a backup?") },
            text = { Text("Messages, typed entries and settings from the backup are added to what's already here (nothing is deleted). Then everything is re-read.") },
            confirmButton = { TextButton(onClick = { confirmImport = false; onImportBackup() }) { Text("Choose file") } },
            dismissButton = { TextButton(onClick = { confirmImport = false }) { Text("Cancel") } },
        )
    }
    if (confirmReparse) {
        AlertDialog(
            onDismissRequest = { confirmReparse = false },
            containerColor = Ink.surface,
            title = { Text("Re-read stored messages?") },
            text = { Text("Every bank SMS already stored is read again with the current rules. Your categories, fixes and typed entries are kept. Use this after updating the app.") },
            confirmButton = { TextButton(onClick = { confirmReparse = false; vm.reparseAll() }) { Text("Re-read") } },
            dismissButton = { TextButton(onClick = { confirmReparse = false }) { Text("Cancel") } },
        )
    }

    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        // ---- data
        item {
            MenuGroup("Your data") {
                MenuRow(Icons.Filled.RateReview, "Needs review", "Bank messages the app couldn't read", badge = reviewCount) { onOpen(Route.Review) }
                MenuRow(Icons.Filled.AccountBalance, "Bank senders", "Which SMS senders are your banks; add one the app doesn't know") { onOpen(Route.Senders) }
                MenuRow(Icons.Filled.EventRepeat, "Fixed payments", "Rent, fees, loans without SMS: reminders and totals") { onOpen(Route.FixedPayments) }
                MenuRow(Icons.Filled.PictureAsPdf, "Check a statement PDF", "Compare a bank statement with what the app recorded") { onOpen(Route.StatementCheck(null)) }
                MenuRow(Icons.Filled.IosShare, "Export report", "PDF or Excel (CSV) for the selected period", onClick = onExportReport)
                MenuRow(Icons.Filled.CurrencyExchange, "Exchange rates", "Rates used to show foreign spends in ${Home.code}") { onOpen(Route.Rates) }
                MenuRow(Icons.Filled.Payments, "Home currency", "${Home.code}: totals, budgets and reports are in it") { pickHome = true }
            }
        }
        // ---- messages
        item {
            MenuGroup("Bank messages") {
                SettingSwitchRow(
                    "Record new messages automatically",
                    "Reads each bank SMS as it arrives. When off, nothing runs in the background: tap Sync (↻) to import.",
                    liveOn, onLiveToggle,
                )
                if (liveOn) TextButton(onClick = onShowBatteryTip) { Text("Keep it working: stop the phone putting the app to sleep") }
                Text(
                    if (lastSyncAt == null) "Not synced yet. The first Sync imports all bank SMS on the phone."
                    else "Last sync ${fmtDateTime(lastSyncAt)}. The next Sync reads newer messages.",
                    style = MaterialTheme.typography.bodySmall, color = Ink.muted, modifier = Modifier.padding(top = 4.dp),
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 8.dp)) {
                    OutlinedButton(onClick = { vm.resetSyncPointer() }) { Text("Re-import whole inbox", maxLines = 1) }
                    OutlinedButton(onClick = { confirmReparse = true }) { Text("Re-read stored", maxLines = 1) }
                }
            }
        }
        // ---- notifications
        item {
            MenuGroup("Notifications") {
                SettingSwitchRow(
                    "Card due-date reminders",
                    "3 days before, 1 day before and on the due day while the minimum isn't paid.",
                    remindersOn, onRemindersToggle,
                )
                Spacer(Modifier.height(12.dp))
                AlertsSettings(vm, onAlertsToggle)
            }
        }
        // ---- bank-app notifications
        item {
            val ctx = androidx.compose.ui.platform.LocalContext.current
            val picked by vm.notifApps.collectAsStateWithLifecycle()
            val seen by vm.seenNotifApps.collectAsStateWithLifecycle()
            var access by remember { mutableStateOf(com.uaefinancial.tracker.notify.NotifApps.hasAccess(ctx)) }
            val settingsLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
                access = com.uaefinancial.tracker.notify.NotifApps.hasAccess(ctx)
                vm.refreshNotifApps()
            }
            LaunchedEffect(Unit) { vm.refreshNotifApps() }
            MenuGroup("Bank app notifications") {
                Text(
                    "Some banks (mostly neobanks) tell you about a spend only inside their app, not by SMS. " +
                        "Allow notification access, then tick your bank apps. Only the apps you tick are read; every other notification is ignored. Nothing leaves your phone.",
                    style = MaterialTheme.typography.bodySmall, color = Ink.muted,
                )
                OutlinedButton(
                    onClick = { settingsLauncher.launch(android.content.Intent(android.provider.Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)) },
                    modifier = Modifier.padding(top = 8.dp),
                ) { Text(if (access) "Notification access: on (change)" else "Turn on notification access") }
                if (access) {
                    val installed = remember { com.uaefinancial.tracker.notify.NotifApps.installed(ctx) }
                    var query by remember { mutableStateOf("") }
                    var showAll by remember { mutableStateOf(false) }
                    val pickedPkgs = picked.map { it.substringBefore('\t') }.toSet()
                    OutlinedTextField(
                        value = query, onValueChange = { query = it }, singleLine = true,
                        label = { Text("Search your apps (Mashreq, Samsung Wallet…)") },
                        modifier = Modifier.fillMaxWidth().padding(top = 10.dp),
                    )
                    val q = query.trim().lowercase()
                    // No app looks like a bank: show them all rather than an empty list.
                    val noLikely = installed.none { (pkg, label) -> pkg in pickedPkgs || com.uaefinancial.tracker.notify.NotifApps.looksLikeBank(pkg, label) }
                    val everything = showAll || noLikely
                    val rows = installed.filter { (pkg, label) ->
                        when {
                            q.isNotEmpty() -> label.lowercase().contains(q)
                            everything -> true
                            else -> pkg in pickedPkgs || com.uaefinancial.tracker.notify.NotifApps.looksLikeBank(pkg, label)
                        }
                    }.sortedWith(compareByDescending<Pair<String, String>> { it.first in pickedPkgs }.thenBy { it.second.lowercase() })
                    Text(
                        if (q.isNotEmpty()) "Matching apps" else if (everything) "All your apps" else "Likely bank and wallet apps",
                        style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = 10.dp),
                    )
                    if (rows.isEmpty()) {
                        Text("No match. Try another name, or show all apps.", style = MaterialTheme.typography.bodySmall, color = Ink.muted)
                    }
                    rows.forEach { (pkg, label) ->
                        val on = pkg in pickedPkgs
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().clickable { vm.setNotifApp("$pkg\t$label", !on) }) {
                            Checkbox(checked = on, onCheckedChange = { vm.setNotifApp("$pkg\t$label", it) })
                            AppLogo(pkg)
                            Spacer(Modifier.width(12.dp))
                            Text(label, modifier = Modifier.weight(1f))
                        }
                    }
                    if (q.isEmpty() && !noLikely) {
                        TextButton(onClick = { showAll = !showAll }) { Text(if (showAll) "Show only likely bank apps" else "Show all my apps") }
                    }
                }
            }
        }
        // ---- security
        item {
            MenuGroup("Security") {
                SettingSwitchRow("App lock", "A PIN (4–8 digits), with fingerprint or face if your phone has it.", lockOn) { on ->
                    if (on) settingPin = true else vm.disableLock()
                }
                if (lockOn) {
                    Text("Lock again after", style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = 10.dp))
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(0L to "Immediately", 60_000L to "1 min", 300_000L to "5 min", 900_000L to "15 min").forEach { (ms, label) ->
                            FilterChip(selected = timeout == ms, onClick = { vm.setLockTimeout(ms) }, label = { Text(label) })
                        }
                    }
                    if (biometricAvailable) SettingSwitchRow("Use fingerprint / face", "The PIN still works as a fallback.", bioOn) { vm.setBiometric(it) }
                    TextButton(onClick = { settingPin = true }) { Text("Change PIN") }
                }
                Text(
                    "Your messages, amounts and cards stay on this phone. The app never uploads them.",
                    style = MaterialTheme.typography.bodySmall, color = Ink.muted, modifier = Modifier.padding(top = 6.dp),
                )
            }
        }
        // ---- helping the app learn
        item {
            val share by vm.shareConsent.collectAsStateWithLifecycle()
            MenuGroup("Help Fils learn") {
                SettingSwitchRow(
                    "Share message shapes",
                    "When a bank message can't be read, or you fix one, the app shares only its shape: no amounts, names, numbers or card digits. Never OTPs, never tied to you.",
                    share == com.uaefinancial.tracker.learn.Learning.ON,
                ) { vm.setShareConsent(it) }
                // Test-only tool: debug and beta builds only, never in the Play build (2.8 spec 18.2).
                if (com.uaefinancial.tracker.BuildConfig.DEBUG) {
                    Text("Export masked messages for testing", style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = 12.dp))
                    Text(
                        "Saves a text file on this phone, only when you tap. Each line is a message shape (no amounts, names, merchants, card digits or dates) next to what the app decided it was. Read it, then share it only if you want to. Nothing is uploaded.",
                        style = MaterialTheme.typography.bodySmall, color = Ink.muted, modifier = Modifier.padding(top = 4.dp),
                    )
                    androidx.compose.material3.OutlinedButton(onClick = onExportMasked, modifier = Modifier.padding(top = 6.dp)) { Text("Export masked messages") }
                }
                Text(
                    "The app also downloads a signed list of banks and reading rules (data only) about once a day, so it can read new bank formats without an update.",
                    style = MaterialTheme.typography.bodySmall, color = Ink.muted, modifier = Modifier.padding(top = 8.dp),
                )
                val rulesVersion by vm.rulesVersion.collectAsStateWithLifecycle()
                val rulesChecked by vm.rulesCheckedAt.collectAsStateWithLifecycle()
                val unread by vm.failedSms.collectAsStateWithLifecycle()
                val held by vm.heldReadings.collectAsStateWithLifecycle()
                val checkedText = if (rulesChecked > 0) java.text.DateFormat.getDateTimeInstance(java.text.DateFormat.MEDIUM, java.text.DateFormat.SHORT).format(java.util.Date(rulesChecked)) else "not yet"
                Text(
                    "Reading rules: version $rulesVersion · last checked $checkedText · Needs review: ${unread.size} not read, ${held.size} on hold",
                    style = MaterialTheme.typography.bodySmall, color = Ink.muted, modifier = Modifier.padding(top = 8.dp),
                )
                androidx.compose.material3.OutlinedButton(onClick = { vm.checkRulesNow() }, modifier = Modifier.padding(top = 6.dp)) { Text("Check for new rules now") }
            }
        }
        // ---- backup
        item {
            MenuGroup("Backup") {
                Text(
                    "A .zip you save where you like (Drive, Files, email). Includes messages, typed entries, cards, categories and settings. all_transactions.csv inside opens in Excel.",
                    style = MaterialTheme.typography.bodySmall, color = Ink.muted,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 8.dp)) {
                    Button(onClick = onExportBackup) { Icon(Icons.Filled.Backup, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text("Back up") }
                    OutlinedButton(onClick = { confirmImport = true }) { Text("Restore") }
                }
            }
        }
        // ---- appearance
        item {
            MenuGroup("Appearance") {
                ThemePicker(themeId) { vm.setTheme(it) }
                var nameText by remember(name) { mutableStateOf(name) }
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 12.dp)) {
                    OutlinedTextField(nameText, { nameText = it }, label = { Text("Your name on reports (optional)") }, singleLine = true, modifier = Modifier.weight(1f))
                    TextButton(onClick = { vm.setDisplayName(nameText) }, enabled = nameText.trim() != name) { Text("Save") }
                }
            }
        }
        // ---- help
        item {
            MenuGroup("Help") {
                MenuRow(Icons.AutoMirrored.Filled.HelpOutline, "Help & questions", "How the app works, and what to do when something looks wrong") { onOpen(Route.Help) }
                // Hidden whenever the form constants are not real, so a build never shows a dead button.
                if (com.uaefinancial.tracker.feedback.FeedbackConfig.enabled) {
                    MenuRow(Icons.Filled.RateReview, androidx.compose.ui.res.stringResource(com.uaefinancial.tracker.R.string.feedback_title), androidx.compose.ui.res.stringResource(com.uaefinancial.tracker.R.string.feedback_row_subtitle)) { onOpen(Route.Feedback) }
                }
                MenuRow(Icons.Filled.Search, "Run the setup again", "Permissions, finding your banks, first import") { vm.restartOnboarding() }
            }
        }
        item {
            Text(
                "Fils $versionName · works offline · your data stays on this phone",
                style = MaterialTheme.typography.bodySmall, color = Ink.faint, modifier = Modifier.padding(horizontal = 4.dp),
            )
        }
    }
}

@Composable
private fun MenuGroup(title: String, content: @Composable () -> Unit) {
    Column {
        Eyebrow(title, Modifier.padding(start = 6.dp, bottom = 6.dp))
        Panel(Modifier.fillMaxWidth()) { content() }
    }
}

@Composable
private fun MenuRow(icon: ImageVector, title: String, subtitle: String, badge: Int = 0, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable(onClick = onClick).padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconBadge(icon, Ink.violet, 36.dp)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = Ink.muted, maxLines = 2)
        }
        if (badge > 0) Badge { Text("$badge") }
        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, tint = Ink.faint)
    }
}

@Composable
fun SettingSwitchRow(title: String, subtitle: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(vertical = 4.dp)) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleSmall)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = Ink.muted)
        }
        Spacer(Modifier.width(12.dp))
        Switch(checked = checked, onCheckedChange = onChange)
    }
}

// ================================================================ Needs review

@Composable
fun ReviewScreen(vm: MainViewModel, onShare: () -> Unit) {
    val failedAll by vm.failedSms.collectAsStateWithLifecycle()
    // 2.9.1: money that names no account or card waits here as "Which account?" (not an unread message).
    val whichItems = remember(failedAll) { failedAll.filter { it.note?.startsWith(com.uaefinancial.tracker.data.Repository.WHICH_PREFIX) == true } }
    val failed = remember(failedAll) { failedAll.filter { it.note?.startsWith(com.uaefinancial.tracker.data.Repository.WHICH_PREFIX) != true } }
    val walletOnly by vm.walletOnly.collectAsStateWithLifecycle()
    val counts by vm.smsCounts.collectAsStateWithLifecycle()
    var fixing by remember { mutableStateOf<SmsEntity?>(null) }
    var notTxn by remember { mutableStateOf<SmsEntity?>(null) }
    var nudge by remember { mutableStateOf(vm.shareNudgeDue()) }
    val held by vm.heldReadings.collectAsStateWithLifecycle()
    val unknown by vm.unknownMessages.collectAsStateWithLifecycle()
    var pickingBank by remember { mutableStateOf(false) }
    var chosen by remember { mutableStateOf<String?>(null) }
    if (pickingBank) PickSenderDialog(onPick = { chosen = it; pickingBank = false }, onDismiss = { pickingBank = false })
    chosen?.let { s -> AddSenderDialog(s, guessBankName(s), onAdd = { sender, bank -> vm.addSenders(listOf(sender to bank), syncAfter = true, via = "picker"); chosen = null }, onDismiss = { chosen = null }) }
    val unknownGroups = remember(unknown) { unknown.groupBy { it.senderKey }.values.toList() }
    fixing?.let { s -> FixSmsDialog(vm, s, onDismiss = { fixing = null }) }
    notTxn?.let { s -> NotTransactionDialog(vm, s, onDismiss = { notTxn = null }) }

    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item {
            Panel(Modifier.fillMaxWidth()) {
                Text("Messages the app couldn't read", style = MaterialTheme.typography.titleMedium)
                Text(
                    "These bank SMS mention an amount, but the app wasn't sure what they mean. For each one: Fix (tell the app what it was; " +
                        "it can do the same for similar messages), Not a transaction, or Dismiss. App updates read them again automatically.",
                    style = MaterialTheme.typography.bodySmall, color = Ink.muted, modifier = Modifier.padding(top = 4.dp),
                )
                Text(
                    "Stored bank SMS: ${counts.values.sum()} · read as transactions ${counts["TRANSACTION"] ?: 0} · statements ${counts["STATEMENT"] ?: 0} · " +
                        "not transactions ${counts["IGNORED"] ?: 0}",
                    style = MaterialTheme.typography.bodySmall, color = Ink.faint, modifier = Modifier.padding(top = 8.dp),
                )
            }
        }
        if (held.isNotEmpty()) {
            item {
                Panel(Modifier.fillMaxWidth()) {
                    Text("${held.size} message${if (held.size == 1) "" else "s"} would be read differently", style = MaterialTheme.typography.titleMedium)
                    Text(
                        "An update reads these differently from before. Nothing was changed: your current reading is still in use. " +
                            "Keep yours, or switch to the new reading.",
                        style = MaterialTheme.typography.bodySmall, color = Ink.muted, modifier = Modifier.padding(top = 4.dp),
                    )
                }
            }
            items(held.size) { i ->
                val h = held[i]
                Panel(Modifier.fillMaxWidth()) {
                    Text("Now: ${h.keptSummary}", style = MaterialTheme.typography.bodyMedium)
                    Text("New reading: ${h.newSummary}", style = MaterialTheme.typography.bodyMedium, color = Ink.muted)
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.padding(top = 4.dp)) {
                        TextButton(onClick = { vm.keepReading(h.smsId) }) { Text("Keep mine") }
                        TextButton(onClick = { vm.useNewReading(h.smsId) }) { Text("Use new") }
                    }
                }
            }
        }
        if (unknown.isNotEmpty()) {
            item {
                Panel(Modifier.fillMaxWidth()) {
                    Text("${unknown.size} message${if (unknown.size == 1) "" else "s"} from senders Fils doesn't know", style = MaterialTheme.typography.titleMedium)
                    Text(
                        "These read like a bank transaction but come from a sender that isn't one of your banks yet. Nothing here is counted. " +
                            "If a sender is your bank, tap \"These are from my bank\" and Fils will read its messages. They stay here until you decide.",
                        style = MaterialTheme.typography.bodySmall, color = Ink.muted, modifier = Modifier.padding(top = 4.dp),
                    )
                }
            }
            items(unknownGroups.size) { gi ->
                val msgs = unknownGroups[gi]
                val first = msgs.first()
                Panel(Modifier.fillMaxWidth()) {
                    Text("${first.sender} · ${msgs.size} message${if (msgs.size == 1) "" else "s"}", style = MaterialTheme.typography.titleSmall)
                    msgs.take(3).forEach { m ->
                        Spacer(Modifier.height(6.dp))
                        Text(
                            if (m.kind == "RECOGNISABLE") "Looks like a transaction: ${m.reading ?: "amount found"}" else "Unfamiliar format (has an amount)",
                            style = MaterialTheme.typography.bodySmall, color = Ink.amber,
                        )
                        SelectionContainer {
                            Text(m.body, fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall, color = Ink.muted)
                        }
                        TextButton(onClick = { vm.dismissUnknown(m.id) }) { Text("Not financial", color = Ink.muted) }
                    }
                    if (msgs.size > 3) Text("+ ${msgs.size - 3} more from this sender", style = MaterialTheme.typography.bodySmall, color = Ink.faint)
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.padding(top = 4.dp)) {
                        TextButton(onClick = { vm.acceptUnknownSender(first.sender, first.body) }) { Text("These are from my bank") }
                        TextButton(onClick = { vm.hideUnknownSender(first.sender) }) { Text("Hide this sender", color = Ink.muted) }
                    }
                }
            }
        }
        item {
            Panel(Modifier.fillMaxWidth()) {
                Text("Is one of your banks missing?", style = MaterialTheme.typography.titleSmall)
                Text("Choose any sender from your messages and tell Fils it is your bank. Its messages are then read like any other bank.", style = MaterialTheme.typography.bodySmall, color = Ink.muted, modifier = Modifier.padding(top = 4.dp))
                TextButton(onClick = { pickingBank = true }) { Text("Choose a bank from my messages") }
            }
        }
        val waiting = failed.filter { it.ruleId == com.uaefinancial.tracker.data.Repository.SI_RULE }
        val accountsByBank = vm.cards.value.filter { it.cardType == com.uaefinancial.tracker.data.CardTypes.ACCOUNT }
        if (waiting.size > 1) {
            item {
                Panel(Modifier.fillMaxWidth()) {
                    Text("${waiting.size} transfers waiting for an account", style = MaterialTheme.typography.titleMedium)
                    Text(
                        "These standing-instruction messages don't say which account the money left, and the balances don't settle it. " +
                            "If you know it was one account, count them all there in one tap. Each becomes a transfer out (not spending).",
                        style = MaterialTheme.typography.bodySmall, color = Ink.muted, modifier = Modifier.padding(top = 4.dp),
                    )
                    val banks = waiting.map { it.bank ?: it.sender }.distinct()
                    accountsByBank.filter { it.bank in banks }.forEach { c ->
                        val n = waiting.count { (it.bank ?: it.sender) == c.bank }
                        TextButton(onClick = { vm.countWaitingStandingOn(c.cardKey) }) {
                            Text("Count all $n on ${c.nickname?.takeIf { it.isNotBlank() } ?: (c.bank + " ·" + (c.last4 ?: "????"))}")
                        }
                    }
                }
            }
        }
        if (nudge && failed.isNotEmpty()) {
            item {
                Panel(Modifier.fillMaxWidth()) {
                    Text("Help Fils read these next time", style = MaterialTheme.typography.titleMedium)
                    Text(
                        "${failed.size} message${if (failed.size == 1) "" else "s"} here couldn't be read. If you share just their format (no amounts, names, " +
                            "numbers or card digits, never the message itself), Fils can learn them for you and for everyone with the same bank. " +
                            "You can turn this off any time in More → Settings → Help Fils learn.",
                        style = MaterialTheme.typography.bodySmall, color = Ink.muted, modifier = Modifier.padding(top = 4.dp),
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.padding(top = 4.dp)) {
                        TextButton(onClick = { vm.setShareConsent(true); nudge = false }) { Text("Share formats") }
                        TextButton(onClick = { vm.snoozeShareNudge(); nudge = false }) { Text("Not now", color = Ink.muted) }
                        TextButton(onClick = { vm.neverShareNudge(); nudge = false }) { Text("Never", color = Ink.muted) }
                    }
                }
            }
        }
        if (failed.isEmpty() && held.isEmpty() && unknown.isEmpty() && whichItems.isEmpty()) {
            item { Muted("Nothing to review. Every bank message was read.", Modifier.padding(8.dp)) }
        }
        if (whichItems.isNotEmpty()) {
            item {
                Panel(Modifier.fillMaxWidth()) {
                    Text("${whichItems.size} to place on an account", style = MaterialTheme.typography.titleMedium)
                    Text(
                        "These messages don't say which account or card. They are not counted anywhere until you choose.",
                        style = MaterialTheme.typography.bodySmall, color = Ink.muted, modifier = Modifier.padding(top = 4.dp),
                    )
                }
            }
            items(whichItems, key = { "which-" + it.id }) { s -> WhichAccountPanel(vm, s, onIgnore = { notTxn = s }) }
        }
        if (walletOnly.isNotEmpty()) {
            item {
                Panel(Modifier.fillMaxWidth()) {
                    Text("Wallet only (${walletOnly.size})", style = MaterialTheme.typography.titleMedium)
                    Text(
                        "Wallet messages still waiting for the bank's message. They are not counted. If the bank message comes, they join it by themselves.",
                        style = MaterialTheme.typography.bodySmall, color = Ink.muted, modifier = Modifier.padding(top = 4.dp),
                    )
                    walletOnly.forEach { w ->
                        val line by produceState("", w.id) { value = vm.walletLine(w) ?: "" }
                        Row(Modifier.fillMaxWidth().padding(top = 6.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                            Column(Modifier.weight(1f)) {
                                Text(line.ifEmpty { w.bank ?: w.sender }, style = MaterialTheme.typography.bodyMedium)
                                Text("${w.bank ?: w.sender} · ${fmtDateTime(w.receivedAt)}", style = MaterialTheme.typography.bodySmall, color = Ink.faint)
                            }
                            TextButton(onClick = { vm.dismiss(w.id) }) { Text("Hide", color = Ink.muted) }
                        }
                    }
                }
            }
        }
        items(failed, key = { it.id }) { s ->
            Panel(Modifier.fillMaxWidth()) {
                Text("${s.bank ?: s.sender} · ${fmtDateTime(s.receivedAt)}", style = MaterialTheme.typography.titleSmall)
                if (s.ruleId == com.uaefinancial.tracker.data.Repository.SI_RULE && s.note != null) {
                    Text("⚠ " + s.note, style = MaterialTheme.typography.bodySmall, color = Ink.amber, modifier = Modifier.padding(top = 4.dp))
                }
                Spacer(Modifier.height(6.dp))
                SelectionContainer {
                    Text(
                        s.body, fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall, color = Ink.muted,
                        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(Ink.bg).padding(10.dp),
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.padding(top = 4.dp)) {
                    TextButton(onClick = { fixing = s }) { Text("Fix") }
                    TextButton(onClick = { notTxn = s }) { Text("Not a transaction") }
                    TextButton(onClick = { vm.dismiss(s.id) }) { Text("Dismiss", color = Ink.muted) }
                }
            }
        }
    }
}

/** 2.9.1 "Which account?" / "Which card?": amount, direction, date and bank; your accounts at that bank; one tap to answer. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun WhichAccountPanel(vm: MainViewModel, sms: SmsEntity, onIgnore: () -> Unit) {
    val info by produceState<com.uaefinancial.tracker.data.Repository.WhichInfo?>(null, sms.id, sms.note) { value = vm.whichInfo(sms) }
    var pick by remember(sms.id) { mutableStateOf<String?>(null) }
    var adding by remember(sms.id) { mutableStateOf(false) }
    var digits by remember(sms.id) { mutableStateOf("") }
    var similar by remember(sms.id) { mutableStateOf(false) }
    val i = info
    Panel(Modifier.fillMaxWidth()) {
        Text(sms.note ?: "Which account?", style = MaterialTheme.typography.titleSmall)
        if (i != null) {
            Text(
                (if (i.moneyIn) "Money in " else "Money out ") + fmtMoney(i.amountMinor, i.currency) + " · ${i.bank} · ${fmtDateTime(i.receivedAt)}",
                style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(top = 4.dp),
            )
            val chosen = pick ?: i.suggestedKey
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.padding(top = 8.dp)) {
                i.options.forEach { c ->
                    Pill(c.nickname?.takeIf { it.isNotBlank() } ?: (c.bank + " ·" + (c.last4 ?: "")), !adding && chosen == c.cardKey, onClick = { pick = c.cardKey; adding = false })
                }
                Pill(if (i.isCard) "Add a card" else "Add an account", adding, onClick = { adding = true })
            }
            if (adding) {
                OutlinedTextField(
                    digits, { digits = it.filter { ch -> ch.isDigit() }.take(4) }, label = { Text("Last 4 digits") }, singleLine = true,
                    modifier = Modifier.fillMaxWidth().padding(top = 8.dp), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                )
            }
            Row(Modifier.fillMaxWidth().padding(top = 4.dp), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                Checkbox(checked = similar, onCheckedChange = { similar = it })
                Text("Use this for similar messages from this bank", style = MaterialTheme.typography.bodySmall, color = Ink.muted)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                TextButton(
                    enabled = if (adding) digits.length >= 3 else chosen != null,
                    onClick = { if (adding) vm.answerWhich(sms, null, digits, similar) else vm.answerWhich(sms, chosen, null, similar) },
                ) { Text(if (adding) "Add and use" else "Use this") }
                TextButton(onClick = onIgnore) { Text("Not mine / ignore", color = Ink.muted) }
            }
        } else {
            Text("Money from ${sms.bank ?: sms.sender} · ${fmtDateTime(sms.receivedAt)}", style = MaterialTheme.typography.bodySmall, color = Ink.muted, modifier = Modifier.padding(top = 4.dp))
            TextButton(onClick = onIgnore) { Text("Not mine / ignore", color = Ink.muted) }
        }
    }
}

private val fixTypes = listOf(
    TxnType.PURCHASE to "Spend",
    TxnType.REFUND to "Refund / cashback",
    TxnType.PAYMENT to "Card payment received",
    TxnType.TRANSFER_IN to "Money in",
    TxnType.TRANSFER_OUT to "Money out / transfer",
)

/** "Tell the app what this SMS was": pre-filled with the smart reader's best guess. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun FixSmsDialog(vm: MainViewModel, sms: SmsEntity, onDismiss: () -> Unit) {
    var loaded by remember { mutableStateOf(false) }
    var type by remember { mutableStateOf(TxnType.PURCHASE) }
    var amount by remember { mutableStateOf("") }
    var currency by remember { mutableStateOf(Home.code) }
    var merchant by remember { mutableStateOf("") }
    var last4 by remember { mutableStateOf("") }
    var cardType by remember { mutableStateOf(CardType.CREDIT) }
    var aiNote by remember { mutableStateOf<String?>(null) }
    var aiWarn by remember { mutableStateOf<String?>(null) }
    // "Statement / payment due": a card statement notice (statement amount, minimum due, due date).
    var statement by remember { mutableStateOf(false) }
    var minimum by remember { mutableStateOf("") }
    var dueText by remember { mutableStateOf("") }
    // "Apply to similar messages": on by default; only offered when it can work for this message.
    var similar by remember { mutableStateOf(true) }
    val canLearn = remember(type, amount, merchant, last4, cardType) { vm.canLearn(sms, type, amount, merchant, last4, cardType) }
    LaunchedEffect(sms.id) {
        vm.guessFor(sms)?.let { g ->
            type = g.type
            amount = g.amount.stripTrailingZeros().toPlainString()
            currency = g.currency
            merchant = g.merchant
            last4 = g.cardLast4 ?: ""
            cardType = g.cardType
        }
        // The on-device model may add what the keyword reader could not (e.g. the merchant); it only fills blanks.
        vm.aiSuggestionFor(sms)?.let { a ->
            aiNote = if (a.usable) "Fils's guess: ${a.label.name.lowercase().replace('_', ' ')} (${(a.confidence * 100).toInt()}% sure)" else null
            if (a.usable && a.label == com.uaefinancial.tracker.intel.Label.STATEMENT) {
                // Looks like a card statement: open the form on the statement option with what the code found (you check it).
                statement = true
                a.amount?.let { amount = it.stripTrailingZeros().toPlainString() }
                a.currency?.let { currency = it }
                a.minimum?.let { minimum = it.stripTrailingZeros().toPlainString() }
                a.dueDate?.let { dueText = "%02d/%02d/%04d".format(it.dayOfMonth, it.monthValue, it.year) }
                a.last4?.let { if (last4.isBlank()) last4 = it }
            } else if (a.usable) {
                if (merchant.isBlank() || merchant == "Money out (transfer)" || merchant == "Money in") a.merchant?.let { merchant = it }
                if (amount.isBlank()) a.amount?.let { amount = it.stripTrailingZeros().toPlainString() }
                if (last4.isBlank()) a.last4?.let { last4 = it }
            }
            if (a.findings.isNotEmpty()) aiWarn = a.findings.joinToString("; ") { it.text }
        }
        loaded = true
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Ink.surface,
        title = { Text("What was this?") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(sms.body, style = MaterialTheme.typography.bodySmall, color = Ink.muted, maxLines = 6, overflow = TextOverflow.Ellipsis)
                if (!loaded) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                aiNote?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = Ink.muted) }
                aiWarn?.let { Text("Check: $it", style = MaterialTheme.typography.bodySmall, color = Ink.amber) }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    fixTypes.forEach { (t, label) -> Pill(label, !statement && type == t, onClick = { type = t; statement = false }) }
                    Pill("Statement / payment due", statement, onClick = { statement = true })
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        amount, { amount = it }, label = { Text(if (statement) "Statement amount" else "Amount") }, singleLine = true, modifier = Modifier.weight(1f),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    )
                    OutlinedTextField(currency, { currency = it.take(3).uppercase() }, label = { Text("Currency") }, singleLine = true, modifier = Modifier.width(96.dp))
                }
                if (statement) {
                    OutlinedTextField(
                        minimum, { minimum = it }, label = { Text("Minimum due (optional)") }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    )
                    OutlinedTextField(
                        dueText, { dueText = it.take(10) }, label = { Text("Due date (day/month/year, e.g. 30/06/2026)") }, singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                } else {
                    OutlinedTextField(merchant, { merchant = it }, label = { Text("Merchant / description") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                }
                OutlinedTextField(
                    last4, { last4 = it.filter(Char::isDigit).take(4) }, label = { Text("Card / account last 4 digits (optional)") },
                    singleLine = true, modifier = Modifier.fillMaxWidth(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                )
                if (!statement) {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Pill("Credit card", cardType == CardType.CREDIT, onClick = { cardType = CardType.CREDIT })
                        Pill("Debit card", cardType == CardType.DEBIT, onClick = { cardType = CardType.DEBIT })
                        Pill("Bank account", cardType == CardType.ACCOUNT, onClick = { cardType = CardType.ACCOUNT })
                    }
                    Text("The date is the day the SMS arrived.", style = MaterialTheme.typography.bodySmall, color = Ink.faint)
                    SimilarMessagesOption(canLearn, similar, onChange = { similar = it })
                }
                val sharing by vm.shareConsent.collectAsStateWithLifecycle()
                if (sharing == com.uaefinancial.tracker.learn.Learning.ON) {
                    val shape = remember(sms.id) { com.uaefinancial.tracker.learn.Learning.previewShape(sms.sender, sms.bank, sms.body) }
                    Text("Helping Fils learn", style = MaterialTheme.typography.labelMedium, color = Ink.muted, modifier = Modifier.padding(top = 4.dp))
                    val senderTag = remember(sms.id) {
                        if (com.uaefinancial.tracker.learn.Learning.publicBankName(sms.sender, sms.bank) == null) com.uaefinancial.tracker.learn.Learning.publicSender(sms.sender) else null
                    }
                    Text(
                        if (shape != null) "Only this shape" + (senderTag?.let { " and the bank's sender name ($it)" } ?: "") + " is shared (turn off in More → Settings): $shape"
                        else "Nothing from this message is shared: it has details that can't be hidden.",
                        style = MaterialTheme.typography.bodySmall, color = Ink.faint,
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                if (statement) {
                    if (vm.saveStatementFix(sms, amount, minimum, currency, dueText, last4)) onDismiss()
                } else {
                    vm.saveFix(sms, type, amount, currency, merchant, last4, cardType, applyToSimilar = canLearn && similar); onDismiss()
                }
            }) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

@Composable
private fun SimilarMessagesOption(available: Boolean, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        verticalAlignment = Alignment.Top,
        modifier = Modifier.fillMaxWidth().clickable(enabled = available) { onChange(!checked) }.padding(top = 4.dp),
    ) {
        Checkbox(available && checked, onChange, enabled = available)
        Column(Modifier.padding(top = 12.dp)) {
            Text("Apply to similar messages", style = MaterialTheme.typography.bodyMedium, color = if (available) Ink.text else Ink.muted)
            Text(
                if (available) "Other messages from this bank worded the same way (now and in future) are read like this one, with their own amount."
                else "Not available for this message: it's too short, or the amount isn't written in it.",
                style = MaterialTheme.typography.bodySmall, color = Ink.faint,
            )
        }
    }
}

/** "Not a transaction", optionally for similar messages too. */
@Composable
private fun NotTransactionDialog(vm: MainViewModel, sms: SmsEntity, onDismiss: () -> Unit) {
    var similar by remember { mutableStateOf(true) }
    val canLearn = remember(sms.id) { vm.canLearn(sms, null, "", "", "", CardType.CREDIT) }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Ink.surface,
        title = { Text("Not a transaction?") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(sms.body, style = MaterialTheme.typography.bodySmall, color = Ink.muted, maxLines = 6, overflow = TextOverflow.Ellipsis)
                SimilarMessagesOption(canLearn, similar, onChange = { similar = it })
            }
        },
        confirmButton = { TextButton(onClick = { vm.markNotTransaction(sms, applyToSimilar = canLearn && similar); onDismiss() }) { Text("Not a transaction") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

// ================================================================ Bank senders

/** Lists every sender on the phone so you can tell the app "this one is my bank". Nothing leaves the phone. */
@Composable
fun PickSenderDialog(onPick: (String) -> Unit, onDismiss: () -> Unit) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    var all by remember { mutableStateOf<List<com.uaefinancial.tracker.sms.InboxSender>?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var query by remember { mutableStateOf("") }
    LaunchedEffect(Unit) {
        try { all = withContext(Dispatchers.IO) { com.uaefinancial.tracker.sms.InboxReader.allSenders(ctx) } }
        catch (e: SecurityException) { error = "Allow SMS access first (More → Settings), then try again." }
        catch (e: Exception) { error = "Couldn't read your messages: ${e.message ?: e.javaClass.simpleName}" }
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Ink.surface,
        title = { Text("Choose your bank") },
        text = {
            Column {
                Text("Pick the sender in your messages that is your bank or card.", style = MaterialTheme.typography.bodySmall, color = Ink.muted)
                OutlinedTextField(query, { query = it }, label = { Text("Search") }, singleLine = true, modifier = Modifier.fillMaxWidth().padding(top = 8.dp))
                error?.let { Text(it, color = Ink.red, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 8.dp)) }
                val list = all
                if (list == null && error == null) CircularProgressIndicator(Modifier.padding(top = 12.dp).size(20.dp), strokeWidth = 2.dp)
                val shown = remember(list, query) { list.orEmpty().filter { query.isBlank() || it.sender.contains(query, true) || it.sample.contains(query, true) } }
                LazyColumn(Modifier.heightIn(max = 380.dp).padding(top = 8.dp)) {
                    items(shown.take(150), key = { it.key }) { s ->
                        Column(Modifier.fillMaxWidth().clickable { onPick(s.sender) }.padding(vertical = 8.dp)) {
                            Row {
                                Text(s.sender, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                                Text("${s.count}", color = Ink.muted, style = MaterialTheme.typography.bodySmall)
                            }
                            Text(s.sample, style = MaterialTheme.typography.bodySmall, color = Ink.faint, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        }
                    }
                    if (list != null && shown.isEmpty()) item { Muted("No sender matches.", Modifier.padding(top = 8.dp)) }
                }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onDismiss) { Text("Close") } },
    )
}

@Composable
fun SendersScreen(vm: MainViewModel, onScan: () -> Unit) {
    val senders by vm.senders.collectAsStateWithLifecycle()
    val scan by vm.scan.collectAsStateWithLifecycle()
    val excluded by vm.excludedBanks.collectAsStateWithLifecycle()
    var adding by remember { mutableStateOf<Pair<String, String>?>(null) }
    var showBuiltIn by rememberSaveable { mutableStateOf(false) }
    var picking by remember { mutableStateOf(false) }
    val hidden by vm.hiddenSenders.collectAsStateWithLifecycle()
    adding?.let { (s, b) -> AddSenderDialog(s, b, onAdd = { sender, bank -> vm.addSenders(listOf(sender to bank), syncAfter = true); adding = null }, onDismiss = { adding = null }) }
    if (picking) PickSenderDialog(onPick = { s -> picking = false; adding = s to guessBankName(s) }, onDismiss = { picking = false })

    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item {
            Panel(Modifier.fillMaxWidth()) {
                Text("How the app finds your bank messages", style = MaterialTheme.typography.titleMedium)
                Text(
                    "Banks send SMS from a named sender (like \"EmiratesNBD\" or \"ADCBAlert\"). The app knows the main UAE banks. " +
                        "If yours isn't picked up, scan your messages or add its sender name exactly as it shows in your Messages app.",
                    style = MaterialTheme.typography.bodySmall, color = Ink.muted, modifier = Modifier.padding(top = 4.dp),
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 10.dp)) {
                    Button(onClick = onScan, enabled = !scan.running) {
                        if (scan.running) CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp, color = Ink.onAccent)
                        else Icon(Icons.Filled.Search, null, Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp)); Text(if (scan.running) "Scanning…" else "Scan my messages")
                    }
                    OutlinedButton(onClick = { adding = "" to "" }) { Text("Add by hand") }
                }
                Button(onClick = { picking = true }, modifier = Modifier.fillMaxWidth().padding(top = 8.dp)) { Text("Choose a bank from my messages") }
            }
        }
        scan.error?.let { e -> item { Text(e, color = Ink.red, style = MaterialTheme.typography.bodySmall) } }
        scan.result?.let { r ->
            item {
                Panel(Modifier.fillMaxWidth()) {
                    Text("Found on this phone", style = MaterialTheme.typography.titleSmall)
                    if (r.known.isEmpty()) Muted("No messages from the banks the app knows.", Modifier.padding(top = 4.dp))
                    else Text("Untick a bank to stop tracking it.", style = MaterialTheme.typography.bodySmall, color = Ink.muted)
                    r.known.forEach { (bank, n) ->
                        val on = excluded.none { it.equals(bank, ignoreCase = true) }
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.fillMaxWidth().padding(top = 4.dp).clickable { vm.setBankTracked(bank, !on) },
                        ) {
                            Checkbox(on, { vm.setBankTracked(bank, it) })
                            Text(bank, modifier = Modifier.weight(1f), color = if (on) Ink.text else Ink.muted)
                            Text("$n messages", color = Ink.muted, style = MaterialTheme.typography.bodySmall)
                        }
                    }
                    if (r.suggestions.isNotEmpty()) {
                        Text("Look like banks, not added yet", style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = 14.dp))
                        r.suggestions.forEach { sug ->
                            Column(Modifier.fillMaxWidth().padding(top = 8.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Column(Modifier.weight(1f)) {
                                        Text(sug.sender, fontWeight = FontWeight.SemiBold)
                                        Text("${sug.alerts} bank-like messages", style = MaterialTheme.typography.bodySmall, color = Ink.muted)
                                    }
                                    TextButton(onClick = { adding = sug.sender to guessBankName(sug.sender) }) { Text("Add") }
                                }
                                Text(sug.sample, style = MaterialTheme.typography.bodySmall, color = Ink.faint, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    } else if (!scan.running) {
                        Muted("No other senders look like banks.", Modifier.padding(top = 10.dp))
                    }
                }
            }
        }
        if (excluded.isNotEmpty()) {
            item { SectionHeader("Banks you don't track") }
            items(excluded.sorted(), key = { "x:$it" }) { bank ->
                Panel(Modifier.fillMaxWidth(), padding = PaddingValues(horizontal = 16.dp, vertical = 8.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(bank, modifier = Modifier.weight(1f), color = Ink.muted)
                        TextButton(onClick = { vm.setBankTracked(bank, true) }) { Text("Track again") }
                    }
                }
            }
        }
        if (hidden.isNotEmpty()) {
            item { SectionHeader("Hidden senders") }
            items(hidden, key = { "h:" + it.senderKey }) { h ->
                Panel(Modifier.fillMaxWidth(), padding = PaddingValues(horizontal = 16.dp, vertical = 8.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(h.sender, modifier = Modifier.weight(1f), color = Ink.muted)
                        TextButton(onClick = { vm.showSenderAgain(h.senderKey) }) { Text("Show again") }
                    }
                }
            }
        }
        item { SectionHeader("Senders you added") }
        if (senders.isEmpty()) item { Muted("None yet.") }
        items(senders, key = { it.sender }) { s ->
            Panel(Modifier.fillMaxWidth(), padding = PaddingValues(horizontal = 16.dp, vertical = 8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(s.sender, fontWeight = FontWeight.SemiBold)
                        Text(s.bankName, style = MaterialTheme.typography.bodySmall, color = Ink.muted)
                    }
                    IconButton(onClick = { vm.removeSender(s.sender) }) { Icon(Icons.Filled.Delete, "Remove ${s.sender}", tint = Ink.muted) }
                }
            }
        }
        item {
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable { showBuiltIn = !showBuiltIn }.padding(vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("Banks the app knows (${BankRules.banks.size})", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                Icon(if (showBuiltIn) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore, null)
            }
        }
        if (showBuiltIn) {
            items(BankRules.banks, key = { "bank-" + it.name }) { b ->
                Column(Modifier.padding(horizontal = 6.dp, vertical = 2.dp)) {
                    Text(b.name, fontWeight = FontWeight.Medium)
                    Text(
                        "Senders: " + b.senderIds.joinToString(", ") + if (b.rules.isEmpty()) " · read by the smart reader" else " · ${b.rules.size} bank-specific formats",
                        style = MaterialTheme.typography.bodySmall, color = Ink.muted,
                    )
                }
            }
        }
    }
}

/** "ADCB-Alerts" -> "ADCB" when it's a bank the app knows; otherwise the sender itself. */
private fun guessBankName(sender: String): String {
    val s = sender.uppercase().filter { it.isLetterOrDigit() }
    return BankRules.banks.firstOrNull { b -> b.senderIds.any { id -> id.uppercase().filter(Char::isLetterOrDigit).let { it.length >= 3 && s.contains(it) } } }?.name
        ?: sender
}

@Composable
private fun AddSenderDialog(initialSender: String, initialBank: String, onAdd: (String, String) -> Unit, onDismiss: () -> Unit) {
    var sender by remember { mutableStateOf(initialSender) }
    var bank by remember { mutableStateOf(initialBank) }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Ink.surface,
        title = { Text("Add a bank sender") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(sender, { sender = it }, label = { Text("Sender, as shown in Messages") }, placeholder = { Text("e.g. MyBank-Alerts") }, singleLine = true)
                OutlinedTextField(bank, { bank = it }, label = { Text("Bank name") }, singleLine = true)
                Text(
                    "If it's a bank the app already knows (e.g. ADCB), use the same name so its formats are used. " +
                        "The app then re-imports your inbox so older messages from this sender come in too.",
                    style = MaterialTheme.typography.bodySmall, color = Ink.muted,
                )
            }
        },
        confirmButton = { TextButton(onClick = { onAdd(sender, bank) }, enabled = sender.isNotBlank()) { Text("Add") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

// ================================================================ Add a card

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AddCardDialog(onAdd: (bank: String, last4: String, type: CardType, nickname: String, family: Boolean) -> Unit, onDismiss: () -> Unit) {
    var bank by remember { mutableStateOf("") }
    var last4 by remember { mutableStateOf("") }
    var nickname by remember { mutableStateOf("") }
    var type by remember { mutableStateOf(CardType.CREDIT) }
    var family by remember { mutableStateOf(false) }
    val suggestions = remember(bank) {
        if (bank.length < 2) emptyList() else BankRules.banks.map { it.name }.filter { it.contains(bank, true) && !it.equals(bank, true) }.take(4)
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Ink.surface,
        title = { Text("Add a card or account") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    "Cards also appear by themselves after their first bank SMS. Add one here to set it up early, or for a card you pay for someone else.",
                    style = MaterialTheme.typography.bodySmall, color = Ink.muted,
                )
                OutlinedTextField(bank, { bank = it }, label = { Text("Bank") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                if (suggestions.isNotEmpty()) {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) { suggestions.forEach { n -> Pill(n, false, onClick = { bank = n }) } }
                }
                OutlinedTextField(
                    last4, { last4 = it.filter(Char::isDigit).take(4) }, label = { Text("Last 4 digits") }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                )
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Pill("Credit card", type == CardType.CREDIT, onClick = { type = CardType.CREDIT })
                    Pill("Debit card", type == CardType.DEBIT, onClick = { type = CardType.DEBIT })
                    Pill("Bank account", type == CardType.ACCOUNT, onClick = { type = CardType.ACCOUNT })
                }
                OutlinedTextField(nickname, { nickname = it }, label = { Text("Nickname (optional)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                if (type == CardType.CREDIT) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("Someone else's card I pay for", style = MaterialTheme.typography.bodyMedium)
                            Text("Its spends go to the Family category.", style = MaterialTheme.typography.bodySmall, color = Ink.muted)
                        }
                        Switch(family, { family = it })
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { onAdd(bank, last4, type, nickname, family); onDismiss() }, enabled = bank.isNotBlank() && (last4.isEmpty() || last4.length == 4)) { Text("Add") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

// ================================================================ Help

private val helpItems = listOf(
    "How does the app know what I spend?" to
        "Your bank sends an SMS for every card spend, payment and transfer. The app reads those messages on your phone and turns them into transactions. " +
        "Tap Sync (↻) to import new ones, or turn on \"Record new messages automatically\" in More.",
    "Is my data safe?" to
        "Yes. Your messages, amounts, merchants and cards stay on your phone. The app only reads SMS from bank senders, and never stores one-time passwords (OTPs). " +
        "It uses the internet for two things only: downloading a signed list of bank formats, and (unless you switch it off in More → Settings → Help Fils learn) sending the masked shape of a message it could not read, with no amounts, names or numbers. " +
        "Backups are files you save yourself.",
    "Android says the SMS permission is restricted" to
        "Android blocks SMS access for apps installed from a file. Open Settings → Apps → Fils → ⋮ (top right) → Allow restricted settings, " +
        "then come back and allow SMS.",
    "My bank's messages don't show up" to
        "More → Bank senders → Scan my messages. The app lists senders whose messages look like bank alerts; tap Add. " +
        "You can also add a sender by hand, typed exactly as it shows in your Messages app.",
    "A transaction is wrong" to
        "Tap it on the Activity tab to see the original SMS. Change its category there, or delete it. Messages the app couldn't read are in More → Needs review, " +
        "where Fix lets you tell the app what they were (it remembers).",
    "What counts as spending?" to
        "Purchases, minus refunds and cashback. Paying off a card, transfers between your accounts and money coming in never count. " +
        "Each card has a \"Show & count\" switch: debit cards and bank accounts are off by default, so money isn't counted twice when you pay a card from your account.",
    "Foreign currency" to
        "Spends in other currencies are also shown in your home currency with approximate rates (marked ≈). Set your own rates in " +
            "More → Exchange rates, and your home currency in More → Home currency.",
    "Card due dates and statements" to
        "When your bank sends a statement SMS, the card shows the amount due and due date, and whether it's paid. You can also check a statement PDF " +
        "(More → Check a statement PDF) to compare it with what the app recorded and add anything missing.",
    "Adding things by hand" to
        "On Activity, tap + and type it like you'd say it: \"lunch 45\", \"taxi 30 aed\", \"usd 20 netflix #1234\" (#1234 = the card's last 4 digits), \"refund amazon 50\".",
    "New messages are missed when the app is closed" to
        "Some phones put apps to sleep. In More, tap \"Keep it working\" and set the app's battery use to Unrestricted. A Sync always catches up anyway.",
)

@Composable
fun HelpScreen() {
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        items(helpItems, key = { it.first }) { (q, a) ->
            var open by rememberSaveable(q) { mutableStateOf(false) }
            Panel(Modifier.fillMaxWidth(), onClick = { open = !open }) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(q, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                    Icon(if (open) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore, null, tint = Ink.muted)
                }
                if (open) Text(a, style = MaterialTheme.typography.bodyMedium, color = Ink.muted, modifier = Modifier.padding(top = 8.dp))
            }
        }
    }
}

/** Pick your home currency: every amount is totalled and shown in it. */
@Composable
fun HomeCurrencyDialog(current: String, onPick: (String) -> Unit, onDismiss: () -> Unit) {
    var query by remember { mutableStateOf("") }
    val all = remember {
        com.uaefinancial.tracker.parser.Currencies.rateToAed.keys.sorted().map { code ->
            code to (runCatching { java.util.Currency.getInstance(code).getDisplayName(java.util.Locale.ENGLISH) }.getOrNull() ?: code)
        }
    }
    val shown = remember(query) {
        val q = query.trim()
        if (q.isEmpty()) all else all.filter { (c, n) -> c.contains(q, ignoreCase = true) || n.contains(q, ignoreCase = true) }
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Ink.surface,
        title = { Text("Home currency") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    "Totals, budgets, alerts and reports are in this currency; other currencies are converted with the rates in " +
                        "More → Exchange rates. Changing it reads your messages again (a \"$\" or \"Rs\" then means your currency). " +
                        "Budgets and alert amounts keep their numbers.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                OutlinedTextField(query, { query = it }, label = { Text("Search") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                LazyColumn(Modifier.fillMaxWidth().heightIn(max = 320.dp)) {
                    items(shown, key = { it.first }) { (code, name) ->
                        Row(
                            Modifier.fillMaxWidth().clickable { onPick(code) }.padding(vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(code, fontWeight = FontWeight.SemiBold, modifier = Modifier.width(56.dp))
                            Text(name, modifier = Modifier.weight(1f), maxLines = 1)
                            if (code == current) Text("✓", color = MaterialTheme.colorScheme.primary)
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Close") } },
    )
}


/** The app's own launcher icon (so a bank app is recognised at a glance); a neutral dot if it can't be loaded. */
@Composable
fun AppLogo(pkg: String, size: androidx.compose.ui.unit.Dp = 36.dp) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val bmp = remember(pkg) {
        runCatching {
            ctx.packageManager.getApplicationIcon(pkg).let { d ->
                androidx.core.graphics.drawable.DrawableCompat.wrap(d.mutate()).let { w ->
                    val px = 96
                    val b = android.graphics.Bitmap.createBitmap(px, px, android.graphics.Bitmap.Config.ARGB_8888)
                    val c = android.graphics.Canvas(b)
                    w.setBounds(0, 0, px, px)
                    w.draw(c)
                    b.asImageBitmap()
                }
            }
        }.getOrNull()
    }
    if (bmp != null) {
        androidx.compose.foundation.Image(bmp, null, Modifier.size(size).clip(RoundedCornerShape(10.dp)))
    } else {
        Box(Modifier.size(size).clip(RoundedCornerShape(10.dp)).background(Ink.surfaceHigh))
    }
}
