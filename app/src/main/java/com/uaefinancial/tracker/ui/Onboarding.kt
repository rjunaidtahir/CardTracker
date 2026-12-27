package com.uaefinancial.tracker.ui

import androidx.core.net.toUri
import android.Manifest
import android.content.Intent
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.imePadding
import androidx.compose.material.icons.automirrored.outlined.Chat
import androidx.compose.material.icons.automirrored.outlined.HelpOutline
import androidx.compose.material.icons.outlined.AccountBalance
import androidx.compose.material.icons.outlined.BarChart
import androidx.compose.material.icons.rounded.Check
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CreditCard
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Sms
import androidx.compose.material.icons.filled.WifiOff
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.uaefinancial.tracker.sms.InboxReader

/**
 * First-run setup: what the app does → SMS permission → find your bank senders → first import → optional extras.
 * Every step can be skipped; it can be run again from More → Run the setup again.
 */
@Composable
fun OnboardingFlow(
    vm: MainViewModel,
    onLiveToggle: (Boolean) -> Unit,
    onRemindersToggle: (Boolean) -> Unit,
) {
    val ctx = LocalContext.current
    var step by rememberSaveable { mutableIntStateOf(0) }
    var denied by rememberSaveable { mutableStateOf(false) }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        if (ok) { denied = false; vm.applyLiveDefault(); step = 4 } else denied = true
    }

    Box(Modifier.fillMaxSize().background(screenBrush)) {
        Column(Modifier.fillMaxSize()) {
        HeaderWash { TitleRow("Set up", "Step ${step + 1} of 6", if (step in 1..3) ({ step-- }) else null) }
        Column(
            Modifier.fillMaxSize().navigationBarsPadding().imePadding().verticalScroll(rememberScrollState()).padding(horizontal = Gutter, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            StepDots(step, 6)
            StepArt(listOf(Icons.Outlined.BarChart, Icons.Outlined.AccountBalance, Icons.AutoMirrored.Outlined.HelpOutline, Icons.AutoMirrored.Outlined.Chat, Icons.Outlined.AccountBalance, Icons.Rounded.Check)[step.coerceIn(0, 5)])
            when (step) {
                0 -> {
                    Heading("See where your money goes, from the SMS your banks already send you.")
                    Panel(Modifier.fillMaxWidth()) {
                        Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                            Feature(Icons.Filled.Sms, "Reads your bank SMS", "Card spends, refunds, payments and transfers become a clean list, by category and by card.")
                            Feature(Icons.Filled.CreditCard, "Banks around the world", "Built-in formats for UAE banks, a smart reader for the rest, and it keeps learning new banks.")
                            Feature(Icons.Filled.WifiOff, "Private by design", "No account, no ads. Your messages, amounts and cards stay on this phone.")
                            Feature(Icons.Filled.Lock, "Ignores OTPs", "One-time passwords are never stored.")
                        }
                    }
                    HeroButton("Get started", { step = 1 }, Modifier.fillMaxWidth())
                    SoftButton("Skip setup", { vm.finishOnboarding() }, Modifier.fillMaxWidth())
                }
                1 -> CountryStep(vm, onNext = { step = 2 })
                2 -> ConsentStep(vm, onNext = { step = if (InboxReader.hasPermission(ctx)) 4 else 3 })
                3 -> {
                    Heading("Allow access to SMS")
                    Text(
                        "The app needs to read your SMS to find your bank messages. It only keeps messages from bank senders, and never OTPs.",
                        style = MaterialTheme.typography.bodyLarge, color = Ink.muted,
                    )
                    if (denied) {
                        Panel(Modifier.fillMaxWidth()) {
                            Text("Android didn't allow it", style = MaterialTheme.typography.titleSmall)
                            Text(
                                "1. Tap Open app settings below.\n2. Tap Permissions → SMS → Allow.\n" +
                                    "3. Come back here and tap Allow SMS again.\n\n" +
                                    "If SMS is greyed out or marked restricted (Android 13 and later do this for apps installed from a file), " +
                                    "first tap ⋮ (top right) → Allow restricted settings.",
                                style = MaterialTheme.typography.bodyMedium, color = Ink.muted, modifier = Modifier.padding(top = 6.dp),
                            )
                            OutlinedButton(
                                onClick = {
                                    ctx.startActivity(
                                        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, "package:${ctx.packageName}".toUri())
                                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                                    )
                                },
                                modifier = Modifier.padding(top = 10.dp),
                            ) { Text("Open app settings") }
                        }
                    }
                    Button(
                        onClick = { if (InboxReader.hasPermission(ctx)) step = 4 else permission.launch(Manifest.permission.READ_SMS) },
                        modifier = Modifier.fillMaxWidth(),
                    ) { Text(if (denied) "Allow SMS again" else "Allow SMS") }
                    TextButton(onClick = { step = 5 }, modifier = Modifier.align(Alignment.CenterHorizontally)) {
                        Text("Not now (add transactions by hand)")
                    }
                }
                4 -> FindBanksStep(vm, onDone = { step = 5 })
                else -> DoneStep(vm, onLiveToggle, onRemindersToggle)
            }
        }
        }
    }
}

@Composable
private fun CountryStep(vm: MainViewModel, onNext: () -> Unit) {
    val ctx = LocalContext.current
    val detected = remember { com.uaefinancial.tracker.data.Region.detect(ctx) }
    var picked by rememberSaveable { mutableStateOf(vm.homeCountry() ?: detected ?: "AE") }
    Heading("Where do you bank?")
    Text(
        "This sets your home currency and how dates are read, and puts your country's banks first. You can change it later.",
        style = MaterialTheme.typography.bodyLarge, color = Ink.muted,
    )
    Panel(Modifier.fillMaxWidth()) {
        val list = com.uaefinancial.tracker.parser.GlobalBanks.countries
        // The detected country first, then the rest as listed.
        (list.filter { it.code == detected } + list.filter { it.code != detected }).forEach { c ->
            val cur = com.uaefinancial.tracker.data.Region.currencyFor(c.code)
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth().clickable { picked = c.code }.padding(vertical = 2.dp),
            ) {
                androidx.compose.material3.RadioButton(picked == c.code, { picked = c.code })
                Text(c.name, modifier = Modifier.weight(1f))
                Text(cur, color = Ink.muted, style = MaterialTheme.typography.bodySmall)
            }
        }
    }
    HeroButton("Continue", { vm.setCountry(picked); onNext() }, Modifier.fillMaxWidth())
}

@Composable
private fun ConsentStep(vm: MainViewModel, onNext: () -> Unit) {
    Heading("Help Fils learn new banks")
    Text(
        "We send only the shape of a message: no amounts, names or numbers.",
        style = MaterialTheme.typography.bodyLarge, color = Ink.muted,
    )
    Panel(Modifier.fillMaxWidth()) {
        Text("For example, this message", style = MaterialTheme.typography.labelMedium, color = Ink.muted)
        Text("Your Visa card ending 1234 was used for AED 45.50 at NOON on 03-10-2026", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(top = 2.dp))
        Text("is shared only as", style = MaterialTheme.typography.labelMedium, color = Ink.muted, modifier = Modifier.padding(top = 10.dp))
        Text("Your Visa card ending {CARD} was used for {CUR} {AMOUNT} at {TEXT} on {DATE}", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(top = 2.dp))
    }
    Text(
        "Only messages the app could not read, or that you fix, are shared, and never OTPs. Nothing is tied to you: no account, phone number or name. " +
            "You can turn this off any time in More → Security and backup → Privacy.",
        style = MaterialTheme.typography.bodyMedium, color = Ink.muted,
    )
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
        SoftButton("No thanks", { vm.setShareConsent(false); onNext() }, Modifier.weight(1f))
        HeroButton("Allow", { vm.setShareConsent(true); onNext() }, Modifier.weight(1.4f))
    }
}

@Composable
private fun FindBanksStep(vm: MainViewModel, onDone: () -> Unit) {
    val scan by vm.scan.collectAsStateWithLifecycle()
    val syncing by vm.syncing.collectAsStateWithLifecycle()
    val syncProgress by vm.syncProgress.collectAsStateWithLifecycle()
    val picked = remember { mutableStateMapOf<String, Boolean>() }
    val names = remember { mutableStateMapOf<String, String>() }
    // Banks the app knows, found on this phone: ticked unless you left them out before.
    val excludedBefore by vm.excludedBanks.collectAsStateWithLifecycle()
    val track = remember { mutableStateMapOf<String, Boolean>() }
    val finished by vm.syncsFinished.collectAsStateWithLifecycle()
    // -1 = not importing; otherwise the finished-sync count when Import was tapped.
    var importFrom by rememberSaveable { mutableIntStateOf(-1) }
    val importing = importFrom >= 0
    LaunchedEffect(Unit) { if (scan.result == null) vm.scanSenders() }
    // Move on once the import started by the button has finished.
    LaunchedEffect(finished, importFrom) { if (importFrom >= 0 && finished > importFrom) { importFrom = -1; onDone() } }

    Heading("Your banks")
    val r = scan.result
    when {
        scan.running || r == null && scan.error == null -> Row(verticalAlignment = Alignment.CenterVertically) {
            CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
            Spacer(Modifier.width(10.dp))
            Text("Looking through your messages…", color = Ink.muted)
        }
        scan.error != null -> Text(scan.error ?: "", color = Ink.red)
        r != null -> {
            if (r.known.isEmpty() && r.suggestions.isEmpty()) {
                Text(
                    "No bank messages found yet. That's fine: new ones are picked up when they arrive, and you can add a bank sender later in More → Bank senders.",
                    color = Ink.muted,
                )
            }
            if (r.known.isNotEmpty()) {
                Panel(Modifier.fillMaxWidth()) {
                    Text("Found", style = MaterialTheme.typography.titleSmall)
                    Text("Untick any bank you don't want the app to track.", style = MaterialTheme.typography.bodySmall, color = Ink.muted)
                    r.known.forEach { (bank, n) ->
                        val on = track[bank] ?: excludedBefore.none { it.equals(bank, ignoreCase = true) }
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.fillMaxWidth().padding(top = 4.dp).clickable { track[bank] = !on },
                        ) {
                            Checkbox(on, { track[bank] = it })
                            Text(bank, modifier = Modifier.weight(1f), color = if (on) Ink.text else Ink.muted)
                            Text("$n messages", color = Ink.muted, style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
            }
            if (r.suggestions.isNotEmpty()) {
                Panel(Modifier.fillMaxWidth()) {
                    Text("These look like banks too", style = MaterialTheme.typography.titleSmall)
                    Text("Tick the ones that are your banks, and check the name.", style = MaterialTheme.typography.bodySmall, color = Ink.muted)
                    r.suggestions.forEach { s ->
                        val on = picked[s.sender] ?: true
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 8.dp)) {
                            Checkbox(on, { picked[s.sender] = it })
                            Column(Modifier.weight(1f)) {
                                OutlinedTextField(
                                    names[s.sender] ?: s.name ?: s.sender, { names[s.sender] = it }, singleLine = true,
                                    label = { Text("${s.sender} · ${s.alerts} messages") }, modifier = Modifier.fillMaxWidth(),
                                )
                                Text(s.sample, style = MaterialTheme.typography.bodySmall, color = Ink.faint, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                }
            }
        }
    }
    Button(
        onClick = {
            val add = r?.suggestions.orEmpty().filter { picked[it.sender] ?: true }.map { it.sender to (names[it.sender] ?: it.name ?: it.sender) }
            // Banks left unticked are not tracked (changeable later in More → Bank senders).
            r?.known?.let { known ->
                val off = known.map { it.first }.filter { b -> !(track[b] ?: excludedBefore.none { it.equals(b, ignoreCase = true) }) }.toSet()
                val keep = excludedBefore.filterNot { e -> known.any { it.first.equals(e, ignoreCase = true) } }.toSet()
                vm.setExcludedBanksBeforeImport(keep + off)
            }
            // Suggested senders you left unticked are never offered again (also not in Needs review).
            vm.declineSenders(r?.suggestions.orEmpty().filter { !(picked[it.sender] ?: true) }.map { it.sender })
            importFrom = finished
            // Senders first, then one import that includes their older messages.
            if (add.isNotEmpty()) vm.addSenders(add, syncAfter = true, via = "setup") else vm.sync()
        },
        enabled = !scan.running && !syncing && !importing,
        modifier = Modifier.fillMaxWidth(),
    ) {
        if (syncing) { CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp, color = Ink.onAccent); Spacer(Modifier.width(8.dp)) }
        Text(if (syncing) "Importing…" else "Import my bank messages")
    }
    if (syncing) {
        val pr = syncProgress
        if (pr != null && pr.second > 0) {
            androidx.compose.material3.LinearProgressIndicator(progress = { pr.first.toFloat() / pr.second }, modifier = Modifier.fillMaxWidth())
            Text("Read ${pr.first} of ${pr.second} messages", style = MaterialTheme.typography.bodySmall, color = Ink.muted)
        } else {
            androidx.compose.material3.LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            Text("Finding your bank messages…", style = MaterialTheme.typography.bodySmall, color = Ink.muted)
        }
    }
    TextButton(onClick = onDone, modifier = Modifier.fillMaxWidth()) { Text("Skip") }
}

@Composable
private fun DoneStep(vm: MainViewModel, onLiveToggle: (Boolean) -> Unit, onRemindersToggle: (Boolean) -> Unit) {
    androidx.compose.runtime.LaunchedEffect(Unit) { vm.applyLiveDefault() }
    val live by vm.liveListening.collectAsStateWithLifecycle()
    val reminders by vm.remindersOn.collectAsStateWithLifecycle()
    val summary by vm.lastSyncSummary.collectAsStateWithLifecycle()
    Heading("You're set")
    summary?.let { Text("Imported: $it.", style = MaterialTheme.typography.bodyLarge) }
    Panel(Modifier.fillMaxWidth()) {
        SettingSwitchRow("Record new messages automatically", "Each bank SMS is added as it arrives. Otherwise, tap Sync (↻) now and then.", live, onLiveToggle)
        SettingSwitchRow("Card due-date reminders", "A notification before a card payment is due.", reminders, onRemindersToggle)
    }
    Text(
        "Tip: tap a transaction to change its category; the app learns and does the same for that merchant next time. Help is in More → Help and questions.",
        style = MaterialTheme.typography.bodySmall, color = Ink.muted,
    )
    HeroButton("Start", { vm.finishOnboarding() }, Modifier.fillMaxWidth())
}

@Composable
private fun Feature(icon: ImageVector, title: String, text: String) {
    Row(verticalAlignment = Alignment.Top) {
        IconBadge(icon, Ink.green, 40.dp)
        Spacer(Modifier.width(14.dp))
        Column {
            Text(title, style = MaterialTheme.typography.titleSmall)
            Text(text, style = MaterialTheme.typography.bodyMedium, color = Ink.muted)
        }
    }
}

@Composable
private fun StepDots(step: Int, count: Int) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
        repeat(count) { i ->
            Box(Modifier.weight(1f).height(6.dp).clip(RoundedCornerShape(50)).then(if (i <= step) Modifier.background(Ink.hero) else Modifier.background(Ink.surfaceHighest)))
        }
    }
}

@Composable
private fun Heading(text: String) = Text(
    text, Modifier.fillMaxWidth(), style = MaterialTheme.typography.headlineSmall, textAlign = androidx.compose.ui.text.style.TextAlign.Center,
)

/** The soft round picture at the top of each step. */
@Composable
private fun StepArt(icon: ImageVector) = Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
    Box(
        Modifier.size(120.dp).clip(RoundedCornerShape(50)).background(androidx.compose.ui.graphics.Brush.radialGradient(listOf(Ink.tone(Ink.amber), Ink.tone(Ink.violet)))),
        contentAlignment = Alignment.Center,
    ) { Icon(icon, null, Modifier.size(52.dp), tint = Ink.text) }
}
