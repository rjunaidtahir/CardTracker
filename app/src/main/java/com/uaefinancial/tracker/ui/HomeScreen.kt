package com.uaefinancial.tracker.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.rounded.TrendingDown
import androidx.compose.material.icons.automirrored.rounded.TrendingUp
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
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
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.uaefinancial.tracker.core.BudgetStatus
import com.uaefinancial.tracker.core.CardFilter
import com.uaefinancial.tracker.core.CurrencyTotal
import com.uaefinancial.tracker.core.FirstStep
import com.uaefinancial.tracker.core.HomeSection
import com.uaefinancial.tracker.core.InsightTxn
import com.uaefinancial.tracker.core.ListFilter
import com.uaefinancial.tracker.core.MerchantTotal
import com.uaefinancial.tracker.core.Period
import com.uaefinancial.tracker.core.PeriodKind
import com.uaefinancial.tracker.core.RecurringPayment
import com.uaefinancial.tracker.core.ToPay
import com.uaefinancial.tracker.data.CardEntity
import com.uaefinancial.tracker.data.GoalEntity
import com.uaefinancial.tracker.parser.TxnType
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Locale

private val longDay = DateTimeFormatter.ofPattern("EEEE d MMMM", Locale.ENGLISH)
internal val shortDay: DateTimeFormatter = DateTimeFormatter.ofPattern("d MMM", Locale.ENGLISH)

/** "November" for a month, "the period before" for anything else. */
internal fun Period.beforeName(): String =
    if (kind == PeriodKind.MONTH && start != null) start.format(DateTimeFormatter.ofPattern("MMMM", Locale.ENGLISH)) else "the period before"

internal fun percentOf(part: Long, whole: Long): Int = if (whole <= 0) 0 else (part * 100 / whole).toInt()

/** 3.0 Home: what you spent first, then the sections you chose, in your order. */
@Composable
fun HomeScreen(
    vm: MainViewModel,
    reviewCount: Int,
    onOpenReview: () -> Unit,
    onSync: () -> Unit,
    onAdd: () -> Unit,
    /** Opens Activity after changing what it shows; Back puts the filters back. */
    onOpenList: (change: () -> Unit) -> Unit,
    onOpenTransaction: (Long) -> Unit,
    onOpenCard: (String) -> Unit,
    onOpenPlan: (Int) -> Unit,
    onOpenInsights: (Int) -> Unit,
    onDueDates: () -> Unit,
) {
    val o by vm.overview.collectAsStateWithLifecycle()
    val period by vm.period.collectAsStateWithLifecycle()
    val sections by vm.homeSections.collectAsStateWithLifecycle()
    val name by vm.displayName.collectAsStateWithLifecycle()
    val cards by vm.cards.collectAsStateWithLifecycle()
    val picked by vm.cardFilter.collectAsStateWithLifecycle()
    val categories by vm.categories.collectAsStateWithLifecycle()
    val summaries by vm.cardSummaries.collectAsStateWithLifecycle()
    val budgets by vm.budgetStatus.collectAsStateWithLifecycle()
    val goals by vm.goals.collectAsStateWithLifecycle()
    val toPay by vm.toPay.collectAsStateWithLifecycle()
    val lastSyncAt by vm.lastSyncAt.collectAsStateWithLifecycle()
    val syncing by vm.syncing.collectAsStateWithLifecycle()
    val notice by vm.duplicateNotice.collectAsStateWithLifecycle()
    val twins by vm.twinNotice.collectAsStateWithLifecycle()
    val stepsDone by vm.firstStepsDone.collectAsStateWithLifecycle()
    val stepsHidden by vm.firstStepsHidden.collectAsStateWithLifecycle()
    val names = remember(categories) { categories.associate { it.id to it.name } }
    var arranging by remember { mutableStateOf(false) }
    var pickingPeriod by remember { mutableStateOf(false) }
    if (arranging) ArrangeHomeSheet(sections, onChange = vm::setHomeSections, onDismiss = { arranging = false })
    if (pickingPeriod) PeriodSheet(period, vm, onDismiss = { pickingPeriod = false })
    var pickingCards by remember { mutableStateOf(false) }
    if (pickingCards) CardsSheet(vm) { pickingCards = false }
    var paying by rememberSaveable { mutableStateOf<String?>(null) }
    toPay.firstOrNull { it.id == paying }?.let { ToPaySheet(it, vm, onOpenCard, { onOpenPlan(2) }) { paying = null } }
    val onOpenActivity = { onOpenList { vm.showOnly(null) } }
    val onOpenShop: (MerchantTotal) -> Unit = { m -> onOpenList { vm.showOnly(ListFilter.Shop(m.key, m.name)) } }
    val onOpenSpends: (Period?) -> Unit = { p -> onOpenList { vm.showOnly(ListFilter.Spends); if (p != null) vm.period.value = p } }

    val scroll = androidx.compose.foundation.lazy.rememberLazyListState()
    LazyColumn(Modifier.fillMaxSize().coverStatusBar(scroll), state = scroll, contentPadding = PaddingValues(bottom = 28.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item(key = "top") {
            Column(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(bottomStart = 34.dp, bottomEnd = 34.dp)).background(Brush.linearGradient(Ink.wash))
                    .statusBarsPadding().padding(top = 12.dp, bottom = 14.dp),
            ) {
                Row(Modifier.padding(horizontal = Gutter), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Column(Modifier.weight(1f)) {
                        Text(LocalDate.now().format(longDay), style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold, color = Ink.muted)
                        Text(
                            if (name.isBlank()) "Hello" else "Hi ${name.trim()}", style = MaterialTheme.typography.headlineMedium,
                            maxLines = 1, overflow = TextOverflow.Ellipsis,
                        )
                    }
                    RoundButton(if (Home.hidden) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility, if (Home.hidden) "Show amounts" else "Hide amounts", { vm.setAmountsHidden(!Home.hidden) })
                    RoundButton(Icons.Outlined.Tune, "Arrange Home", { arranging = true })
                }
                if (reviewCount > 0) ReviewBanner(reviewCount, onOpenReview, Modifier.padding(start = Gutter, end = Gutter, top = 12.dp))
                if (HomeSection.HERO in sections && (lastSyncAt != null || o.txnCount > 0)) {
                    Spacer(Modifier.height(12.dp))
                    HeroCards(o, names, onOpenSpends, onOpenTransaction, onOpenShop, { onOpenList { vm.showOnly(ListFilter.MoneyIn) } }, { onOpenInsights(1) })
                }
            }
        }
        if (notice > 0) item(key = "duplicates") {
            Panel(Modifier.padding(horizontal = Gutter).fillMaxWidth()) {
                Text(if (notice == 1) "Joined 1 purchase that was saved twice" else "Joined $notice purchases that were saved twice", style = MaterialTheme.typography.titleSmall)
                Text("Each had both a bank SMS and an app notification. They now count once, so your total may be lower.", style = MaterialTheme.typography.bodySmall, color = Ink.muted, modifier = Modifier.padding(top = 2.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 10.dp)) {
                    InkButton("OK", vm::dismissDuplicateNotice)
                    LinkText("Undo", { vm.undoDuplicates() })
                }
            }
        }
        if (twins > 0) item(key = "twins") {
            Panel(Modifier.padding(horizontal = Gutter).fillMaxWidth()) {
                Text(if (twins == 1) "Joined 1 payment that was counted twice" else "Joined $twins payments that were counted twice", style = MaterialTheme.typography.titleSmall)
                Text("The bank sent two messages for each. They are now one entry, on the account the bank named.", style = MaterialTheme.typography.bodySmall, color = Ink.muted, modifier = Modifier.padding(top = 2.dp))
                Row(modifier = Modifier.padding(top = 10.dp)) { InkButton("OK", vm::dismissTwinNotice) }
            }
        }
        if (o.loaded && lastSyncAt == null && o.txnCount == 0) item(key = "welcome") {
            Panel(Modifier.padding(horizontal = Gutter).fillMaxWidth(), padding = PaddingValues(20.dp)) {
                Text("Let's fill this page", style = MaterialTheme.typography.titleLarge)
                Text("Read your bank messages, or type a spend yourself. Everything stays on this phone.", style = MaterialTheme.typography.bodyMedium, color = Ink.muted, modifier = Modifier.padding(top = 4.dp))
                HeroButton(if (syncing) "Reading your messages…" else "Read my bank messages", onSync, Modifier.fillMaxWidth().padding(top = 14.dp), enabled = !syncing)
                SoftButton("Type a spend", onAdd, Modifier.fillMaxWidth().padding(top = 8.dp))
            }
        }
        item(key = "period") { PeriodBar(period, onShift = vm::shiftPeriod, onPick = { pickingPeriod = true }) }
        if (period.isOther()) item(key = "period-note") { PeriodNote(period, vm) }
        item(key = "cards-filter") { CardPills(cards, picked, vm, onChoose = { pickingCards = true }) }
        if (!stepsHidden && o.loaded) item(key = "first-steps") {
            FirstSteps(FirstStep.done(stepsDone, lastSyncAt != null || o.txnCount > 0, budgets.isNotEmpty()), vm::hideFirstSteps, Modifier.padding(horizontal = Gutter)) { step ->
                when (step) {
                    FirstStep.READ -> onSync()
                    FirstStep.CATEGORY -> onOpenInsights(0)
                    FirstStep.DUE -> onDueDates()
                    FirstStep.TYPE -> onAdd()
                    FirstStep.BUDGET -> onOpenPlan(1)
                }
            }
        }
        sections.filter { it != HomeSection.HERO }.forEach { s ->
            // A section with nothing to say is left out rather than shown empty.
            val body: (@Composable ColumnScope.() -> Unit)? = when (s) {
                HomeSection.CATEGORIES -> o.byCategory.takeIf { it.isNotEmpty() }?.let { l -> { ShopTiles(l, o.spentMinor, names) { id -> onOpenList { vm.showOnlyCategory(id) } } } }
                HomeSection.MERCHANTS -> o.merchants.takeIf { it.isNotEmpty() }?.let { l -> { TopMerchants(l.take(5), o.spentMinor, period, onOpenShop) } }
                HomeSection.TO_PAY -> toPay.takeIf { it.isNotEmpty() }?.let { l -> { ToPayRings(l, { paying = it.id }) { onOpenPlan(0) } } }
                HomeSection.CARDS -> o.byCard.takeIf { it.isNotEmpty() }?.let { _ -> { CardStack(o, cards, summaries, onOpenCard) { onOpenList { vm.showCardSpends(CardFilter.TYPED) } } } }
                HomeSection.RECURRING -> o.recurring.takeIf { it.isNotEmpty() }?.let { l -> { l.take(3).forEach { r -> Ticket(r, onClick = { onOpenList { vm.showRecurring(r) } }) } } }
                HomeSection.TREND -> o.timeline.takeIf { it.size > 1 && o.spentMinor > 0 }?.let { _ -> { TrendBars(o) { onOpenSpends(it) } } }
                HomeSection.BUDGETS -> if (!o.loaded) null else ({ BudgetJars(budgets, names) { onOpenPlan(1) } })
                HomeSection.LATEST -> o.latest.takeIf { it.isNotEmpty() }?.let { l -> { LatestList(l.take(6), onOpenTransaction) } }
                HomeSection.GOALS -> goals.takeIf { it.isNotEmpty() }?.let { l -> { GoalBars(l) { onOpenPlan(4) } } }
                HomeSection.FOREIGN -> o.byCurrency.takeIf { it.isNotEmpty() }?.let { l -> { Stamps(l) { code -> onOpenList { vm.showOnly(ListFilter.Currency(code)) } } } }
                HomeSection.HERO -> null
            }
            if (body != null) item(key = s.name) {
                Column(Modifier.padding(horizontal = Gutter), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    val (link, go) = when (s) {
                        HomeSection.CATEGORIES -> "See all" to { onOpenInsights(0) }
                        HomeSection.MERCHANTS -> "See all" to { onOpenInsights(3) }
                        HomeSection.RECURRING -> "Manage" to { onOpenPlan(3) }
                        HomeSection.LATEST -> "See all" to onOpenActivity
                        else -> null to {}
                    }
                    SectionTitle(s.label, action = link, onAction = go)
                    body()
                }
            }
        }
    }
}

// ================================================================ top

@Composable
private fun ReviewBanner(n: Int, onClick: () -> Unit, modifier: Modifier) {
    val shape = RoundedCornerShape(50)
    Row(
        modifier.fillMaxWidth().clip(shape).background(Ink.surface).border(1.5.dp, Ink.amber.copy(alpha = 0.35f), shape).clickable(role = Role.Button, onClick = onClick)
            .padding(start = 8.dp, end = 6.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.heightIn(min = 34.dp).clip(shape).background(Ink.tone(Ink.amber)).padding(horizontal = 13.dp, vertical = 7.dp), contentAlignment = Alignment.Center) {
            Text("$n", style = MaterialTheme.typography.labelLarge, color = Ink.amber)
        }
        Text(if (n == 1) "bank message needs a look" else "bank messages need a look", style = MaterialTheme.typography.labelLarge, modifier = Modifier.weight(1f).padding(horizontal = 10.dp), maxLines = 2)
        InkButton("Review", onClick)
    }
}

/** ‹ December 2026 › with the name opening the period sheet. */
@Composable
fun PeriodBar(period: Period, onShift: (Int) -> Unit, onPick: () -> Unit, modifier: Modifier = Modifier, gutter: Dp = Gutter) {
    val forward = period.isBounded && period.end?.isBefore(LocalDate.now()) == true
    Row(modifier.fillMaxWidth().padding(horizontal = gutter), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        RoundButton(Icons.AutoMirrored.Rounded.KeyboardArrowLeft, "Earlier", { onShift(-1) }, enabled = period.isBounded)
        val shape = RoundedCornerShape(17.dp)
        Row(
            Modifier.weight(1f).height(48.dp).raised(shape, 6.dp).clip(shape).background(if (period.isOther()) Ink.greenDim else Ink.surface).outlined(shape)
                .then(if (period.isOther()) Modifier.border(1.5.dp, Ink.green, shape) else Modifier).clickable(role = Role.Button, onClick = onPick),
            horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(period.label(), style = MaterialTheme.typography.labelLarge.copy(fontSize = 15.sp), maxLines = 1, overflow = TextOverflow.Ellipsis)
            Icon(Icons.Rounded.KeyboardArrowDown, null, Modifier.size(20.dp), tint = Ink.muted)
        }
        RoundButton(Icons.AutoMirrored.Rounded.KeyboardArrowRight, "Later", { onShift(1) }, enabled = forward)
    }
}

/** Six cards to swipe: the total, against the period before, pace, biggest spend, most visited, money in. Each opens what it counts. */
@Composable
private fun HeroCards(
    o: OverviewState, names: Map<Long, String>,
    /** The purchases and refunds of a period; null = the one shown. */
    onSpends: (Period?) -> Unit,
    onTransaction: (Long) -> Unit, onShop: (MerchantTotal) -> Unit, onMoneyIn: () -> Unit, onDays: () -> Unit,
) {
    val pager = rememberPagerState { 6 }
    HorizontalPager(pager, contentPadding = PaddingValues(horizontal = Gutter), pageSpacing = 10.dp) { page ->
        val shape = RoundedCornerShape(30.dp)
        val c = listOf(Ink.green, Ink.violet, Ink.amber, Ink.red, CategoryStyle.color(o.merchants.firstOrNull()?.categoryId), Ink.violet)[page]
        val big = o.biggest
        val often = o.merchants.maxWithOrNull(compareBy<MerchantTotal> { it.count }.thenBy { it.amountMinor })
        val spends = { onSpends(null) }
        val open: (() -> Unit)? = when (page) {
            2 -> onDays
            3 -> big?.let { { onTransaction(it.id) } }
            4 -> often?.let { { onShop(it) } }
            5 -> onMoneyIn
            else -> spends
        }
        Column(
            Modifier.fillMaxWidth().height(262.dp).graphicsLayer {
                // Follows the finger: a card on its way in or out is a little smaller, tilted and paler, and never lets go of the edge next to the one in front.
                val off = ((page - pager.currentPage) - pager.currentPageOffsetFraction).coerceIn(-1f, 1f)
                val far = kotlin.math.abs(off)
                transformOrigin = TransformOrigin(if (off > 0) 0f else 1f, 0.5f)
                scaleX = 1f - 0.07f * far; scaleY = 1f - 0.10f * far
                rotationY = -10f * off; cameraDistance = 16f * density
                alpha = 1f - 0.35f * far
            }.raised(shape, 12.dp).clip(shape).background(Ink.surface)
                .background(Brush.linearGradient(listOf(c.copy(alpha = 0.20f), Color.Transparent, c.copy(alpha = 0.08f)))).outlined(shape)
                .clickable(enabled = open != null, role = Role.Button) { open?.invoke() },
        ) {
            if (page == 0) TotalCard(o, names) else Column(Modifier.fillMaxSize().padding(20.dp)) {
                val has = o.previous != null && o.previousMinor > 0
                when (page) {
                    1 -> {
                        val diff = o.spentMinor - o.previousMinor
                        FactCard(
                            "Against ${o.previous?.beforeName() ?: "before"}", if (has) shownWhole(kotlin.math.abs(diff)) else "—",
                            if (has) "${Home.code} ${if (diff > 0) "more" else "less"} spent" else "Nothing earlier to compare with.",
                        )
                        if (has) {
                            val max = maxOf(o.spentMinor, o.previousMinor, 1L).toFloat()
                            CompareBar("This period", o.spentMinor, o.spentMinor / max, Ink.hero, spends)
                            CompareBar(o.previous?.beforeName()?.replaceFirstChar { it.uppercase() } ?: "Before", o.previousMinor, o.previousMinor / max, Brush.linearGradient(listOf(Ink.green.copy(alpha = 0.45f), Ink.green.copy(alpha = 0.45f)))) { onSpends(o.previous) }
                        }
                    }
                    2 -> {
                        FactCard("Your pace", shownWhole(o.avgPerDayMinor), "${Home.code} a day on average")
                        FactPair("${o.txnCount}" to "spends", shownWhole(if (o.txnCount > 0) o.spentMinor / o.txnCount else 0) to "each on average", spends, spends)
                    }
                    3 -> {
                        FactCard("Biggest spend", big?.amountAedMinor?.let { shownWhole(it) } ?: "—", big?.merchant ?: "No spends yet.")
                        if (big != null) FactPair(big.date.format(shortDay) to "the day", "${percentOf(big.amountAedMinor ?: 0, o.spentMinor)}%" to "of the total", open, spends)
                    }
                    4 -> {
                        FactCard("Where you go most", often?.let { "${it.count}×" } ?: "—", often?.name ?: "No spends yet.")
                        if (often != null && often.count > 0) FactPair(shownWhole(often.amountMinor) to "spent there", shownWhole(often.amountMinor / often.count) to "a visit", open, open)
                    }
                    else -> {
                        FactCard("Money in", shownWhole(o.moneyInMinor), "${Home.code} came into your accounts")
                        FactPair(shownWhole(o.spentMinor) to "spent", (if (o.moneyInMinor > 0) "${percentOf(o.spentMinor, o.moneyInMinor)}%" else "—") to "of money in", spends, onMoneyIn)
                    }
                }
            }
        }
    }
    PageDots(6, pager.currentPage, Modifier.fillMaxWidth().padding(top = 12.dp).semantics { contentDescription = "Card ${pager.currentPage + 1} of 6" }, center = true)
}

@Composable
private fun ColumnScope.TotalCard(o: OverviewState, names: Map<Long, String>) {
    Column(Modifier.padding(start = 20.dp, end = 20.dp, top = 16.dp)) {
        Text("Total spent", style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold, color = Ink.muted)
        Row(verticalAlignment = Alignment.Bottom) {
            Text(Home.code, style = MaterialTheme.typography.titleLarge, color = Ink.muted, modifier = Modifier.padding(bottom = 6.dp, end = 7.dp))
            Text(shownWhole(o.spentMinor), style = MaterialTheme.typography.displayMedium.copy(fontSize = 42.sp), maxLines = 1, softWrap = false)
        }
        ChangeLine(o)
    }
    Spacer(Modifier.weight(1f))
    Sparkline(o.timeline.map { it.amountMinor }, Ink.green, Modifier.fillMaxWidth().height(66.dp).clearAndSetSemantics {})
    Column(Modifier.padding(start = 20.dp, end = 20.dp, top = 8.dp, bottom = 14.dp)) {
        val cats = o.byCategory
        SplitBar(cats.map { it.second to CategoryStyle.color(it.first) }, Modifier.clearAndSetSemantics {})
        Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            cats.take(3).forEach { (id, v) ->
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f, fill = false)) {
                    Box(Modifier.size(8.dp).clip(CircleShape).background(CategoryStyle.color(id)))
                    Text(
                        " ${names[id] ?: "Uncategorised"} ${percentOf(v, o.spentMinor)}%", style = MaterialTheme.typography.labelMedium, color = Ink.muted,
                        maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            if (cats.isEmpty()) Text("No spends yet", style = MaterialTheme.typography.labelMedium, color = Ink.muted)
        }
    }
}

/** ▼ 8% less than November. */
@Composable
fun ChangeLine(o: OverviewState, modifier: Modifier = Modifier) {
    if (o.previous == null || o.previousMinor <= 0) {
        Text("No earlier period to compare", style = MaterialTheme.typography.bodySmall, color = Ink.muted, modifier = modifier)
        return
    }
    val diff = o.spentMinor - o.previousMinor
    val up = diff > 0
    val c = if (up) Ink.red else Ink.violet
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        Row(Modifier.clip(RoundedCornerShape(50)).background(c.copy(alpha = 0.13f)).padding(horizontal = 9.dp, vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(if (up) Icons.AutoMirrored.Rounded.TrendingUp else Icons.AutoMirrored.Rounded.TrendingDown, null, Modifier.size(15.dp), tint = c)
            Text(" ${kotlin.math.abs(diff) * 100 / o.previousMinor}%", style = MaterialTheme.typography.labelLarge, color = c)
        }
        Text("  ${if (up) "more" else "less"} than ${o.previous.beforeName()}", style = MaterialTheme.typography.bodySmall, color = Ink.muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun FactCard(label: String, figure: String, note: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(label, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold, color = Ink.muted, modifier = Modifier.weight(1f))
        Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, Modifier.size(22.dp), tint = Ink.muted)
    }
    Text(figure, style = MaterialTheme.typography.displayMedium.copy(fontSize = 42.sp), maxLines = 1, softWrap = false)
    Text(note, style = MaterialTheme.typography.bodyMedium, color = Ink.muted, maxLines = 2, overflow = TextOverflow.Ellipsis)
}

@Composable
private fun ColumnScope.FactPair(a: Pair<String, String>, b: Pair<String, String>, onA: (() -> Unit)?, onB: (() -> Unit)?) {
    Spacer(Modifier.weight(1f))
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        listOf(a to onA, b to onB).forEach { (fact, go) ->
            Row(
                Modifier.weight(1f).clip(RoundedCornerShape(18.dp)).background(Ink.surface.copy(alpha = 0.75f))
                    .clickable(enabled = go != null, role = Role.Button) { go?.invoke() }.padding(start = 12.dp, end = 6.dp, top = 12.dp, bottom = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text(fact.first, style = MaterialTheme.typography.titleMedium, maxLines = 1)
                    Text(fact.second, style = MaterialTheme.typography.bodySmall, color = Ink.muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                if (go != null) Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, Modifier.size(18.dp), tint = Ink.muted)
            }
        }
    }
}

@Composable
private fun CompareBar(name: String, minor: Long, fraction: Float, brush: Brush, onClick: () -> Unit) {
    Column(Modifier.clip(RoundedCornerShape(12.dp)).clickable(role = Role.Button, onClick = onClick).padding(top = 6.dp, bottom = 4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(name, style = MaterialTheme.typography.bodySmall, color = Ink.muted, modifier = Modifier.weight(1f))
            Text(shownWhole(minor), style = MaterialTheme.typography.labelLarge)
            Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, Modifier.size(18.dp), tint = Ink.muted)
        }
        Meter(fraction, Modifier.padding(top = 4.dp), brush)
    }
}

// ================================================================ sections

/** Five things worth doing once; each line opens the place and ticks itself when done. */
@Composable
private fun FirstSteps(done: Set<FirstStep>, onHide: () -> Unit, modifier: Modifier, onShow: (FirstStep) -> Unit) {
    val all = FirstStep.entries
    Panel(modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(if (done.size == all.size) "You know your way around" else "Get to know Fils", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
            Text("${done.size} of ${all.size} done", style = MaterialTheme.typography.labelLarge, color = Ink.green)
        }
        Meter(done.size / all.size.toFloat(), Modifier.padding(top = 8.dp, bottom = 4.dp))
        all.forEach { step ->
            val ticked = step in done
            Row(
                Modifier.fillMaxWidth().heightIn(min = 48.dp).clip(RoundedCornerShape(12.dp)).clickable(enabled = !ticked, role = Role.Button) { onShow(step) }.padding(vertical = 5.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Box(
                    Modifier.size(24.dp).clip(CircleShape).then(if (ticked) Modifier.background(Ink.green) else Modifier.border(2.dp, Ink.muted.copy(alpha = 0.5f), CircleShape)),
                    contentAlignment = Alignment.Center,
                ) { if (ticked) Icon(Icons.Rounded.Check, "Done", Modifier.size(16.dp), tint = Ink.onAccent) }
                Column(Modifier.weight(1f)) {
                    Text(step.title, style = MaterialTheme.typography.titleSmall)
                    Text(step.note, style = MaterialTheme.typography.bodySmall, color = Ink.muted)
                }
                if (!ticked) Text("Show me ›", style = MaterialTheme.typography.labelLarge, color = Ink.green)
            }
        }
        LinkText(if (done.size == all.size) "Close this list" else "Hide this list", onHide, Modifier.align(Alignment.End), color = Ink.muted)
    }
}

/** "All cards", then the cards you ticked (each with its own ×), then the rest. */
@Composable
private fun CardPills(cards: List<CardEntity>, picked: Set<String>, vm: MainViewModel, onChoose: () -> Unit) {
    val row = rememberLazyListState()
    // A ticked card moves next to "All cards"; the row follows it there.
    LaunchedEffect(picked) { if (picked.isNotEmpty()) row.animateScrollToItem(0) }
    val shown = cards.filter { it.countInSpending && !it.archived }
    LazyRow(state = row, contentPadding = PaddingValues(horizontal = Gutter), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        item(key = "all") { Pill("All cards", picked.isEmpty(), onClick = { vm.selectCard(null) }) }
        items(cards.filter { it.cardKey in picked }, key = { it.cardKey }) { c -> PickedPill(CardArts.displayName(c)) { vm.toggleCard(c.cardKey) } }
        if (CardFilter.TYPED in picked) item(key = CardFilter.TYPED) { PickedPill("Typed by you") { vm.toggleCard(CardFilter.TYPED) } }
        item(key = "choose") { Pill("Choose cards", false, onClick = onChoose, icon = Icons.Outlined.Tune) }
        items(shown.filter { it.cardKey !in picked }, key = { it.cardKey }) { c -> Pill(CardArts.displayName(c), false, onClick = { vm.toggleCard(c.cardKey) }) }
    }
}

@Composable
private fun PickedPill(name: String, onRemove: () -> Unit) {
    Row(
        Modifier.heightIn(min = 40.dp).clip(RoundedCornerShape(50)).background(Ink.ink).clickable(role = Role.Button, onClickLabel = "Remove", onClick = onRemove).padding(start = 14.dp, end = 10.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text(name, style = MaterialTheme.typography.labelLarge, color = Ink.onInk, maxLines = 1)
        Icon(Icons.Rounded.Close, null, Modifier.size(18.dp), tint = Ink.onInk)
    }
}

/** Three shops in a row, each with its category's picture; the bar behind the amount shows its size against the largest. */
@Composable
internal fun ShopTiles(cats: List<Pair<Long?, Long>>, total: Long, names: Map<Long, String>, onOpen: (Long?) -> Unit) {
    val top = cats.first().second.coerceAtLeast(1)
    // Every tile has the same height, and grows with your text size: awning, badge, picture, two lines of name, amount.
    val perSp = with(LocalDensity.current) { 1.sp.toDp() }
    val badge = perSp * 20; val nameArea = perSp * 38; val amount = perSp * 30
    val tile = 14.dp + 6.dp + badge + 54.dp + 4.dp + nameArea + amount + 12.dp
    cats.take(6).chunked(3).forEach { row ->
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            row.forEach { (id, v) ->
                val c = CategoryStyle.color(id)
                val name = names[id] ?: "Uncategorised"
                val shape = RoundedCornerShape(18.dp)
                Column(
                    Modifier.weight(1f).height(tile).clip(shape).background(Ink.tone(c)).clickable(role = Role.Button) { onOpen(id) }
                        .semantics { contentDescription = "$name, ${shown(v)}, ${percentOf(v, total)}% of the total" },
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Awning(c, Modifier.fillMaxWidth().height(14.dp))
                    Box(Modifier.fillMaxWidth().padding(top = 3.dp, bottom = 3.dp).height(badge)) {
                        if (v == top && cats.size > 1) Text(
                            "Biggest", style = MaterialTheme.typography.labelSmall, color = Ink.onInk,
                            modifier = Modifier.align(Alignment.CenterEnd).padding(end = 5.dp).clip(RoundedCornerShape(50)).background(Ink.ink).padding(horizontal = 7.dp, vertical = 2.dp),
                        )
                    }
                    // The same picture the category has everywhere else in the app.
                    Box(Modifier.size(54.dp).clip(CircleShape).background(Ink.surface), contentAlignment = Alignment.Center) {
                        Icon(CategoryStyle.icon(id), null, Modifier.size(32.dp), tint = c)
                    }
                    Box(Modifier.padding(top = 4.dp).fillMaxWidth().height(nameArea).padding(horizontal = 6.dp), contentAlignment = Alignment.Center) {
                        Text(name, style = MaterialTheme.typography.labelLarge.copy(lineHeight = 17.sp), textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    }
                    // The colour behind the amount shows its size against the largest one.
                    Box(Modifier.padding(horizontal = 7.dp).fillMaxWidth().height(amount).clip(RoundedCornerShape(50)).background(Ink.surface), contentAlignment = Alignment.Center) {
                        Box(Modifier.align(Alignment.CenterStart).fillMaxHeight().fillMaxWidth((v.toFloat() / top).coerceIn(0.06f, 1f)).background(c.copy(alpha = if (Ink.isLight) 0.42f else 0.5f)))
                        Text(shownWhole(v), style = MaterialTheme.typography.titleSmall, maxLines = 1, softWrap = false)
                    }
                }
            }
            repeat(3 - row.size) { Spacer(Modifier.weight(1f)) }
        }
    }
    Text("A longer bar means more spending. Tap a shop for its spends.", style = MaterialTheme.typography.bodySmall, color = Ink.muted)
}

@Composable
private fun Awning(color: Color, modifier: Modifier) = Canvas(modifier) {
    val n = 7
    val w = size.width / n
    repeat(n) { i ->
        val c = if (i % 2 == 0) color else Color.White
        val r = androidx.compose.ui.geometry.CornerRadius(w * 0.35f)
        drawRect(c, Offset(i * w, 0f), Size(w + 0.5f, size.height * 0.6f))
        drawRoundRect(c, Offset(i * w, 0f), Size(w, size.height), r)
    }
}

@Composable
private fun TopMerchants(list: List<MerchantTotal>, total: Long, period: Period, onOpen: (MerchantTotal) -> Unit) {
    Panel(Modifier.fillMaxWidth(), padding = PaddingValues(10.dp)) {
        val max = list.first().amountMinor.coerceAtLeast(1)
        list.forEachIndexed { i, m -> MerchantRow(i + 1, m, total, m.amountMinor.toFloat() / max, Modifier.padding(bottom = 7.dp), compared = list.any { it.changePercent != null }) { onOpen(m) } }
        if (list.any { it.changePercent != null }) Text("Arrows compare with ${period.beforeName().let { if (period.kind == PeriodKind.MONTH) period.previous()?.beforeName() ?: it else it }}.", style = MaterialTheme.typography.bodySmall, color = Ink.muted, modifier = Modifier.padding(start = 4.dp, bottom = 2.dp))
    }
}

/** A ranked shop; the pale colour behind it shows its share against the first one. */
@Composable
fun MerchantRow(rank: Int, m: MerchantTotal, total: Long, fraction: Float, modifier: Modifier = Modifier, compared: Boolean = true, onClick: () -> Unit) {
    val c = CategoryStyle.color(m.categoryId)
    val shape = RoundedCornerShape(18.dp)
    Box(modifier.fillMaxWidth().height(IntrinsicSize.Min).clip(shape).background(Ink.surfaceHigh).clickable(role = Role.Button, onClick = onClick)) {
        Box(Modifier.fillMaxHeight().fillMaxWidth(fraction.coerceIn(0.16f, 1f)).clip(shape).background(Ink.tone(c)))
        Row(Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(34.dp).clip(CircleShape).background(lerp(c, Color.Black, 0.18f)), contentAlignment = Alignment.Center) {
                Text("$rank", style = MaterialTheme.typography.labelLarge, color = Color.White)
            }
            Column(Modifier.weight(1f).padding(horizontal = 10.dp)) {
                Text(m.name, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text("${m.count} ${if (m.count == 1) "spend" else "spends"}, ${percentOf(m.amountMinor, total)}% of total", style = MaterialTheme.typography.bodySmall, color = Ink.muted, maxLines = 1)
            }
            Column(horizontalAlignment = Alignment.End) {
                Text(shownWhole(m.amountMinor), style = MaterialTheme.typography.titleMedium, maxLines = 1)
                val p = m.changePercent
                // With no earlier period to compare with, "new" would be said of every shop.
                if (compared) Text(
                    when { p == null -> "new"; p > 0 -> "▲ $p%"; p < 0 -> "▼ ${-p}%"; else -> "same" }, style = MaterialTheme.typography.labelMedium,
                    color = when { p == null || p == 0 -> Ink.muted; p > 0 -> Ink.red; else -> Ink.violet },
                )
            }
        }
    }
}

/** Colours for things in a list that have no colour of their own. */
internal fun listColor(i: Int): Color = listOf(Ink.amber, Ink.green, Ink.violet, Ink.red)[i % 4]

@Composable
private fun ToPayRings(items: List<ToPay.Item>, onItem: (ToPay.Item) -> Unit, onOpen: () -> Unit) {
    val today = LocalDate.now()
    items.take(4).chunked(2).forEachIndexed { r, row ->
        Row(Modifier.height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            row.forEachIndexed { i, it ->
                val left = ToPay.daysLeft(it, today)
                val c = if (left < 0) Ink.red else listColor(r * 2 + i)
                Panel(Modifier.weight(1f).fillMaxHeight(), onClick = { onItem(it) }, padding = PaddingValues(14.dp)) {
                    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                        Box(Modifier.size(84.dp), contentAlignment = Alignment.Center) {
                            Ring(((30 - left).coerceIn(1, 30)) / 30f, c, Modifier.fillMaxSize(), 9.dp)
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Text("${kotlin.math.abs(left)}", style = MaterialTheme.typography.titleLarge, color = c, fontWeight = FontWeight.Bold)
                                Text(if (left < 0) "days late" else if (left == 1L) "day" else "days", style = MaterialTheme.typography.labelSmall, color = Ink.muted)
                            }
                        }
                        Spacer(Modifier.height(8.dp))
                        Text(it.original.takeIf { !Home.hidden } ?: shownWhole(it.amountMinor), style = MaterialTheme.typography.titleMedium, maxLines = 1)
                        Text(it.name, style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(it.due.format(shortDay) + (it.minimumMinor?.let { m -> " · Minimum ${shownWhole(m)}" } ?: ""), style = MaterialTheme.typography.bodySmall, color = Ink.muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
            if (row.size == 1) Spacer(Modifier.weight(1f))
        }
    }
    val shape = RoundedCornerShape(20.dp)
    Row(Modifier.fillMaxWidth().clip(shape).background(Ink.ink).clickable(role = Role.Button, onClick = onOpen).padding(horizontal = 18.dp, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(if (items.size > 4) "Total to pay, all ${items.size}" else "Total to pay", style = MaterialTheme.typography.titleSmall, color = Ink.onInk, modifier = Modifier.weight(1f))
        Text(shownWhole(ToPay.totalMinor(items)), style = MaterialTheme.typography.titleLarge, color = Ink.onInk)
    }
}

/** One payment without leaving Home: what is due, and Mark paid. */
@Composable
private fun ToPaySheet(item: ToPay.Item, vm: MainViewModel, onOpenCard: (String) -> Unit, onOpenFixed: () -> Unit, onDismiss: () -> Unit) {
    val dues by vm.dues.collectAsStateWithLifecycle()
    val fixed by vm.fixedPayments.collectAsStateWithLifecycle()
    val left = ToPay.daysLeft(item, LocalDate.now())
    val due = dues.firstOrNull { "card:" + it.card.cardKey == item.id }
    val payment = fixed.firstOrNull { "fixed:" + it.id == item.id }
    Sheet(item.name, onDismiss, note = if (due != null) "Card payment" else "Fixed payment") {
        Text(item.original.takeIf { !Home.hidden } ?: shown(item.amountMinor), style = MaterialTheme.typography.displaySmall, maxLines = 1)
        Text(
            when { left < 0 -> "${-left} days late"; left == 0L -> "Due today"; left == 1L -> "Due tomorrow"; else -> "Due in $left days" },
            style = MaterialTheme.typography.titleSmall, color = if (left < 0) Ink.red else Ink.amber,
        )
        Spacer(Modifier.height(10.dp))
        val facts = buildList {
            add("Due date" to item.due.format(longDay))
            due?.let { d ->
                val cur = d.statement.currency
                add("Statement amount" to shown(d.statement.balanceMinor, cur))
                d.statement.minimumDueMinor?.let { add("Minimum" to shown(it, cur)) }
                add("Paid so far" to shown(d.status.paidMinor, cur))
                d.missing?.let { add("Newer statement" to "Not received yet") }
            }
        }
        facts.forEach { (l, v) ->
            Row(Modifier.fillMaxWidth().padding(vertical = 7.dp)) {
                Text(l, style = MaterialTheme.typography.bodyMedium, color = Ink.muted, modifier = Modifier.weight(1f))
                Text(v, style = MaterialTheme.typography.titleSmall)
            }
        }
        Text(
            if (payment != null) "Mark paid also adds this payment to your transactions."
            else "Mark paid only takes it off this list. Nothing is paid from your bank, and no spend is added.",
            style = MaterialTheme.typography.bodySmall, color = Ink.muted, modifier = Modifier.padding(top = 6.dp),
        )
        HeroButton("Mark paid", { if (due != null) vm.markCardPaid(due, true) else if (payment != null) vm.markFixedPaid(payment); onDismiss() }, Modifier.fillMaxWidth().padding(top = 12.dp), enabled = due != null || payment != null)
        SoftButton(if (due != null) "Open card" else "Open fixed payments", { onDismiss(); if (due != null) onOpenCard(due.card.cardKey) else onOpenFixed() }, Modifier.fillMaxWidth().padding(top = 8.dp))
    }
}

/** A ring drawn clockwise from the top. */
@Composable
fun Ring(fraction: Float, color: Color, modifier: Modifier = Modifier, width: androidx.compose.ui.unit.Dp = 10.dp) {
    val f by animateFloatAsState(fraction.coerceIn(0f, 1f), tween(800), label = "ring")
    val track = Ink.surfaceHighest
    Canvas(modifier) {
        val w = width.toPx()
        val o = Offset(w / 2, w / 2)
        val s = Size(size.width - w, size.height - w)
        drawArc(track, 0f, 360f, false, o, s, style = Stroke(w))
        drawArc(color, -90f, 360f * f, false, o, s, style = Stroke(w, cap = StrokeCap.Round))
    }
}

/** Cards laid over each other, the most used one first. */
@Composable
private fun CardStack(o: OverviewState, cards: List<CardEntity>, summaries: List<CardSummary>, onOpen: (String) -> Unit, onTyped: () -> Unit) {
    val list = o.byCard.take(6)
    // Negative spacing: each card covers the bottom of the one before it.
    Column(verticalArrangement = Arrangement.spacedBy((-22).dp)) {
        list.forEachIndexed { i, s ->
            val card = cards.firstOrNull { it.cardKey == s.key }
            val sum = summaries.firstOrNull { it.card.cardKey == s.key }
            val c = listOf(Ink.violet, Ink.green, Ink.amber, Ink.muted, Ink.red)[i % 5]
            val shape = RoundedCornerShape(24.dp)
            // White text needs a deep colour: every theme's accent is darkened towards black here.
            val deep = lerp(c, Color.Black, if (Ink.isLight) 0.12f else 0.55f)
            Row(
                Modifier.fillMaxWidth().height(if (i == list.lastIndex) 76.dp else 92.dp).clip(shape)
                    .background(Brush.linearGradient(listOf(deep, lerp(deep, Color(0xFF141844), 0.75f))))
                    .clickable(role = Role.Button) { if (card != null) onOpen(s.key) else onTyped() }.padding(horizontal = 18.dp, vertical = 14.dp),
            ) {
                Column(Modifier.weight(1f)) {
                    Text(card?.let { CardArts.displayName(it) } ?: "Typed by you", style = MaterialTheme.typography.titleSmall, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    val note = when {
                        card == null -> "Added by hand"
                        sum?.latestBalanceMinor == null -> card.bank
                        card.creditLimitMinor != null -> "${shownWhole(sum.latestBalanceMinor)} available of ${shownWhole(card.creditLimitMinor)}"
                        else -> "${shownWhole(sum.latestBalanceMinor)} ${if (card.cardType == com.uaefinancial.tracker.data.CardTypes.ACCOUNT) "in account" else "available"}"
                    }
                    Text(note, style = MaterialTheme.typography.bodySmall, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Column(horizontalAlignment = Alignment.End) {
                    Text(shownWhole(s.amountMinor), style = MaterialTheme.typography.titleMedium, color = Color.White)
                    Text("${percentOf(s.amountMinor, o.spentMinor)}%", style = MaterialTheme.typography.bodySmall, color = Color.White)
                }
            }
        }
    }
}

/** A monthly payment as a torn ticket: what, and when next. */
@Composable
fun Ticket(r: RecurringPayment, modifier: Modifier = Modifier, title: String = r.merchant, note: String? = null, action: String? = null, onAction: () -> Unit = {}, onClick: (() -> Unit)? = null) {
    val c = CategoryStyle.color(r.categoryId)
    val deep = lerp(c, Color.Black, 0.35f)
    val shape = RoundedCornerShape(24.dp)
    val today = LocalDate.now()
    val left = ChronoUnit.DAYS.between(today, r.nextExpected)
    Row(modifier.fillMaxWidth().height(IntrinsicSize.Min).raised(shape).clip(shape).background(Ink.surface).outlined(shape).clickable(enabled = onClick != null, role = Role.Button) { onClick?.invoke() }) {
        Column(Modifier.weight(1f).fillMaxHeight().background(Brush.linearGradient(listOf(deep, lerp(deep, Color(0xFF141844), 0.7f)))).padding(16.dp)) {
            Text("Every month", style = MaterialTheme.typography.bodySmall, color = Color.White)
            Text(title, style = MaterialTheme.typography.titleMedium, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text("about ${shownWhole(r.averageMinor * 12)} a year", style = MaterialTheme.typography.bodySmall, color = Color.White)
            if (note != null) Text(note, style = MaterialTheme.typography.bodySmall, color = Color.White)
            if (action != null) Text(
                action, style = MaterialTheme.typography.labelLarge, color = Color.White,
                modifier = Modifier.padding(top = 8.dp).clip(RoundedCornerShape(50)).background(Color.White.copy(alpha = 0.2f)).clickable(role = Role.Button, onClick = onAction).padding(horizontal = 12.dp, vertical = 9.dp),
            )
        }
        val hole = Ink.bg
        Canvas(Modifier.width(2.dp).fillMaxHeight()) {
            drawCircle(hole, 9.dp.toPx(), Offset(0f, 0f)); drawCircle(hole, 9.dp.toPx(), Offset(0f, size.height))
            var y = 14.dp.toPx()
            while (y < size.height - 14.dp.toPx()) { drawLine(hole, Offset(0f, y), Offset(0f, y + 4.dp.toPx()), 2.dp.toPx()); y += 9.dp.toPx() }
        }
        Column(Modifier.width(108.dp).fillMaxHeight().padding(10.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
            Text(shownWhole(r.averageMinor), style = MaterialTheme.typography.titleLarge, color = if (Ink.isLight) deep else c, maxLines = 1)
            Text(r.nextExpected.format(shortDay), style = MaterialTheme.typography.labelLarge)
            Text(if (left == 0L) "today" else if (left == 1L) "tomorrow" else "in $left days", style = MaterialTheme.typography.bodySmall, color = Ink.muted)
        }
    }
}

/** Slim bars over the period; tap one to read it, and the line under them to see its spends. */
@Composable
fun TrendBars(o: OverviewState, onOpen: (Period) -> Unit) {
    val points = o.timeline
    var sel by remember(points) { mutableIntStateOf(points.lastIndex) }
    val max = points.maxOf { it.amountMinor }.coerceAtLeast(1)
    Panel(Modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth().height(110.dp), horizontalArrangement = Arrangement.spacedBy(if (points.size > 20) 2.dp else 5.dp), verticalAlignment = Alignment.Bottom) {
            points.forEachIndexed { i, p ->
                Box(Modifier.weight(1f).fillMaxHeight().clickable(onClickLabel = "Read") { sel = i }, contentAlignment = Alignment.BottomCenter) {
                    Box(
                        Modifier.fillMaxWidth(0.72f).fillMaxHeight((p.amountMinor.toFloat() / max).coerceIn(0.03f, 1f)).clip(RoundedCornerShape(50))
                            .background(if (i == sel) Ink.green else Ink.green.copy(alpha = 0.38f)),
                    )
                }
            }
        }
        Row(Modifier.fillMaxWidth().padding(top = 6.dp)) {
            Text(points.first().start.format(shortDay), style = MaterialTheme.typography.labelSmall, color = Ink.muted, modifier = Modifier.weight(1f))
            Text(points.last().start.format(shortDay), style = MaterialTheme.typography.labelSmall, color = Ink.muted)
        }
        points.getOrNull(sel)?.let { p ->
            val label = when (o.bucket) {
                com.uaefinancial.tracker.core.Bucket.DAY -> p.start.format(shortDay)
                com.uaefinancial.tracker.core.Bucket.WEEK -> "Week from ${p.start.format(shortDay)}"
                com.uaefinancial.tracker.core.Bucket.MONTH -> p.start.format(monthFmt)
            }
            val end = when (o.bucket) {
                com.uaefinancial.tracker.core.Bucket.DAY -> p.start
                com.uaefinancial.tracker.core.Bucket.WEEK -> p.start.plusDays(6)
                com.uaefinancial.tracker.core.Bucket.MONTH -> p.start.withDayOfMonth(p.start.lengthOfMonth())
            }.let { e -> o.period.end?.takeIf { it.isBefore(e) } ?: e }
            Row(
                Modifier.padding(top = 6.dp).fillMaxWidth().heightIn(min = 44.dp).clip(RoundedCornerShape(14.dp)).clickable(role = Role.Button) { onOpen(Period.custom(p.start, end)) },
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("$label: ${shown(p.amountMinor)}", style = MaterialTheme.typography.labelLarge, color = Ink.muted, modifier = Modifier.weight(1f))
                Text("See spends", style = MaterialTheme.typography.labelLarge, color = Ink.green)
                Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, Modifier.size(18.dp), tint = Ink.green)
            }
        }
    }
}

internal fun jarColor(b: BudgetStatus): Color = if (b.percent >= 100) Ink.red else CategoryStyle.color(b.categoryId)

@Composable
fun BudgetJars(list: List<BudgetStatus>, names: Map<Long, String>, onOpen: () -> Unit) {
    Panel(Modifier.fillMaxWidth(), onClick = onOpen) {
        if (list.isEmpty()) {
            Text("Set a monthly limit", style = MaterialTheme.typography.titleSmall)
            Text("Pick a category and an amount. Fils warns you at 80% and 100%.", style = MaterialTheme.typography.bodySmall, color = Ink.muted)
            return@Panel
        }
        Text("${LocalDate.now().format(DateTimeFormatter.ofPattern("MMMM", Locale.ENGLISH))}, all cards", style = MaterialTheme.typography.bodySmall, color = Ink.muted)
        list.chunked(3).forEach { row ->
            Row(Modifier.fillMaxWidth().padding(top = 10.dp)) {
                row.forEach { b ->
                    Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                        Jar(b, Modifier.size(74.dp, 86.dp))
                        Text(names[b.categoryId] ?: "Category", style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 4.dp))
                        Text(
                            if (b.remainingMinor >= 0) "${shownWhole(b.remainingMinor)} left" else "${shownWhole(-b.remainingMinor)} over",
                            style = MaterialTheme.typography.bodySmall, color = if (b.remainingMinor < 0) Ink.red else Ink.muted, maxLines = 1,
                        )
                    }
                }
                repeat(3 - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

@Composable
private fun Jar(b: BudgetStatus, modifier: Modifier) {
    val f by animateFloatAsState((b.percent / 100f).coerceIn(0.03f, 1f), tween(700), label = "jar")
    val shape = RoundedCornerShape(topStart = 12.dp, topEnd = 12.dp, bottomStart = 24.dp, bottomEnd = 24.dp)
    Box(modifier.clip(shape).background(Ink.surface).border(3.dp, Ink.border, shape), contentAlignment = Alignment.Center) {
        Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().fillMaxHeight(f).background(jarColor(b).copy(alpha = 0.62f)))
        Text("${b.percent}%", style = MaterialTheme.typography.titleMedium)
    }
}

@Composable
private fun LatestList(list: List<InsightTxn>, onOpen: (Long) -> Unit) {
    Panel(Modifier.fillMaxWidth()) {
        list.groupBy { it.date }.forEach { (day, l) ->
            Text(day.format(shortDay), style = MaterialTheme.typography.bodySmall, color = Ink.muted, modifier = Modifier.padding(top = 6.dp, bottom = 2.dp))
            l.forEach { t ->
                Row(Modifier.fillMaxWidth().clickable(role = Role.Button) { onOpen(t.id) }.padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(11.dp).clip(RoundedCornerShape(3.dp)).background(CategoryStyle.color(t.categoryId)))
                    Text(t.merchant, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f).padding(horizontal = 10.dp), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text((if (t.type == TxnType.REFUND) "+" else "") + (t.amountAedMinor?.let { shownWhole(it) } ?: shown(t.amountMinor, t.currency)), style = MaterialTheme.typography.titleSmall)
                }
            }
        }
    }
}

@Composable
private fun GoalBars(goals: List<GoalEntity>, onOpen: () -> Unit) {
    Panel(Modifier.fillMaxWidth(), onClick = onOpen) {
        goals.forEachIndexed { i, g ->
            Row(Modifier.padding(top = if (i == 0) 0.dp else 14.dp)) {
                Text(g.name, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text("${shownWhole(g.savedMinor)} of ${shownWhole(g.targetMinor)}", style = MaterialTheme.typography.bodyMedium)
            }
            Meter(if (g.targetMinor > 0) g.savedMinor.toFloat() / g.targetMinor else 0f, Modifier.padding(top = 8.dp))
        }
    }
}

/** Foreign spends as passport stamps. */
@Composable
fun Stamps(list: List<CurrencyTotal>, onOpen: (String) -> Unit) {
    list.take(6).chunked(2).forEachIndexed { r, row ->
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
            row.forEachIndexed { i, t ->
                val c = listColor(r * 2 + i + 1)
                Box(
                    Modifier.size(118.dp).rotate(if (i == 0) -7f else 6f).clip(CircleShape).clickable(role = Role.Button) { onOpen(t.currency) }.border(2.dp, c, CircleShape).padding(5.dp).border(1.dp, c, CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text("${t.currency} ${shownWhole(t.originalMinor)}", style = MaterialTheme.typography.titleSmall, color = c, maxLines = 1)
                        Text("≈ ${Home.code} ${shownWhole(t.aedMinor)}", style = MaterialTheme.typography.labelMedium, color = c, maxLines = 1)
                    }
                }
            }
        }
    }
}

// ================================================================ arrange

/** Tick the sections you want and move them; saved at once. */
@Composable
private fun ArrangeHomeSheet(current: List<HomeSection>, onChange: (List<HomeSection>) -> Unit, onDismiss: () -> Unit) {
    Sheet("Arrange Home", onDismiss, note = "Tick what you want to see, and move it up or down.") {
        val off = HomeSection.entries.filter { it !in current }
        current.forEachIndexed { i, s ->
            Row(Modifier.fillMaxWidth().heightIn(min = 52.dp), verticalAlignment = Alignment.CenterVertically) {
                Checkbox(true, { onChange(current - s) })
                Text(s.label, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                fun move(to: Int) = onChange(current.toMutableList().apply { removeAt(i); add(to, s) })
                if (s != HomeSection.HERO) {
                    IconButton({ move(i - 1) }, enabled = i > 0 && current[i - 1] != HomeSection.HERO) { Icon(Icons.Rounded.KeyboardArrowUp, "Move ${s.label} up") }
                    IconButton({ move(i + 1) }, enabled = i < current.lastIndex) { Icon(Icons.Rounded.KeyboardArrowDown, "Move ${s.label} down") }
                }
            }
        }
        off.forEach { s ->
            Row(Modifier.fillMaxWidth().heightIn(min = 52.dp), verticalAlignment = Alignment.CenterVertically) {
                Checkbox(false, { onChange(if (s == HomeSection.HERO) listOf(s) + current else current + s) })
                Text(s.label, style = MaterialTheme.typography.titleSmall, color = Ink.muted)
            }
        }
        SoftButton("Show everything again", { onChange(HomeSection.entries) }, Modifier.fillMaxWidth().padding(top = 8.dp))
        HeroButton("Done", onDismiss, Modifier.fillMaxWidth().padding(top = 8.dp))
    }
}
