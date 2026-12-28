package com.uaefinancial.tracker.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.animateRectAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.uaefinancial.tracker.core.DueState
import com.uaefinancial.tracker.core.Period
import com.uaefinancial.tracker.core.StatementStatus
import com.uaefinancial.tracker.core.Tour
import com.uaefinancial.tracker.core.TourStep
import com.uaefinancial.tracker.data.CardDue
import com.uaefinancial.tracker.data.CardEntity
import com.uaefinancial.tracker.data.CardTypes
import com.uaefinancial.tracker.data.StatementEntity
import com.uaefinancial.tracker.parser.CategoryRules
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.util.Locale

private val tourNames = mapOf(CategoryRules.GROCERIES to "Groceries", CategoryRules.DINING to "Dining", CategoryRules.TRANSPORT to "Transport")
private val monthName = DateTimeFormatter.ofPattern("MMMM", Locale.ENGLISH)

/** The real parts of Home and Cards with made-up figures; only the part it points at can be tapped. Nothing here touches your data. */
@Composable
fun TourScreen(onDone: () -> Unit) {
    // Made-up amounts are shown even when your own are hidden.
    val hidden = rememberSaveable { Home.hidden }
    DisposableEffect(Unit) { Home.hidden = false; onDispose { Home.hidden = hidden } }
    val finish = { Home.hidden = hidden; onDone() }

    var n by rememberSaveable { mutableIntStateOf(0) }
    /** The tile you opened. */
    var opened by rememberSaveable { mutableStateOf<Long?>(null) }
    val s = Tour.at(n)
    val step = s.step
    /** Moves on from [from] only, so a second quick tap does nothing. */
    fun did(from: TourStep) { if (n == from.ordinal && from != TourStep.DONE) n++ }
    BackHandler { if (n > 0) n-- else finish() }

    val gap = with(LocalDensity.current) { 8.dp.toPx() }
    var origin by remember { mutableStateOf(Offset.Zero) }
    var area by remember { mutableStateOf(IntSize.Zero) }
    var tip by remember { mutableStateOf(IntSize.Zero) }
    val spots = remember { mutableStateMapOf<TourStep, Rect>() }
    var bar by remember { mutableStateOf<Rect?>(null) }
    fun Modifier.spot(of: TourStep) = onGloballyPositioned { spots[of] = Rect(it.positionInRoot(), Size(it.size.width.toFloat(), it.size.height.toFloat())) }
    val target: Rect? = when (step) {
        TourStep.CARDS, TourStep.ADD -> bar?.let { b ->
            val w = b.width / Tab.entries.size
            val left = b.left + w * (if (step == TourStep.ADD) Tab.ADD else Tab.CARDS).ordinal
            Rect(left, b.top, left + w, minOf(b.bottom, b.top + w * 1.05f)).deflate(gap / 2)
        }
        TourStep.DONE -> null
        else -> spots[step]?.inflate(gap)
    }?.translate(-origin.x, -origin.y)
    val hole by rememberUpdatedState(target)

    val scroll = rememberScrollState()
    LaunchedEffect(step) {
        if (step == TourStep.TOTAL || step == TourStep.MONTH) { scroll.animateScrollTo(0); return@LaunchedEffect }
        if (step != TourStep.CARD && step != TourStep.WENT) return@LaunchedEffect
        // Leaves room under it for the note.
        val at = snapshotFlow { hole }.filterNotNull().first()
        if (at.bottom > area.height * 0.5f) scroll.animateScrollBy(at.top - area.height * 0.14f)
    }

    Box(
        Modifier.fillMaxSize().onGloballyPositioned { origin = it.positionInRoot(); area = it.size },
    ) {
        Column(
            Modifier.fillMaxSize().pointerInput(Unit) {
                // A touch that starts outside the bright part reaches nothing.
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                    if (hole?.contains(down.position) == true) return@awaitEachGesture
                    down.consume()
                    do { val e = awaitPointerEvent(PointerEventPass.Initial); e.changes.forEach { it.consume() } } while (e.changes.any { it.pressed })
                }
            },
        ) {
            Box(Modifier.weight(1f)) {
                if (step == TourStep.SWIPE || step == TourStep.ADD) TourCards(Modifier.spot(TourStep.SWIPE), secondInFront = step == TourStep.ADD) { did(TourStep.SWIPE) }
                else Column(Modifier.fillMaxSize().verticalScroll(scroll, enabled = false), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    val month = YearMonth.now().minusMonths(s.monthsAgo.toLong())
                    HeaderWash {
                        TitleRow("Hello", note = "Example data")
                        Panel(Modifier.padding(top = 8.dp).fillMaxWidth().spot(TourStep.TOTAL), onClick = { did(TourStep.TOTAL) }, padding = androidx.compose.foundation.layout.PaddingValues(20.dp)) {
                            Text("Total spent", style = MaterialTheme.typography.bodyLarge, color = Ink.muted)
                            Text("${Home.code} ${shownWhole(s.total)}", style = MaterialTheme.typography.displaySmall, maxLines = 1)
                            SplitBar(s.byCategory.map { it.second to CategoryStyle.color(it.first) }, Modifier.padding(top = 12.dp))
                        }
                    }
                    PeriodBar(Period.month(month), onShift = { did(TourStep.MONTH) }, onPick = { did(TourStep.MONTH) }, modifier = Modifier.padding(horizontal = Gutter).spot(TourStep.MONTH), gutter = 0.dp)
                    Row(Modifier.padding(horizontal = Gutter), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Pill("All cards", s.card == null, onClick = {})
                        Pill("ADCB ·${Tour.ADCB}", s.card == Tour.ADCB, onClick = { did(TourStep.CARD) }, modifier = Modifier.spot(TourStep.CARD))
                        Pill("ENBD ·${Tour.ENBD}", false, onClick = {})
                    }
                    SectionTitle("Where it went", Modifier.padding(horizontal = Gutter))
                    Column(Modifier.padding(horizontal = Gutter).spot(TourStep.WENT), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        ShopTiles(s.byCategory, s.total, tourNames) { opened = it; did(TourStep.WENT) }
                    }
                    // So that the tiles can move up on a small phone.
                    Spacer(Modifier.height(420.dp))
                }
            }
            Box(Modifier.onGloballyPositioned { bar = Rect(it.positionInRoot(), Size(it.size.width.toFloat(), it.size.height.toFloat())) }) {
                BottomBar(if (step == TourStep.SWIPE || step == TourStep.ADD) Tab.CARDS else Tab.HOME, 0) { tab ->
                    if (tab == Tab.CARDS) did(TourStep.CARDS) else if (tab == Tab.ADD) did(TourStep.ADD)
                }
            }
        }

        val center = Rect(Offset(area.width / 2f, area.height / 2f), 0f)
        val bright by animateRectAsState(target ?: center, tween(320), label = "bright")
        Canvas(Modifier.fillMaxSize().graphicsLayer(compositingStrategy = CompositingStrategy.Offscreen)) {
            drawRect(Color(0xFF14101E).copy(alpha = 0.66f))
            if (target != null) {
                val r = CornerRadius(22.dp.toPx())
                drawRoundRect(Color.Transparent, bright.topLeft, bright.size, r, blendMode = BlendMode.Clear)
                drawRoundRect(Color.White, bright.topLeft, bright.size, r, style = Stroke(2.5.dp.toPx()))
            }
        }

        val result = when (step) {
            TourStep.CARD -> "The total is now ${YearMonth.now().minusMonths(1).format(monthName)}'s: ${shownWhole(s.total)}."
            TourStep.WENT -> "On this card alone: ${shownWhole(s.total)}."
            TourStep.CARDS -> (opened?.takeIf { s.buys(it).isNotEmpty() } ?: s.byCategory.first().first).let { id -> "${tourNames[id]}: " + s.buys(id).joinToString(", ") { "${it.shop} ${shownWhole(it.minor)}" } + "." }
            else -> null
        }
        val shape = RoundedCornerShape(24.dp)
        Column(
            Modifier.offset {
                val g = (gap * 2).toInt()
                val low = area.height - tip.height - g
                val y = if (target == null) low / 2 else {
                    val under = target.bottom.toInt() + g
                    val over = target.top.toInt() - g - tip.height
                    if (under <= low) under else if (over >= g) over else low
                }
                IntOffset(0, y.coerceAtLeast(0))
            }.onSizeChanged { tip = it }.padding(horizontal = Gutter).fillMaxWidth().raised(shape, 14.dp).clip(shape).background(Ink.surface).padding(18.dp)
                .semantics { liveRegion = LiveRegionMode.Polite },
            verticalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            if (step != TourStep.DONE) Text("Step ${n + 1} of ${TourStep.entries.size - 1}", style = MaterialTheme.typography.labelLarge, color = Ink.green)
            if (result != null) Text(result, style = MaterialTheme.typography.bodyMedium, color = Ink.text)
            Text(step.title, style = MaterialTheme.typography.titleLarge, modifier = Modifier.semantics { heading() })
            Text(step.text, style = MaterialTheme.typography.bodyMedium, color = Ink.muted)
            if (step == TourStep.DONE) HeroButton("Start using Fils", finish, Modifier.fillMaxWidth().padding(top = 8.dp))
            else Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                LinkText("Skip tour", finish, color = Ink.muted)
                Spacer(Modifier.weight(1f))
                // The same as doing it yourself, for anyone who can't tap or swipe the bright part.
                Text(
                    "${step.todo} ›", style = MaterialTheme.typography.labelLarge, color = Ink.green,
                    modifier = Modifier.clip(RoundedCornerShape(12.dp)).clickable(role = Role.Button) { did(step) }.padding(horizontal = 8.dp, vertical = 11.dp),
                )
            }
        }
    }
}

@Composable
private fun TourCards(deck: Modifier, secondInFront: Boolean, onSwiped: () -> Unit) {
    val cards = remember { listOf(tourCard("ADCB", Tour.ADCB, 64_000, 16), tourCard("Emirates NBD", Tour.ENBD, 190_500, 7)) }
    val next = remember { mutableIntStateOf(0) }
    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        HeaderWash { TitleRow("Cards", note = "Example data") }
        Box(deck) { Deck(cards, if (secondInFront) 1 else 0, next, { onSwiped() }) { s, _ -> CardTile(s, "This month", onClick = null, onToggle = null) } }
    }
}

private fun tourCard(bank: String, last4: String, balanceMinor: Long, days: Long): CardSummary {
    val card = CardEntity(cardKey = "tour-$last4", bank = bank, last4 = last4, cardType = CardTypes.CREDIT, countInSpending = true, creditLimitMinor = 1_500_000)
    val month = Tour.at(0)
    val spends = month.byCategory.flatMap { month.buys(it.first) }.filter { it.card == last4 }
    val spent = spends.sumOf { it.minor }
    val statement = StatementEntity(
        smsId = 0, receivedAt = 0, bank = bank, cardLast4 = last4, cardKey = card.cardKey, balanceMinor = balanceMinor, minimumDueMinor = null,
        currency = Home.code, dueDateEpochDay = LocalDate.now().plusDays(days).toEpochDay(), statementDateEpochDay = null,
    )
    return CardSummary(
        card = card, monthSpendAedMinor = spent, monthTxnCount = spends.size, monthSpendCount = spends.size, latestStatement = statement,
        monthPaidInMinor = 90_000, latestBalanceMinor = 1_500_000 - spent - balanceMinor,
        due = CardDue(card, statement, StatementStatus(DueState.UNPAID, 0, balanceMinor, days), emptyList()),
        sinceStatementStart = LocalDate.now().minusDays(9), sinceStatementMinor = spends.first().minor, sinceStatementCount = 1,
    )
}
