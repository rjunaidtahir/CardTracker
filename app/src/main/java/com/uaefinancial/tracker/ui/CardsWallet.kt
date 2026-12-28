package com.uaefinancial.tracker.ui

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.input.pointer.util.addPointerInputChange
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ReceiptLong
import androidx.compose.material.icons.outlined.BarChart
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material.icons.outlined.CreditCard
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material.icons.outlined.Palette
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.uaefinancial.tracker.core.BillingDays
import com.uaefinancial.tracker.core.CardDeck
import com.uaefinancial.tracker.core.DueState
import com.uaefinancial.tracker.core.DueWord
import com.uaefinancial.tracker.core.ListFilter
import com.uaefinancial.tracker.core.PaidMarks
import com.uaefinancial.tracker.core.Utilisation
import com.uaefinancial.tracker.data.CardDue
import com.uaefinancial.tracker.data.CardTypes
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

private val monthName = DateTimeFormatter.ofPattern("MMM", Locale.ENGLISH)

/** 3.0 Cards: a stack of cards to flick through up and down, the due dates, and the cards side by side. */
@Composable
fun CardsWalletScreen(
    vm: MainViewModel,
    /** Opens a card on one of its pages: 0 Now, 1 Statements, 2 Profile, 3 Look, 4 Manage. */
    onOpenCard: (String, Int) -> Unit,
    onShowSpends: (String) -> Unit,
    onOpenList: (change: () -> Unit) -> Unit,
    onImportStatement: () -> Unit,
    onAddCard: () -> Unit,
) {
    val summaries by vm.cardSummaries.collectAsStateWithLifecycle()
    val period by vm.period.collectAsStateWithLifecycle()
    val marks by vm.paidMarks.collectAsStateWithLifecycle()
    var tab by rememberSaveable { mutableIntStateOf(0) }
    LaunchedEffect(Unit) { if (vm.showDueDates) { vm.showDueDates = false; tab = 1 } }
    LaunchedEffect(tab, summaries.isEmpty()) { if (tab == 1 && summaries.isNotEmpty()) vm.didFirstStep(com.uaefinancial.tracker.core.FirstStep.DUE) }
    var arranging by rememberSaveable { mutableStateOf(false) }
    var all by rememberSaveable { mutableStateOf(false) }
    var pickingPeriod by remember { mutableStateOf(false) }
    if (pickingPeriod) PeriodSheet(period, vm) { pickingPeriod = false }

    // The stack holds the cards you count; "See all cards" has every one.
    val wallet = summaries.filter { it.card.countInSpending }
    var front by rememberSaveable { mutableStateOf<String?>(null) }
    // Counts how often the stack was opened, so that the cards drop out of it each time and not while scrolling.
    var opened by rememberSaveable { mutableIntStateOf(0) }
    BackHandler(all && tab == 0 && !arranging) { all = false }

    val scroll = androidx.compose.foundation.lazy.rememberLazyListState()
    LazyColumn(Modifier.fillMaxSize().coverStatusBar(scroll), state = scroll, contentPadding = PaddingValues(bottom = 28.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item(key = "top") {
            HeaderWash {
                TitleRow("Cards") {
                    if (tab != 1) FilterPill(period.pillName(), { pickingPeriod = true }, Modifier.widthIn(max = 150.dp).align(Alignment.CenterVertically), active = period.isOther())
                    RoundButton(Icons.Rounded.Add, "Add a card or account", onAddCard)
                    RoundButton(Icons.Outlined.Tune, if (arranging) "Done arranging" else "Arrange cards", { arranging = !arranging }, on = arranging)
                }
            }
        }
        if (summaries.isEmpty()) {
            item(key = "empty") {
                EmptyNote("No cards yet", "Your cards and bank accounts appear here after their first bank SMS is read. You can also add one yourself.", Modifier.padding(horizontal = Gutter), "Add a card or account", onAddCard)
            }
            return@LazyColumn
        }
        if (arranging) {
            item(key = "arrange") {
                Column(Modifier.padding(horizontal = Gutter), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Drag a handle to move a card. Switch a card off to leave it out of totals and charts.", style = MaterialTheme.typography.bodyMedium, color = Ink.muted)
                    ArrangeCards(summaries.map { it.card }, vm::setCardOrder) { key, on -> vm.setCardCounted(key, on) }
                    HeroButton("Done", { arranging = false }, Modifier.fillMaxWidth())
                }
            }
            return@LazyColumn
        }
        if (tab != 1 && period.isOther()) item(key = "period-note") { PeriodNote(period, vm) }
        item(key = "tabs") {
            LineTabs(
                listOf("Wallet" to Icons.Outlined.CreditCard, "Due dates" to Icons.Outlined.CalendarMonth, "Compare" to Icons.Outlined.BarChart), tab, { tab = it },
                Modifier.padding(horizontal = Gutter),
            )
        }
        when (tab) {
            0 -> if (all) allCards(summaries, period.pillName(), marks, opened, { all = false }, { onOpenCard(it, 0) }) { key, on -> vm.setCardCounted(key, on) }
            else if (wallet.isEmpty()) item(key = "none") {
                EmptyNote("No cards are included", "Cards you leave out of totals are in the full list. Switch one on there to see it here.", Modifier.padding(horizontal = Gutter), "See all cards") { opened++; all = true }
            }
            else item(key = "wallet") { Wallet(vm, wallet, summaries.size - wallet.size, front, { front = it }, period.pillName(), { opened++; all = true }, onOpenCard, onShowSpends, onOpenList) }
            1 -> item(key = "due") { DueDates(vm, summaries) { onOpenCard(it, 0) } }
            else -> item(key = "compare") { Compare(vm, summaries) { onOpenCard(it, 0) } }
        }
        item(key = "pdf") { SoftButton("Check a statement PDF from any bank", onImportStatement, Modifier.fillMaxWidth().padding(horizontal = Gutter), icon = Icons.Outlined.Description) }
    }
}

// ================================================================ wallet

private fun LazyListScope.allCards(cards: List<CardSummary>, period: String, marks: Set<String>, opened: Int, onStack: () -> Unit, onOpen: (String) -> Unit, onToggle: (String, Boolean) -> Unit) {
    item(key = "stack") { SoftButton("Stack the cards", onStack, Modifier.fillMaxWidth().padding(horizontal = Gutter)) }
    val groups = listOf(
        "Credit and debit cards" to cards.filter { it.card.countInSpending && it.card.cardType != CardTypes.ACCOUNT },
        "Accounts" to cards.filter { it.card.countInSpending && it.card.cardType == CardTypes.ACCOUNT },
        "Not in totals" to cards.filter { !it.card.countInSpending },
    )
    var before = 0
    groups.filter { it.second.isNotEmpty() }.forEach { (name, list) ->
        val first = before
        before += list.size
        item(key = "group-$name") { SectionTitle(name, Modifier.padding(horizontal = Gutter)) }
        itemsIndexed(list, key = { _, s -> s.card.cardKey }) { i, s ->
            Box(Modifier.padding(horizontal = Gutter).dropIn(first + i, opened)) { CardTile(s, period, onClick = { onOpen(s.card.cardKey) }, onToggle = { onToggle(s.card.cardKey, it) }, markedPaid = s.due != null && PaidMarks.has(marks, s.card.cardKey, s.due.statement.dueDateEpochDay)) }
        }
    }
}

@Composable
private fun Wallet(
    vm: MainViewModel, cards: List<CardSummary>, /** Cards not in the stack. */ leftOut: Int, front: String?, onFront: (String) -> Unit, period: String, onAll: () -> Unit, onOpen: (String, Int) -> Unit, onSpends: (String) -> Unit, onOpenList: (change: () -> Unit) -> Unit,
) {
    val marks by vm.paidMarks.collectAsStateWithLifecycle()
    val at = CardDeck.front(cards.map { it.card.cardKey }, front)
    // Raised by "Next card"; the stack answers it.
    val next = remember { mutableIntStateOf(0) }
    val s = cards[at]
    val c = s.card
    var turned by remember(c.cardKey) { mutableStateOf(false) }
    val story by remember(c.cardKey) { vm.cardStory(c.cardKey) }.collectAsStateWithLifecycle(MainViewModel.CardStory())
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Deck(cards, at, next, onFront) { card, isFront ->
            val key = card.card.cardKey
            WalletCard(
                card, turned && isFront, period, card.due != null && PaidMarks.has(marks, key, card.due.statement.dueDateEpochDay),
                onToggle = { on ->
                    // Left out, it goes from the stack: the next one takes its place.
                    if (!on) CardDeck.after(cards.map { it.card.cardKey }, key)?.let(onFront)
                    vm.setCardCounted(key, on)
                },
                taps = CardTaps(
                    spent = { onOpenList { vm.showCardSpends(key) } }, all = { onSpends(key) },
                    since = { start -> onOpenList { vm.showSinceStatement(key, start) } }, statement = { onOpen(key, 0) },
                ),
            ) { if (isFront) turned = !turned else onFront(key) }
        }
        Column(Modifier.padding(horizontal = Gutter), verticalArrangement = Arrangement.spacedBy(12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            if (cards.size > 1) PageDots(cards.size, at)
            val due = s.due
            val markedPaid = due != null && PaidMarks.has(marks, c.cardKey, due.statement.dueDateEpochDay)
            val open = due != null && DueWord.of(due.status, markedPaid) == DueWord.OPEN
            Row(Modifier.fillMaxWidth()) {
                if (due != null && (open || (markedPaid && due.missing == null))) RoundAction(Icons.Rounded.Check, if (markedPaid) "Undo paid" else "Mark paid", markedPaid, Modifier.weight(1f)) { vm.markCardPaid(due, !markedPaid) }
                if (c.cardType == CardTypes.CREDIT) RoundAction(Icons.Outlined.Notifications, if (c.remindersEnabled) "Reminder on" else "Remind me", c.remindersEnabled, Modifier.weight(1f)) { vm.setCardReminder(c, !c.remindersEnabled) }
                RoundAction(Icons.AutoMirrored.Outlined.ReceiptLong, "Spends", false, Modifier.weight(1f)) { onSpends(c.cardKey) }
                RoundAction(Icons.Outlined.Palette, "Look", false, Modifier.weight(1f)) { onOpen(c.cardKey, 3) }
                RoundAction(Icons.Outlined.CreditCard, "Details", false, Modifier.weight(1f)) { onOpen(c.cardKey, 0) }
            }
            if (cards.size + leftOut > 1) Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (cards.size > 1) SoftButton("Next card", { next.intValue++ }, Modifier.weight(1f))
                SoftButton("See all cards", onAll, Modifier.weight(1f))
            }
            Text(
                (if (cards.size > 1) "Swipe up or down to change card. Tap it to turn it over." else "Tap the card to turn it over.") +
                    (if (leftOut == 0) "" else if (leftOut == 1) "\n1 card you left out is in See all cards." else "\n$leftOut cards you left out are in See all cards."),
                style = MaterialTheme.typography.bodySmall, color = Ink.muted, textAlign = TextAlign.Center,
            )
            if (c.cardType == CardTypes.CREDIT && c.creditLimitMinor == null) Panel(Modifier.fillMaxWidth(), onClick = { onOpen(c.cardKey, 2) }) {
                Text("Add the credit limit", style = MaterialTheme.typography.titleSmall)
                Text("Then you'll see how much of it is used.", style = MaterialTheme.typography.bodySmall, color = Ink.muted)
            }
            if (story.months.any { it.amountMinor > 0 }) Panel(Modifier.fillMaxWidth()) {
                Text("Last 6 months", style = MaterialTheme.typography.titleMedium)
                val max = story.months.maxOf { it.amountMinor }.coerceAtLeast(1)
                Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.Bottom) {
                    story.months.forEach { m ->
                        Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(if (Home.hidden) "" else fmtCompact(m.amountMinor), style = MaterialTheme.typography.labelSmall.copy(letterSpacing = androidx.compose.ui.unit.TextUnit.Unspecified), color = Ink.muted, maxLines = 1, softWrap = false)
                            Box(Modifier.padding(vertical = 4.dp).fillMaxWidth().height((4 + 76 * (m.amountMinor.coerceAtLeast(0L).toFloat() / max)).dp).clip(RoundedCornerShape(10.dp)).background(Ink.hero))
                            Text(m.month.format(monthName), style = MaterialTheme.typography.labelMedium, color = Ink.muted)
                        }
                    }
                }
            }
            if (story.shops.isNotEmpty()) Panel(Modifier.fillMaxWidth()) {
                Text("Where this card goes", style = MaterialTheme.typography.titleMedium)
                story.shops.forEachIndexed { i, m ->
                    Row(
                        Modifier.fillMaxWidth().padding(top = 6.dp).clip(RoundedCornerShape(12.dp))
                            .clickable(role = Role.Button) { onOpenList { vm.showOnlyCard(c.cardKey); vm.listFilter.value = ListFilter.Shop(m.key, m.name) } }.padding(vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(Modifier.size(34.dp).clip(CircleShape).background(Ink.tone(CategoryStyle.color(m.categoryId))), contentAlignment = Alignment.Center) { Text("${i + 1}", style = MaterialTheme.typography.labelLarge) }
                        Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                            Text(m.name, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text("${m.count} ${if (m.count == 1) "spend" else "spends"}", style = MaterialTheme.typography.bodySmall, color = Ink.muted)
                        }
                        Text(shownWhole(m.amountMinor), style = MaterialTheme.typography.titleMedium)
                    }
                }
            }
        }
    }
}

private fun dueIn(days: Long) = when { days < 0 -> "${-days} days late"; days == 0L -> "today"; days == 1L -> "tomorrow"; else -> "in $days days" }

@Composable
private fun RoundAction(icon: ImageVector, label: String, on: Boolean, modifier: Modifier, onClick: () -> Unit) {
    Column(modifier.clip(RoundedCornerShape(18.dp)).clickable(role = Role.Button, onClick = onClick).semantics { selected = on }.padding(vertical = 6.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.size(50.dp).raised(CircleShape, 6.dp).clip(CircleShape).then(if (on) Modifier.background(Ink.hero) else Modifier.background(Ink.surface)).outlined(CircleShape), contentAlignment = Alignment.Center) {
            Icon(icon, null, Modifier.size(22.dp), tint = if (on) Ink.onAccent else Ink.text)
        }
        Text(label, style = MaterialTheme.typography.labelMedium, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 6.dp), maxLines = 2)
    }
}

/** The cards as one stack. Up sends the front card to the back, down brings the last one back to the front, a tap turns the card over. */
@Composable
internal fun Deck(
    cards: List<CardSummary>, at: Int, next: androidx.compose.runtime.IntState, onFront: (String) -> Unit, card: @Composable (CardSummary, Boolean) -> Unit,
) {
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current.density
    // How far the finger went, kept as it moves: letting go must never act on an older value.
    var pull by remember { mutableFloatStateOf(0f) }
    var settling by remember { mutableStateOf<Job?>(null) }
    var leaving by remember { mutableStateOf(false) }
    val n = cards.size
    val tall = cardHeight()
    val away = -(tall.value + 20) * density
    fun goOn() {
        if (n < 2 || leaving) return
        leaving = true
        settling?.cancel()
        scope.launch {
            try {
                animate(pull, away, animationSpec = tween(220, easing = FastOutSlowInEasing)) { v, _ -> pull = v }
                onFront(cards[(at + 1) % n].card.cardKey)
            } finally { pull = 0f; leaving = false }
        }
    }
    /** The card before comes back down onto the stack. */
    fun goBack() {
        if (n < 2 || leaving) return
        leaving = true
        settling?.cancel()
        scope.launch {
            try {
                onFront(cards[(at - 1 + n) % n].card.cardKey)
                pull = away
                animate(away, 0f, animationSpec = tween(260, easing = FastOutSlowInEasing)) { v, _ -> pull = v }
            } finally { pull = 0f; leaving = false }
        }
    }
    // Only a press after this stack was drawn counts, not one from before you left the page.
    val seen = remember { next.intValue }
    LaunchedEffect(next.intValue) { if (next.intValue != seen) goOn() }
    val lip = if (n > 1) LIP * minOf(n - 1, 2) else 0
    val slop = androidx.compose.ui.platform.LocalViewConfiguration.current.touchSlop
    val letGo by androidx.compose.runtime.rememberUpdatedState { speed: Float ->
        when (CardDeck.move(pull / density, speed / density, n)) {
            CardDeck.Move.NEXT -> goOn()
            CardDeck.Move.PREVIOUS -> goBack()
            CardDeck.Move.STAY -> settling = scope.launch { animate(pull, 0f, animationSpec = tween(200)) { v, _ -> pull = v } }
        }
    }
    Box(
        Modifier.padding(horizontal = Gutter).fillMaxWidth().height(tall + lip.dp).pointerInput(Unit) {
            // Goes by where the finger is, also in the event that lifts it: on a busy phone that one can hold most of the swipe, and draggable() leaves it out.
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                if (leaving) return@awaitEachGesture
                val tracker = VelocityTracker().apply { addPointerInputChange(down) }
                var dragging = false
                var speed = 0f
                try {
                    while (true) {
                        val c = awaitPointerEvent(PointerEventPass.Initial).changes.firstOrNull { it.id == down.id } ?: break
                        tracker.addPointerInputChange(c)
                        val moved = c.position - down.position
                        if (!dragging) {
                            if (kotlin.math.abs(moved.x) > slop && kotlin.math.abs(moved.x) > kotlin.math.abs(moved.y)) break
                            if (kotlin.math.abs(moved.y) > slop) { dragging = true; settling?.cancel() }
                        }
                        if (dragging) { pull = moved.y - slop * kotlin.math.sign(moved.y); c.consume() }
                        if (!c.pressed) { speed = tracker.calculateVelocity().y; break }
                    }
                } finally { if (dragging) letGo(speed) }
            }
        },
    ) {
        cards.forEachIndexed { i, s ->
            val depth = CardDeck.depth(i, at, n)
            if (CardDeck.drawn(depth, n)) key(s.card.cardKey) {
                val d by animateFloatAsState(depth.coerceAtMost(3).toFloat(), tween(320, easing = FastOutSlowInEasing), label = "depth")
                val isFront = depth == 0
                Box(
                    Modifier.zIndex((n - depth).toFloat()).padding(top = lip.dp).graphicsLayer {
                        // Down is heavier: it is the card before that comes, this one only gives a little.
                        val p = if (!isFront) 0f else if (pull > 0f || n < 2) pull * 0.4f else pull
                        val step = d.coerceAtMost(2f)
                        transformOrigin = TransformOrigin(0.5f, 0f)
                        scaleX = 1f - 0.06f * step; scaleY = scaleX
                        translationY = p - LIP * density * step
                        alpha = if (p < 0f) (1f - p / away).coerceIn(0f, 1f) else (3f - d).coerceIn(0f, 1f)
                    }.then(if (isFront) Modifier else Modifier.clearAndSetSemantics { }),
                ) { card(s, isFront) }
            }
        }
    }
}

/** How much of each card behind shows above the one in front, in dp. */
private const val LIP = 14

/** The cards come down out of the stack, one after the other, each time it is [opened]. */
@Composable
private fun Modifier.dropIn(index: Int, opened: Int): Modifier {
    var done by rememberSaveable(opened) { mutableStateOf(false) }
    val at = remember(opened) { Animatable(if (done) 1f else 0f) }
    LaunchedEffect(opened) {
        if (!done) { done = true; at.animateTo(1f, tween(420, delayMillis = 60 * index.coerceAtMost(5), easing = FastOutSlowInEasing)) }
    }
    return graphicsLayer {
        alpha = at.value
        translationY = -(1f - at.value) * 110.dp.toPx() * (index + 1).coerceAtMost(4)
    }
}

/** A card left out of totals loses its colour. */
internal fun Modifier.greyed(on: Boolean): Modifier = if (!on) this else drawWithContent {
    drawIntoCanvas { canvas ->
        canvas.saveLayer(Rect(Offset.Zero, size), Paint().apply { colorFilter = ColorFilter.colorMatrix(ColorMatrix().apply { setToSaturation(0.1f) }) })
        drawContent()
        canvas.restore()
    }
}

/** One card in its own look; [turned] shows the back with its limit and days. */
@Composable
private fun WalletCard(s: CardSummary, turned: Boolean, period: String, markedPaid: Boolean, onToggle: (Boolean) -> Unit, taps: CardTaps, onClick: () -> Unit) {
    val c = s.card
    val art = CardArts.forCard(c)
    val image = rememberCardImage(c)
    val fg = if (image != null) Color.White else art.content
    val soft = if (image != null) Color.White.copy(alpha = 0.9f) else art.contentMuted
    val angle by animateFloatAsState(if (turned) 180f else 0f, tween(450), label = "turn")
    val shape = RoundedCornerShape(22.dp)
    Box(
        Modifier.fillMaxWidth().height(cardHeight()).graphicsLayer { rotationX = angle; cameraDistance = 14f * density }.raised(shape, 14.dp).clip(shape).greyed(!c.countInSpending)
            .clickable(role = Role.Button, onClickLabel = if (turned) "Turn back" else "Turn over", onClick = onClick),
    ) {
        CardBackground(c, art, image)
        if (angle <= 90f) {
            CardFace(s, period, art, image != null, onToggle, taps, markedPaid, showStatement = true)
        } else Column(Modifier.fillMaxSize().graphicsLayer { rotationX = 180f }) {
            Box(Modifier.padding(top = 22.dp).fillMaxWidth().height(38.dp).background(Color.Black.copy(alpha = 0.72f)))
            Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                val facts = if (c.cardType == CardTypes.ACCOUNT) listOf("Money in" to shownWhole(s.monthInMinor), "Money out" to shownWhole(s.monthOutMinor), "Type" to "Account")
                else listOf(
                    "Limit" to (c.creditLimitMinor?.let { shownWhole(it) } ?: "Not set"), "Statement day" to (c.statementDay?.toString() ?: "Not set"),
                    "Due day" to ((c.dueDay ?: s.due?.let { LocalDate.ofEpochDay(it.statement.dueDateEpochDay).dayOfMonth })?.toString() ?: "Not set"),
                )
                facts.forEach { (l, v) ->
                    Row { Text(l, style = MaterialTheme.typography.bodyLarge, color = soft, modifier = Modifier.weight(1f)); Text(v, style = MaterialTheme.typography.titleMedium, color = fg) }
                }
            }
        }
        CardEdge(shape)
    }
}

// ================================================================ due dates

@Composable
private fun DueDates(vm: MainViewModel, cards: List<CardSummary>, onOpen: (String) -> Unit) {
    val marks by vm.paidMarks.collectAsStateWithLifecycle()
    val toPay by vm.toPay.collectAsStateWithLifecycle()
    val today = LocalDate.now()
    val dues: List<CardDue> = cards.filter { it.card.countInSpending }.mapNotNull { it.due }.filter { !it.status.isStale }.sortedBy { it.statement.dueDateEpochDay }
    val cardsToPay = toPay.filter { it.id.startsWith("card:") }
    Column(Modifier.padding(horizontal = Gutter), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        HeroPanel("To pay on your cards", "${Home.code} ${shownWhole(cardsToPay.sumOf { it.amountMinor })}", if (cardsToPay.isEmpty()) "Nothing waiting." else "${cardsToPay.size} ${if (cardsToPay.size == 1) "statement" else "statements"} open")
        if (dues.isEmpty()) EmptyNote("No due dates yet", "They show here when your bank sends a statement SMS, or when you check a statement PDF.")
        dues.forEach { d ->
            val marked = PaidMarks.has(marks, d.card.cardKey, d.statement.dueDateEpochDay)
            val settled = d.status.state == DueState.PAID || d.status.state == DueState.NOTHING_DUE
            val date = LocalDate.ofEpochDay(d.statement.dueDateEpochDay)
            Panel(Modifier.fillMaxWidth(), onClick = { onOpen(d.card.cardKey) }, padding = PaddingValues(12.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    DateBlock("${date.dayOfMonth}", date.format(monthName), dark = false)
                    Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                        Text(CardArts.displayName(d.card), style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(shown(if (settled) d.statement.balanceMinor else d.status.remainingMinor, d.statement.currency), style = MaterialTheme.typography.titleMedium)
                        Text(
                            if (d.missing != null && (marked || settled)) "Paid. ${missingText(d.missing)}"
                            else if (marked) "Marked paid" else dueStateText(d) + if (!settled) d.statement.minimumDueMinor?.let { ", minimum ${shownAmount(it, d.statement.currency)}" } ?: "" else "",
                            style = MaterialTheme.typography.bodySmall, color = if (!marked && d.status.daysLeft < 0 && !settled) Ink.red else Ink.muted,
                        )
                    }
                    if (!settled && (d.missing == null || !marked)) SoftButton(if (marked) "Undo" else "Mark paid", { vm.markCardPaid(d, !marked) })
                }
            }
        }
        // The card that leaves the longest time to pay for something bought today.
        val best = cards.filter { it.card.countInSpending && it.card.cardType == CardTypes.CREDIT }
            .mapNotNull { s -> BillingDays.toPay(s.card.statementDay, s.card.dueDay, today)?.let { s to it } }.sortedByDescending { it.second }
        if (best.size > 1) best.first().let { (s, days) ->
            Panel(Modifier.fillMaxWidth()) {
                Text("Longest time to pay", style = MaterialTheme.typography.bodySmall, color = Ink.muted)
                Row(Modifier.padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    CardThumb(s.card, 72.dp, 46.dp)
                    Column(Modifier.padding(start = 12.dp)) {
                        Text("$days days", style = MaterialTheme.typography.titleLarge)
                        Text("to pay for something bought today on ${CardArts.displayName(s.card)}.", style = MaterialTheme.typography.bodyMedium)
                    }
                }
                val next = best[1]
                Text(
                    "${CardArts.displayName(next.first.card)} would give you ${next.second}. Based on the statement and due days you set, if you pay each statement in full.",
                    style = MaterialTheme.typography.bodySmall, color = Ink.muted, modifier = Modifier.padding(top = 8.dp),
                )
            }
        }
    }
}

// ================================================================ compare

@Composable
private fun Compare(vm: MainViewModel, cards: List<CardSummary>, onOpen: (String) -> Unit) {
    val o by vm.overview.collectAsStateWithLifecycle()
    val picked by vm.cardFilter.collectAsStateWithLifecycle()
    Column(Modifier.padding(horizontal = Gutter), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        val counted = cards.filter { it.card.countInSpending && it.monthSpendAedMinor != 0L }
        // Home's own total is only the same figure while no card is ticked there.
        val same = picked.isEmpty()
        if (counted.isNotEmpty()) ThisPeriodPanel(counted, o.period, o.spentMinor.takeIf { same }, o.txnCount.takeIf { same }, onOpen)
        else EmptyNote("Nothing spent in this period", "Choose another period above.")
        val unbilled = cards.filter { it.sinceStatementStart != null && it.card.countInSpending }
        if (unbilled.isNotEmpty()) SinceStatementPanel(unbilled, onOpen)
        val withLimit = cards.filter { it.card.cardType == CardTypes.CREDIT && it.card.creditLimitMinor != null && it.latestBalanceMinor != null }
        if (withLimit.isNotEmpty()) BalancesPanel(withLimit)
        else if (cards.any { it.card.cardType == CardTypes.CREDIT }) Text("Tip: open a credit card and enter its limit under Profile to compare how much of each is used.", style = MaterialTheme.typography.bodySmall, color = Ink.muted)
        Spacer(Modifier.width(1.dp))
    }
}
