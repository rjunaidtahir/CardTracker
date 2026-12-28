package com.uaefinancial.tracker.ui

import androidx.core.net.toUri
import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.fragment.app.FragmentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.uaefinancial.tracker.core.ListFilter
import com.uaefinancial.tracker.core.MerchantTotal
import kotlinx.coroutines.launch

/** FragmentActivity (a ComponentActivity) because BiometricPrompt needs one. */
class MainActivity : FragmentActivity() {
    private val vm: MainViewModel by viewModels()
    private lateinit var biometricPrompt: BiometricPrompt

    // Android 9+ only: older versions would need an AppCompat theme for the library's own dialog.
    private fun biometricAvailable(): Boolean =
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.P && BiometricManager.from(this).canAuthenticate(BiometricManager.Authenticators.BIOMETRIC_WEAK) == BiometricManager.BIOMETRIC_SUCCESS

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
        )
        // Must be created in onCreate.
        biometricPrompt = BiometricPrompt(
            this, ContextCompat.getMainExecutor(this),
            object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                    vm.unlockWithBiometric()
                }
            },
        )
        val promptInfo = BiometricPrompt.PromptInfo.Builder()
            .setTitle("Unlock Fils")
            .setNegativeButtonText("Use PIN")
            .setAllowedAuthenticators(BiometricManager.Authenticators.BIOMETRIC_WEAK)
            .build()
        val showBiometric = { biometricPrompt.authenticate(promptInfo) }
        // Only on a fresh start: after a rotation the same intent must not open the PDF again.
        if (savedInstanceState == null) handleIncoming(intent)
        setContent {
            // Status / navigation bar icons follow the theme (dark icons on the light themes).
            val palette = AppThemes.current
            LaunchedEffect(palette.isLight) {
                val style = if (palette.isLight) SystemBarStyle.light(android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT)
                else SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
                enableEdgeToEdge(statusBarStyle = style, navigationBarStyle = style)
            }
            AppTheme {
                val bioOn by vm.biometricOn.collectAsStateWithLifecycle()
                val canBio = remember { biometricAvailable() }
                AppLockGate(vm, onBiometric = if (bioOn && canBio) showBiometric else null) {
                    AppRoot(vm, biometricAvailable = canBio)
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIncoming(intent)
    }

    /** A statement PDF sent here by another app ("Open with" / Share). */
    @Suppress("DEPRECATION")
    private fun handleIncoming(intent: Intent?) {
        intent ?: return
        val uri: Uri? = when (intent.action) {
            Intent.ACTION_VIEW -> intent.data
            Intent.ACTION_SEND -> if (Build.VERSION.SDK_INT >= 33) intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
                else intent.getParcelableExtra<Uri>(Intent.EXTRA_STREAM)
            else -> null
        }
        if (uri != null) vm.incomingPdf.value = uri
    }

    override fun onStart() {
        super.onStart()
        vm.onForeground()
    }

    override fun onStop() {
        super.onStop()
        if (!isChangingConfigurations) vm.onBackground()
    }
}

private fun granted(ctx: Context, permission: String) =
    ContextCompat.checkSelfPermission(ctx, permission) == PackageManager.PERMISSION_GRANTED

private const val RESTRICTED_HINT =
    "If Android says it's restricted: Settings → Apps → Fils → ⋮ → Allow restricted settings, then try again."

@Composable
fun AppRoot(vm: MainViewModel, biometricAvailable: Boolean) {
    val ctx = LocalContext.current
    val nav = vm.nav
    val snackbar = remember { SnackbarHostState() }
    var showBatteryTip by remember { mutableStateOf(false) }
    var addingCard by remember { mutableStateOf(false) }

    val onboarded by vm.onboarded.collectAsStateWithLifecycle()
    val period by vm.period.collectAsStateWithLifecycle()
    val cards by vm.cards.collectAsStateWithLifecycle()
    val excluded by vm.excludedCards.collectAsStateWithLifecycle()
    val summaries by vm.cardSummaries.collectAsStateWithLifecycle()
    val failed by vm.failedSms.collectAsStateWithLifecycle()
    val unknownOpen by vm.unknownMessages.collectAsStateWithLifecycle()
    val reviewTotal = failed.size + unknownOpen.size
    val message by vm.message.collectAsStateWithLifecycle()
    val liveOn by vm.liveListening.collectAsStateWithLifecycle()
    val categories by vm.categories.collectAsStateWithLifecycle()

    // Notifications (Android 13+) are asked for only when you switch reminders or alerts on.
    val notifyLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        if (ok) vm.setReminders(true) else vm.message.value = "Reminders need permission to show notifications."
    }
    val onRemindersToggle: (Boolean) -> Unit = { on ->
        when {
            !on -> vm.setReminders(false)
            Build.VERSION.SDK_INT < 33 || granted(ctx, Manifest.permission.POST_NOTIFICATIONS) -> vm.setReminders(true)
            else -> notifyLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }
    val alertsNotifyLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        if (ok) vm.setAlerts(true) else vm.message.value = "Alerts need permission to show notifications."
    }
    val onAlertsToggle: (Boolean) -> Unit = { on ->
        when {
            !on -> vm.setAlerts(false)
            Build.VERSION.SDK_INT < 33 || granted(ctx, Manifest.permission.POST_NOTIFICATIONS) -> vm.setAlerts(true)
            else -> alertsNotifyLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    // Card pictures: the system photo picker (no storage permission needed).
    var pickingFor by rememberSaveable { mutableStateOf<String?>(null) }
    val imagePicker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        val key = pickingFor
        if (uri != null && key != null) vm.setCardImage(key, uri)
        pickingFor = null
    }

    // Reports: PDF or CSV for the selected period.
    val scope = rememberCoroutineScope()
    var showReport by remember { mutableStateOf(false) }
    val pdfLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/pdf")) { uri ->
        if (uri != null) vm.exportReport(uri, pdf = true)
    }
    val csvLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/csv")) { uri ->
        if (uri != null) vm.exportReport(uri, pdf = false)
    }
    val reportName = "spending-report-" + period.label().replace(Regex("[^A-Za-z0-9]+"), "-").trim('-').lowercase()
    if (showReport) {
        ReportDialog(
            periodLabel = period.label(),
            onPdf = { pdfLauncher.launch("$reportName.pdf") },
            onCsv = { csvLauncher.launch("$reportName.csv") },
            onDismiss = { showReport = false },
        )
    }

    // Backup: system file pickers (nothing leaves the phone unless you choose where to save it).
    val exportLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri ->
        if (uri != null) vm.exportBackup(uri)
    }
    val maskedLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/plain")) { uri ->
        if (uri != null) vm.exportMaskedMessages(uri)
    }
    val importLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) vm.importBackup(uri)
    }

    // READ_SMS: asked by the setup, or the first time you tap Sync / Scan.
    var afterSmsGrant by remember { mutableStateOf<(() -> Unit)?>(null) }
    val readSmsLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        if (ok) afterSmsGrant?.invoke() else vm.message.value = "The app needs permission to read SMS. $RESTRICTED_HINT"
        afterSmsGrant = null
    }
    fun withSms(action: () -> Unit) {
        if (granted(ctx, Manifest.permission.READ_SMS)) action() else { afterSmsGrant = action; readSmsLauncher.launch(Manifest.permission.READ_SMS) }
    }
    val onSync: () -> Unit = { withSms { vm.sync() } }

    // RECEIVE_SMS: asked only the first time you switch automatic recording on.
    fun enableLive() {
        vm.setLiveListening(true)
        if (vm.shouldShowBatteryTip()) showBatteryTip = true
    }
    val receiveSmsLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        if (ok) enableLive() else vm.message.value = "Recording new messages needs permission to receive SMS. $RESTRICTED_HINT"
    }
    val onLiveToggle: (Boolean) -> Unit = { on ->
        when {
            !on -> vm.setLiveListening(false)
            granted(ctx, Manifest.permission.RECEIVE_SMS) -> enableLive()
            else -> receiveSmsLauncher.launch(Manifest.permission.RECEIVE_SMS)
        }
    }

    LaunchedEffect(message) {
        message?.let { snackbar.showSnackbar(it); vm.message.value = null }
    }

    if (showBatteryTip) {
        BatteryTipDialog(
            onOpenSettings = {
                vm.markBatteryTipShown(); showBatteryTip = false
                ctx.startActivity(
                    Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, "package:${ctx.packageName}".toUri())
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                )
            },
            onDismiss = { vm.markBatteryTipShown(); showBatteryTip = false },
        )
    }

    // A statement PDF opened from Gmail / Files / Share: straight to the statement check (after the setup, if it's running).
    val incoming by vm.incomingPdf.collectAsStateWithLifecycle()
    LaunchedEffect(incoming, onboarded) {
        val uri = incoming ?: return@LaunchedEffect
        if (!onboarded) return@LaunchedEffect
        vm.incomingPdf.value = null
        vm.openIncomingPdf(uri)
        if (nav.current !is Route.StatementCheck) nav.push(Route.StatementCheck(null))
    }

    if (!onboarded) {
        OnboardingFlow(vm, onLiveToggle = onLiveToggle, onRemindersToggle = onRemindersToggle)
        return
    }
    // An install from before the sharing option: ask once, the same way the first-run screen does.
    val consent by vm.shareConsent.collectAsStateWithLifecycle()
    if (consent == com.uaefinancial.tracker.learn.Learning.ASKED) {
        AlertDialog(
            onDismissRequest = {},
            containerColor = Ink.surface,
            title = { Text("Fils learns from messages it can't read") },
            text = {
                Text(
                    "To fix messages the app reads wrongly, Fils sends the format of any bank message it can't read, so it can be fixed for you and for everyone " +
                        "with the same bank. Only the format is sent, with amounts, names, numbers and card digits removed: for example, \"Your Visa card ending 1234 was used for AED 45.50 at NOON\" " +
                        "is sent as \"Your Visa card ending {CARD} was used for {CUR} {AMOUNT} at {TEXT}\". This includes any messages already waiting in Needs review. " +
                        "Never the message itself, never OTPs, and nothing is tied to you.\n\n" +
                        "You can turn this off now, or any time in More → Security and backup → Privacy.",
                )
            },
            confirmButton = { androidx.compose.material3.Button(onClick = { vm.setShareConsent(true) }) { Text("Continue") } },
            dismissButton = { TextButton(onClick = { vm.setShareConsent(false) }) { Text("Turn off sharing") } },
        )
    }
    BackHandler(enabled = nav.canGoBack) { nav.back() }
    if (addingCard) AddCardDialog(onAdd = { b, l, t, n, f -> vm.addCard(b, l, t, n, f) }, onDismiss = { addingCard = false })

    // Updated from an earlier version (or just set up): the tour is shown once.
    LaunchedEffect(consent, nav.current) {
        if (consent != com.uaefinancial.tracker.learn.Learning.ASKED && !vm.tourSeen.value && nav.current == Route.Home(Tab.HOME)) {
            vm.setTourSeen(true); nav.push(Route.Tour)
        }
    }

    val entry = nav.top
    val route = entry.route
    val versionName = remember {
        runCatching { ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName }.getOrNull() ?: ""
    }

    val onBack: () -> Unit = { nav.back() }
    // Something you tapped opens its own list in Activity; Back returns here and puts the filters back.
    val openList: (() -> Unit) -> Unit = { change -> val undo = vm.changeFilters(change); nav.push(Route.Home(Tab.ACTIVITY), undo) }
    val openCategory: (Long?) -> Unit = { id -> openList { vm.showOnlyCategory(id) } }
    val openShop: (MerchantTotal) -> Unit = { shop -> openList { vm.showOnly(ListFilter.Shop(shop.key, shop.name)) } }
    val openStatement: (String?) -> Unit = { key -> vm.startStatementCheck(key); nav.push(Route.StatementCheck(key)) }
    val openCardSpends: (String) -> Unit = { key -> openList { vm.showOnlyCard(key) } }

    Box(Modifier.fillMaxSize().background(screenBrush)) {
    Scaffold(
        containerColor = Color.Transparent,
        contentWindowInsets = WindowInsets(0),
        bottomBar = { if (route != Route.Tour) BottomBar(current = (route as? Route.Home)?.tab, reviewCount = reviewTotal, onSelect = { nav.selectTab(it) }) },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        // Each screen keeps its own scroll and tabs while Back can still return to it.
        val states = rememberSaveableStateHolder()
        val known = remember { mutableSetOf<String>() }
        val open = nav.stack.map { it.id }
        LaunchedEffect(open) { (known - open.toSet()).forEach { states.removeState(it) }; known.clear(); known.addAll(open) }
        states.SaveableStateProvider(entry.id) { Box(Modifier.padding(padding).consumeWindowInsets(padding).imePadding().fillMaxSize()) {
            when (route) {
                is Route.Home -> when (route.tab) {
                    Tab.HOME -> HomeScreen(
                        vm, reviewCount = reviewTotal, onOpenReview = { nav.push(Route.Review) }, onSync = onSync, onAdd = { nav.selectTab(Tab.ADD) }, onDueDates = { vm.showDueDates = true; nav.selectTab(Tab.CARDS) },
                        onOpenList = openList, onOpenTransaction = { nav.push(Route.Transaction(it)) },
                        onOpenCard = { nav.push(Route.CardDetail(it)) }, onOpenPlan = { nav.push(Route.Plan(it)) }, onOpenInsights = { nav.push(Route.Insights(it)) },
                    )
                    Tab.ACTIVITY -> ActivityScreen(vm, onSync = onSync, onOpenInsights = { nav.push(Route.Insights(0)) })
                    Tab.ADD -> AddScreen(vm, liveOn = liveOn, onSync = onSync, onStatement = { openStatement(null) }, onLiveToggle = onLiveToggle)
                    Tab.CARDS -> CardsWalletScreen(
                        vm, onOpenCard = { key, tab -> nav.push(Route.CardDetail(key, tab)) }, onShowSpends = openCardSpends, onOpenList = openList,
                        onImportStatement = { openStatement(null) }, onAddCard = { addingCard = true },
                    )
                    Tab.MORE -> MoreScreen(vm, reviewTotal, versionName) { r -> if (r is Route.StatementCheck) openStatement(r.cardKey) else nav.push(r) }
                }
                is Route.CardDetail -> {
                val allPlans by vm.instalmentPlans.collectAsStateWithLifecycle()
                val recentFlow = remember(route.cardKey) { vm.recentFor(route.cardKey) }
                val recent by recentFlow.collectAsStateWithLifecycle(initialValue = emptyList())
                val checks by vm.checkFlags.collectAsStateWithLifecycle()
                val statementList by remember(route.cardKey) { vm.statementsFor(route.cardKey) }.collectAsStateWithLifecycle(initialValue = emptyList())
                val catNames = categories.associate { it.id to it.name }
                val cardNames = cards.associate { it.cardKey to com.uaefinancial.tracker.ui.CardArts.displayName(it) }
                val marks by vm.paidMarks.collectAsStateWithLifecycle()
                val summary = summaries.firstOrNull { it.card.cardKey == route.cardKey }
                val left = summary?.latestBalanceMinor?.let { "${Home.code} ${shownWhole(it)} ${if (summary.card.cardType == com.uaefinancial.tracker.data.CardTypes.ACCOUNT) "in the account" else "left to use"}" }
                SubPage(summary?.let { CardArts.displayName(it.card) } ?: "Card", left, onBack) { CardDetailScreen(
                    plans = allPlans.filter { it.cardKey == route.cardKey },
                    recent = recent,
                    recentRow = { t ->
                        TransactionRow(vm, t, counted = t.cardKey == null || t.cardKey !in excluded, categories = categories, catNames = catNames, cardNames = cardNames, flags = checks[t.id].orEmpty())
                    },
                    startTab = route.tab,
                    markedPaid = summary?.due?.let { vm.isMarkedPaid(marks, it) } == true,
                    onMarkPaid = { paid -> summary?.due?.let { vm.markCardPaid(it, paid) } },
                    summary = summary,
                    periodLabel = period.pillName(),
                    periodBar = {
                        var picking by remember { mutableStateOf(false) }
                        if (picking) PeriodSheet(period, vm) { picking = false }
                        PeriodBar(period, onShift = vm::shiftPeriod, onPick = { picking = true }, gutter = 0.dp)
                        if (period.isOther()) PeriodNote(period, vm, Modifier.padding(top = 6.dp))
                    },
                    statements = statementList,
                    onShowStatementPeriod = { a, b -> openList { vm.showStatementPeriod(route.cardKey, a, b) } },
                    onShowSpends = { openList { vm.showCardSpends(route.cardKey) } },
                    onSetType = { vm.setCardType(route.cardKey, it) },
                    onToggleCounted = { vm.setCardCounted(route.cardKey, it) },
                    onShowTransactions = { openCardSpends(route.cardKey) },
                    onSaveProfile = { n, l, sd, dd, r -> vm.saveCardProfile(route.cardKey, n, l, sd, dd, r) },
                    onSetTheme = { vm.setCardTheme(route.cardKey, it) },
                    onCheckStatement = { vm.startStatementCheck(route.cardKey); nav.push(Route.StatementCheck(route.cardKey)) },
                    onShowSinceStatement = { start -> openList { vm.showSinceStatement(route.cardKey, start) } },
                    onSetFamily = { vm.setCardFamily(route.cardKey, it) },
                    onPickImage = {
                        pickingFor = route.cardKey
                        imagePicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                    },
                    onDelete = { vm.deleteCard(route.cardKey) { nav.back() } },
                    mergeTargets = cards.filter { it.cardKey != route.cardKey && !it.archived },
                    onMerge = { to -> vm.mergeCard(route.cardKey, to) { nav.back() } },
                ) }
                }
                is Route.Transaction -> SubPage("Transaction", null, onBack) {
                    val found by remember(route.id) { vm.transaction(route.id) }.collectAsStateWithLifecycle(initialValue = null)
                    val checks by vm.checkFlags.collectAsStateWithLifecycle()
                    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(Gutter)) {
                        found?.forEach { t ->
                            TransactionRow(
                                vm, t, counted = t.cardKey == null || t.cardKey !in excluded, categories = categories, catNames = categories.associate { it.id to it.name },
                                cardNames = cards.associate { it.cardKey to CardArts.displayName(it) }, flags = checks[t.id].orEmpty(), startOpen = true,
                            )
                        }
                        if (found?.isEmpty() == true) EmptyNote("No longer here", "This transaction was deleted or read again. Look for it in Activity.")
                    }
                }
                is Route.Insights -> InsightsScreen(
                    vm, route.tab, onBack, onActivity = { openList { vm.showOnly(ListFilter.Spends) } }, onOpenCategory = openCategory, onOpenShop = openShop,
                    onOpenCurrency = { code -> openList { vm.showOnly(ListFilter.Currency(code)) } },
                    onOpenCard = { nav.push(Route.CardDetail(it)) }, onRates = { nav.push(Route.CurrencyExport(1)) }, onReport = { showReport = true },
                )
                is Route.Plan -> PlanScreen(vm, route.tab, onBack, onOpenCard = { nav.push(Route.CardDetail(it)) }, onCards = { nav.selectTab(Tab.CARDS) })
                is Route.MessagesAlerts -> MessagesAlertsScreen(vm, route.tab, liveOn, onBack, onLiveToggle, onSync, { showBatteryTip = true }, onRemindersToggle, onAlertsToggle)
                is Route.SecurityBackup -> SecurityBackupScreen(
                    vm, route.tab, biometricAvailable, onBack,
                    onExportBackup = { exportLauncher.launch("fils-backup-${java.time.LocalDate.now()}.zip") },
                    onImportBackup = { importLauncher.launch(arrayOf("application/zip", "application/octet-stream")) },
                    onExportMasked = { maskedLauncher.launch("fils-masked-messages-${java.time.LocalDate.now()}.txt") },
                )
                Route.Appearance -> AppearanceScreen(vm, onBack)
                is Route.CurrencyExport -> CurrencyExportScreen(vm, route.tab, onBack, onPdf = { pdfLauncher.launch("$reportName.pdf") }, onCsv = { csvLauncher.launch("$reportName.csv") })
                Route.LockWidget -> LockWidgetScreen(vm, onBack, onLock = { nav.push(Route.SecurityBackup(0)) })
                Route.Practise -> PractiseScreen(vm, onBack, onHome = { nav.selectTab(Tab.HOME) })
                Route.Tour -> TourScreen { nav.selectTab(Tab.HOME) }
                is Route.StatementCheck -> SubPage("Check a statement", "Add what is missing.", onBack) { StatementCheckScreen(vm) }
                Route.Review -> ReviewScreen(vm, onBack, onShare = {
                    scope.launch {
                        val send = Intent(Intent.ACTION_SEND).setType("text/plain")
                            .putExtra(Intent.EXTRA_SUBJECT, "Bank SMS Fils couldn't read")
                            .putExtra(Intent.EXTRA_TEXT, vm.reviewExportText())
                        ctx.startActivity(Intent.createChooser(send, "Share messages (check them first: they include amounts)"))
                    }
                })
                Route.Senders -> SubPage("Bank senders", "Which messages are from your banks.", onBack) { SendersScreen(vm, onScan = { withSms { vm.scanSenders() } }) }
                Route.Help -> SubPage("Help and questions", "How can we help?", onBack) { HelpScreen() }
                Route.Feedback -> SubPage("Share feedback", "Tell us what would make Fils better.", onBack) { FeedbackScreen() }
            }
        } }
    }
    }
}

/** Home, Activity, the round Add button, Cards, More. */
@Composable
internal fun BottomBar(current: Tab?, reviewCount: Int, onSelect: (Tab) -> Unit) {
    val top = RoundedCornerShape(topStart = 26.dp, topEnd = 26.dp)
    Row(
        Modifier.fillMaxWidth().raised(top, 14.dp).clip(top).background(Ink.surface).navigationBarsPadding().padding(horizontal = 6.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Tab.entries.forEach { tab ->
            val on = tab == current
            val shape = RoundedCornerShape(18.dp)
            Column(
                Modifier.weight(1f).heightIn(min = 58.dp).clip(shape).selectable(selected = on, role = Role.Tab, onClick = { onSelect(tab) }).padding(vertical = 4.dp),
                horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center,
            ) {
                if (tab == Tab.ADD) Box(Modifier.size(50.dp).clip(CircleShape).background(Ink.hero), contentAlignment = Alignment.Center) {
                    Icon(tab.icon, "Add a spend", Modifier.size(28.dp), tint = Ink.onAccent)
                } else {
                    BadgedBox(badge = { if (tab == Tab.MORE && reviewCount > 0) CountBadge(reviewCount) }) { Icon(tab.icon, null, Modifier.size(24.dp), tint = if (on) Ink.green else Ink.muted) }
                    Text(tab.label, style = MaterialTheme.typography.labelMedium, color = if (on) Ink.text else Ink.muted, modifier = Modifier.padding(top = 3.dp), maxLines = 1)
                }
            }
        }
    }
}

@Composable
private fun BatteryTipDialog(onOpenSettings: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Ink.surface,
        title = { Text("Keep recording reliable") },
        text = {
            Text(
                "Some phones put apps to sleep, and then new SMS are missed until you Sync.\n\n" +
                    "Open the app's settings → Battery → Unrestricted.\n\n" +
                    "On Samsung, also: Settings → Battery → Background usage limits → Never sleeping apps → add Fils.",
            )
        },
        confirmButton = { TextButton(onClick = onOpenSettings) { Text("Open app settings") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Got it") } },
    )
}
