package com.uaefinancial.tracker.ui

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material.icons.outlined.Paid
import androidx.compose.material.icons.outlined.Place
import androidx.compose.material.icons.outlined.Timeline
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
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
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.uaefinancial.tracker.core.CardFilter
import com.uaefinancial.tracker.core.DayBar
import com.uaefinancial.tracker.core.ListFilter
import com.uaefinancial.tracker.core.DayBars
import com.uaefinancial.tracker.core.Merchants
import com.uaefinancial.tracker.core.MonthDays
import com.uaefinancial.tracker.core.Spending
import com.uaefinancial.tracker.data.CardTypes
import com.uaefinancial.tracker.data.CategoryEntity
import com.uaefinancial.tracker.data.TransactionEntity
import com.uaefinancial.tracker.parser.TxnType
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Locale
import kotlin.math.sqrt

private val monthShort = DateTimeFormatter.ofPattern("MMM", Locale.ENGLISH)
private val weekday = DateTimeFormatter.ofPattern("EEEE", Locale.ENGLISH)
private fun TransactionEntity.day(): LocalDate = Instant.ofEpochMilli(timestamp).atZone(ZoneId.systemDefault()).toLocalDate()

/** "3.1k": the tiny figures over bars and in the calendar. */
private fun tiny(minor: Long): String = when {
    Home.hidden -> ""
    minor <= 0 -> ""
    minor >= 1_000_00 -> "%.1fk".format(Locale.ENGLISH, minor / 100_000.0).replace(".0k", "k")
    else -> ((minor + 50) / 100).toString()
}

/** Everything a row needs besides the transaction. */
private class RowContext(
    val vm: MainViewModel, val excluded: Set<String>, val categories: List<CategoryEntity>,
    val catNames: Map<Long, String>, val cardNames: Map<String, String>, val checks: Map<Long, List<com.uaefinancial.tracker.core.Checks.Flag>>,
)

/** 3.0 Activity: every transaction, as a timeline, a calendar or a list of places. */
@Composable
fun ActivityScreen(vm: MainViewModel, onSync: () -> Unit, onOpenInsights: () -> Unit) {
    val period by vm.period.collectAsStateWithLifecycle()
    val picked by vm.cardFilter.collectAsStateWithLifecycle()
    val catFilter by vm.categoryFilter.collectAsStateWithLifecycle()
    val query by vm.search.collectAsStateWithLifecycle()
    val only by vm.listFilter.collectAsStateWithLifecycle()
    val cards by vm.cards.collectAsStateWithLifecycle()
    val categories by vm.categories.collectAsStateWithLifecycle()
    val excluded by vm.excludedCards.collectAsStateWithLifecycle()
    val txns by vm.transactions.collectAsStateWithLifecycle()
    val checks by vm.checkFlags.collectAsStateWithLifecycle()
    val syncing by vm.syncing.collectAsStateWithLifecycle()
    val progress by vm.syncProgress.collectAsStateWithLifecycle()
    val lastSyncAt by vm.lastSyncAt.collectAsStateWithLifecycle()
    val liveOn by vm.liveListening.collectAsStateWithLifecycle()
    val today = LocalDate.now()

    var view by rememberSaveable { mutableIntStateOf(0) }
    var searching by rememberSaveable { mutableStateOf(false) }
    var sheet by remember { mutableStateOf("") }
    var monthText by rememberSaveable { mutableStateOf((period.end?.let { YearMonth.from(minOf(it, today)) } ?: YearMonth.from(today)).toString()) }
    val month = YearMonth.parse(monthText)
    val monthTxns by remember(month) { vm.monthTransactions(month) }.collectAsStateWithLifecycle(emptyList())
    val rows = RowContext(vm, excluded, categories, categories.associate { it.id to it.name }, cards.associate { it.cardKey to CardArts.displayName(it) }, checks)

    // A card you ticked counts here even when it is switched off in totals.
    val out = if (picked.isEmpty()) excluded else emptySet()
    val list = if (view == 1) monthTxns else txns
    val moneyIn = only == ListFilter.MoneyIn
    val spent = if (moneyIn) list.sumOf { it.amountAedMinor ?: 0L } else spendingTotal(list, out)
    // "Spends" counts refunds too, so it says the same number as the tile that opened it.
    val times = list.count { moneyIn || ((it.type == TxnType.PURCHASE.name || (only != null && it.type == TxnType.REFUND.name)) && (it.cardKey == null || it.cardKey !in out)) }
    val did = if (moneyIn) "came in" else "spent"
    val filtered = picked.isNotEmpty() || catFilter != null || query.isNotBlank() || only != null

    when (sheet) {
        "period" -> PeriodSheet(period, vm) { sheet = "" }
        "cards" -> CardsSheet(vm) { sheet = "" }
        "cat" -> CategorySheet(vm) { sheet = "" }
        "money" -> MoneySheet(txns, out, excluded, period.label(), onOpenInsights) { sheet = "" }
    }

    var older by rememberSaveable(period, picked, catFilter, query, only) { mutableIntStateOf(14) }
    var slot by remember(period, picked, catFilter, query, only) { mutableStateOf<DayBar?>(null) }
    var day by remember(month) { mutableIntStateOf(if (month == YearMonth.from(today)) today.dayOfMonth else 1) }
    var byVisits by rememberSaveable { mutableStateOf(false) }
    var openPlace by rememberSaveable { mutableStateOf<String?>(null) }

    val scroll = androidx.compose.foundation.lazy.rememberLazyListState()
    LazyColumn(Modifier.fillMaxSize().coverStatusBar(scroll), state = scroll, contentPadding = PaddingValues(bottom = 28.dp)) {
        item(key = "top") {
            HeaderWash {
                TitleRow("Activity") {
                    RoundButton(Icons.Rounded.Search, if (searching) "Close search" else "Search", { searching = !searching; if (!searching) vm.setSearch("") }, on = searching)
                    RoundButton(Icons.Outlined.Paid, "Money in and out", { sheet = "money" })
                    if (syncing) {
                        val turn by rememberInfiniteTransition(label = "sync").animateFloat(0f, -360f, infiniteRepeatable(tween(1200, easing = LinearEasing)), label = "turn")
                        RoundButton(Icons.Rounded.Sync, "Reading bank messages", {}, Modifier.rotate(turn), enabled = false)
                    } else RoundButton(Icons.Rounded.Sync, "Sync bank messages", onSync)
                }
                if (searching) SearchField(query, vm::setSearch)
                Row(Modifier.padding(top = 4.dp), verticalAlignment = Alignment.Bottom) {
                    Text(Home.code, style = MaterialTheme.typography.titleMedium, color = Ink.muted, modifier = Modifier.padding(bottom = 6.dp, end = 6.dp))
                    Text(shownWhole(spent), style = MaterialTheme.typography.displayMedium.copy(fontSize = 40.sp), maxLines = 1, softWrap = false)
                    Text(
                        (if (view == 1) "$did in ${month.format(monthFmt)}" else "$did, $times ${if (times == 1) "time" else "times"}") + if (filtered) ", filtered" else "",
                        style = MaterialTheme.typography.labelLarge, color = Ink.muted, modifier = Modifier.padding(bottom = 8.dp, start = 8.dp), maxLines = 2,
                    )
                }
                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (view != 1) FilterPill(period.pillName(), { sheet = "period" })
                    FilterPill(
                        when (picked.size) { 0 -> "All cards"; 1 -> picked.first().let { if (it == CardFilter.TYPED) "Typed by you" else rows.cardNames[it] ?: "1 card" }; else -> "${picked.size} cards" },
                        { sheet = "cards" }, active = picked.isNotEmpty(),
                    )
                    FilterPill(catFilter?.let { rows.catNames[it] ?: "Category" } ?: "Everything", { sheet = "cat" }, active = catFilter != null)
                }
            }
        }
        item(key = "tabs") {
            LineTabs(
                listOf("Timeline" to Icons.Outlined.Timeline, "Calendar" to Icons.Outlined.CalendarMonth, "Places" to Icons.Outlined.Place), view, { view = it },
                Modifier.padding(horizontal = Gutter),
            )
        }
        if (syncing || lastSyncAt == null) item(key = "sync") {
            Text(
                if (syncing) progress?.takeIf { it.second > 0 }?.let { "Reading ${it.first} of ${it.second} messages…" } ?: "Reading bank messages…"
                else "Not synced yet. Tap the arrows above to read your bank messages.",
                style = MaterialTheme.typography.bodyMedium, color = Ink.muted, modifier = Modifier.padding(horizontal = 20.dp, vertical = 10.dp),
            )
        }
        // Everything that narrows the list is said here, each with its own way back.
        if (view != 1 && period.isOther()) item(key = "period-note") { PeriodNote(period, vm) }
        if (picked.isNotEmpty()) item(key = "cards-note") {
            val name = picked.singleOrNull()?.let { if (it == CardFilter.TYPED) "Typed by you" else rows.cardNames[it] } ?: "${picked.size} cards"
            ClearLine("$name only. Show all cards") { vm.selectCard(null) }
        }
        catFilter?.let { c -> item(key = "cat-note") { ClearLine("${rows.catNames[c] ?: "One category"} only. Show all") { vm.selectCategory(null) } } }
        only?.let { f ->
            val name = when (f) {
                is ListFilter.Shop -> f.name
                ListFilter.Spends -> "Purchases and refunds"
                ListFilter.MoneyIn -> "Money in"
                is ListFilter.Currency -> "Spends in ${f.code}"
                ListFilter.NoCategory -> "No category yet"
            }
            item(key = "only") { ClearLine("$name only. Show all") { vm.clearListFilter() } }
        }
        if (query.isNotBlank() && !searching) item(key = "query") { ClearLine("“$query” only. Show all") { vm.setSearch("") } }
        val account = cards.firstOrNull { it.cardKey == picked.singleOrNull() && it.cardType == CardTypes.ACCOUNT }
        if (account != null && view == 0) item(key = "account") { Box(Modifier.padding(horizontal = Gutter, vertical = 10.dp)) { AccountSummary(account, txns) } }
        when (view) {
            0 -> timeline(txns, out, period, today, rows, slot, { slot = it }, older, { older += 14 }) { vm.clearFilters(); searching = false }
            1 -> calendar(month, { monthText = it.toString() }, monthTxns, out, today, day, { day = it }, rows)
            else -> places(txns, out, period, today, rows, byVisits, { byVisits = it }, openPlace, { openPlace = it }, older, { older += 14 }) { vm.clearFilters(); searching = false }
        }
        item(key = "auto") {
            Text(
                (if (liveOn) "New bank messages are recorded automatically" else "Automatic recording is off. Tap sync to import") +
                    (lastSyncAt?.let { "\nSynced ${fmtDateTime(it)}" } ?: ""),
                style = MaterialTheme.typography.bodySmall, color = Ink.muted, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth().padding(20.dp),
            )
        }
    }
}

@Composable
private fun SearchField(query: String, onChange: (String) -> Unit) {
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
    OutlinedTextField(
        value = query, onValueChange = onChange, modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp).focusRequester(focus),
        singleLine = true, shape = RoundedCornerShape(50),
        placeholder = { Text("Shop, category, card or amount", color = Ink.faint) },
        leadingIcon = { Icon(Icons.Rounded.Search, null, tint = Ink.muted) },
        trailingIcon = { if (query.isNotEmpty()) IconButton(onClick = { onChange("") }) { Icon(Icons.Rounded.Close, "Clear search", tint = Ink.muted) } },
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        colors = OutlinedTextFieldDefaults.colors(
            unfocusedContainerColor = Ink.surface, focusedContainerColor = Ink.surface, unfocusedBorderColor = Ink.border, focusedBorderColor = Ink.green,
        ),
    )
}

// ================================================================ timeline

private fun LazyListScope.timeline(
    txns: List<TransactionEntity>, out: Set<String>, period: com.uaefinancial.tracker.core.Period, today: LocalDate, rows: RowContext,
    slot: DayBar?, onSlot: (DayBar?) -> Unit, older: Int, onOlder: () -> Unit, onClear: () -> Unit,
) {
    if (txns.isEmpty()) {
        item(key = "empty") { EmptyNote("Nothing here", "Try another word, or a longer period.", Modifier.padding(Gutter), "Clear filters", onClear) }
        return
    }
    val start = period.start ?: txns.minOf { it.day() }
    val end = listOfNotNull(period.end, today).min().let { if (it.isBefore(start)) start else it }
    val bars = DayBars.of(rows.vm.insights(txns), out, start, end)
    if (bars.size > 1) item(key = "bars") { Bars(bars, slot, onSlot) }
    if (slot != null) item(key = "slot") {
        ClearLine("Showing ${slot.from.format(shortDay)}${if (slot.to != slot.from) " – " + slot.to.format(shortDay) else ""} only. Show all") { onSlot(null) }
    }
    val visible = if (slot == null) txns else txns.filter { t -> t.day().let { !it.isBefore(slot.from) && !it.isAfter(slot.to) } }
    val days = visible.groupBy { it.day() }.toList()
    val max = visible.maxOfOrNull { it.amountAedMinor ?: 0L }?.coerceAtLeast(1) ?: 1L
    if (days.isEmpty()) item(key = "none") { EmptyNote("No spending then", "Pick another bar, or show all days.", Modifier.padding(Gutter)) }
    days.take(older).forEach { (d, list) ->
        item(key = "day-$d") { DayHead(d, spendingTotal(list, out), today) }
        items(list, key = { it.id }) { t -> TimelineRow(t, max, rows, out) }
    }
    if (days.size > older) item(key = "older") {
        SoftButton("Show earlier days (${days.size - older})", onOlder, Modifier.fillMaxWidth().padding(horizontal = Gutter, vertical = 12.dp))
    }
}

@Composable
private fun Bars(bars: List<DayBar>, selected: DayBar?, onSelect: (DayBar?) -> Unit) {
    val max = bars.maxOf { it.amountMinor }.coerceAtLeast(1)
    val single = bars.all { it.from == it.to }
    Row(Modifier.fillMaxWidth().padding(horizontal = Gutter, vertical = 12.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        bars.forEach { b ->
            val on = selected == b
            Column(
                Modifier.weight(1f).clip(RoundedCornerShape(12.dp)).clickable(role = Role.Button) { onSelect(if (on) null else b) }
                    .semantics { this.selected = on; contentDescription = "${b.from.format(shortDay)}, ${shown(b.amountMinor)}" },
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(tiny(b.amountMinor), style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp, letterSpacing = 0.sp), color = Ink.muted, maxLines = 1, softWrap = false)
                Box(
                    Modifier.padding(vertical = 4.dp).fillMaxWidth().height(78.dp).clip(RoundedCornerShape(10.dp)).background(Ink.surfaceHighest)
                        .then(if (on) Modifier.border(2.dp, Ink.ink, RoundedCornerShape(10.dp)) else Modifier),
                    contentAlignment = Alignment.BottomCenter,
                ) {
                    if (b.amountMinor > 0) Box(
                        Modifier.fillMaxWidth().fillMaxHeight(sqrt(b.amountMinor.toFloat() / max).coerceIn(0.08f, 1f)).clip(RoundedCornerShape(10.dp))
                            .background(Brush.verticalGradient(Ink.heroEnds.reversed())),
                    )
                }
                Text(
                    if (single) "${b.from.dayOfMonth}" else "${b.from.dayOfMonth}/${b.from.monthValue}",
                    style = MaterialTheme.typography.labelMedium.copy(fontSize = 11.sp), color = Ink.text, maxLines = 1, softWrap = false,
                )
            }
        }
    }
}

/** The vertical line the days hang on. */
private fun Modifier.dayLine(): Modifier {
    val c = Ink.green.copy(alpha = 0.35f)
    return drawBehind { val x = (16 + 23).dp.toPx(); drawLine(c, Offset(x, 0f), Offset(x, size.height), 2.dp.toPx()) }
}

@Composable
private fun DayHead(day: LocalDate, spent: Long, today: LocalDate) {
    Row(Modifier.fillMaxWidth().dayLine().padding(horizontal = Gutter, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        DateBlock("${day.dayOfMonth}", day.format(monthShort))
        Text(
            when (day) { today -> "Today"; today.minusDays(1) -> "Yesterday"; else -> day.format(weekday) + if (day.year != today.year) " ${day.year}" else "" },
            style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f).padding(horizontal = 12.dp),
        )
        if (spent != 0L) Text("${Home.code} ${shownWhole(spent)}", style = MaterialTheme.typography.titleSmall)
    }
}

@Composable
private fun TimelineRow(t: TransactionEntity, max: Long, rows: RowContext, out: Set<String>) {
    val counted = t.cardKey == null || t.cardKey !in out
    val (icon, color) = t.visual()
    val spend = t.type == TxnType.PURCHASE.name && counted
    Row(Modifier.fillMaxWidth().dayLine().padding(start = Gutter, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.width(46.dp), contentAlignment = Alignment.Center) {
            Box(
                Modifier.size(32.dp).clip(CircleShape).background(Ink.bg).padding(2.dp).clip(CircleShape).background(if (spend) color else Ink.surfaceHighest),
                contentAlignment = Alignment.Center,
            ) { Icon(icon, null, Modifier.size(16.dp), tint = if (spend) Color.White else Ink.muted) }
        }
        TransactionRow(
            rows.vm, t, counted = counted, categories = rows.categories, catNames = rows.catNames, cardNames = rows.cardNames, flags = rows.checks[t.id].orEmpty(),
            showIcon = false, fill = if (spend) sqrt((t.amountAedMinor ?: 0L).coerceAtLeast(0L).toFloat() / max) else 0f,
        )
    }
}

// ================================================================ calendar

private fun LazyListScope.calendar(
    month: YearMonth, onMonth: (YearMonth) -> Unit, txns: List<TransactionEntity>, out: Set<String>, today: LocalDate, day: Int, onDay: (Int) -> Unit, rows: RowContext,
) {
    val m = MonthDays.of(month, rows.vm.insights(txns), out, today)
    val chosen = day.coerceIn(1, month.lengthOfMonth())
    item(key = "month") {
        Row(Modifier.fillMaxWidth().padding(horizontal = Gutter, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            RoundButton(Icons.AutoMirrored.Rounded.KeyboardArrowLeft, "Previous month", { onMonth(month.minusMonths(1)) })
            Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                Text(month.format(monthFmt), style = MaterialTheme.typography.titleMedium)
                Text("${Home.code} ${shownWhole(m.dayMinor.sum())}", style = MaterialTheme.typography.bodySmall, color = Ink.muted)
            }
            RoundButton(Icons.AutoMirrored.Rounded.KeyboardArrowRight, "Next month", { onMonth(month.plusMonths(1)) }, enabled = month.isBefore(YearMonth.from(today)))
        }
    }
    item(key = "grid") { Panel(Modifier.padding(horizontal = Gutter).fillMaxWidth(), padding = PaddingValues(10.dp)) { MonthGrid(month, m, chosen, onDay) } }
    item(key = "facts") {
        Row(Modifier.padding(horizontal = Gutter, vertical = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            StatTile("No-spend", "${m.noSpendDays}", if (m.noSpendDays == 1) "day" else "days", Modifier.weight(1f))
            StatTile("Average", shownWhole(m.averageMinor), "a day", Modifier.weight(1f))
            StatTile("Biggest day", m.biggestDay?.let { month.atDay(it).format(shortDay) } ?: "None", m.biggestDay?.let { shownWhole(m.dayMinor[it - 1]) } ?: "", Modifier.weight(1f))
        }
    }
    val date = month.atDay(chosen)
    val list = txns.filter { it.day() == date }
    val max = list.maxOfOrNull { it.amountAedMinor ?: 0L }?.coerceAtLeast(1) ?: 1L
    item(key = "head") { DayHead(date, m.dayMinor[chosen - 1], today) }
    items(list, key = { it.id }) { TimelineRow(it, max, rows, out) }
    if (list.isEmpty()) item(key = "quiet") { EmptyNote(if (date.isAfter(today)) "Still to come" else "No spending this day", "Tap another day to see it.", Modifier.padding(Gutter)) }
}

@Composable
private fun MonthGrid(month: YearMonth, m: MonthDays, chosen: Int, onDay: (Int) -> Unit) {
    val max = m.dayMinor.max().coerceAtLeast(1)
    Row {
        listOf("M", "T", "W", "T", "F", "S", "S", "Week").forEach {
            Text(it, style = MaterialTheme.typography.labelSmall, color = Ink.muted, textAlign = TextAlign.Center, modifier = Modifier.weight(1f), maxLines = 1, softWrap = false)
        }
    }
    val cells: List<Int?> = List(m.leadingBlanks) { null } + (1..month.lengthOfMonth()).toList()
    cells.chunked(7).forEach { week ->
        Row(Modifier.padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(3.dp), verticalAlignment = Alignment.CenterVertically) {
            (week + List(7 - week.size) { null }).forEach { d ->
                if (d == null) { Spacer(Modifier.weight(1f)); return@forEach }
                val v = m.dayMinor[d - 1]
                val future = d > m.daysSoFar
                val a = if (v > 0) 0.16f + 0.84f * sqrt(v.toFloat() / max) else 0f
                // Solid accent takes the theme's text-on-accent colour; paler days keep the normal text.
                val fg = if (a > 0.6f) Ink.onAccent else if (future) Ink.faint else Ink.text
                val shape = RoundedCornerShape(11.dp)
                Column(
                    Modifier.weight(1f).height(46.dp).clip(shape).background(Ink.green.copy(alpha = a)).then(if (d == chosen) Modifier.border(2.dp, Ink.ink, shape) else Modifier)
                        .clickable(enabled = !future, role = Role.Button) { onDay(d) }
                        .semantics { selected = d == chosen; contentDescription = "$d ${month.format(monthFmt)}, " + if (v > 0) shown(v) else "no spending" },
                    horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center,
                ) {
                    Text("$d", style = MaterialTheme.typography.labelLarge, color = fg)
                    if (v > 0) Text(tiny(v), style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp, letterSpacing = 0.sp), color = fg, maxLines = 1, softWrap = false)
                    else if (!future) Icon(Icons.Rounded.Check, null, Modifier.size(12.dp), tint = Ink.green)
                }
            }
            Text(tiny(week.filterNotNull().sumOf { m.dayMinor[it - 1] }), style = MaterialTheme.typography.labelMedium, color = Ink.muted, textAlign = TextAlign.Center, modifier = Modifier.weight(1f), maxLines = 1, softWrap = false)
        }
    }
}

// ================================================================ places

private fun LazyListScope.places(
    txns: List<TransactionEntity>, out: Set<String>, period: com.uaefinancial.tracker.core.Period, today: LocalDate, rows: RowContext,
    byVisits: Boolean, onSort: (Boolean) -> Unit, open: String?, onOpen: (String?) -> Unit, more: Int, onMore: () -> Unit, onClear: () -> Unit,
) {
    val all = Merchants.of(rows.vm.insights(txns), emptyList(), out)
    if (all.isEmpty()) {
        item(key = "empty") { EmptyNote("Nothing here", "Try another word, or a longer period.", Modifier.padding(Gutter), "Clear filters", onClear) }
        return
    }
    val shops = if (byVisits) all.sortedWith(compareByDescending<com.uaefinancial.tracker.core.MerchantTotal> { it.count }.thenByDescending { it.amountMinor }) else all
    val visits = txns.filter { it.type == TxnType.PURCHASE.name || it.type == TxnType.REFUND.name }.groupBy { (it.merchantKey ?: "").ifBlank { it.merchant } }
    val start = period.start ?: txns.minOf { it.day() }
    val end = listOfNotNull(period.end, today).min().let { if (it.isBefore(start)) start else it }
    val span = (ChronoUnit.DAYS.between(start, end) + 1).coerceAtLeast(1)
    val max = all.maxOf { it.amountMinor }.coerceAtLeast(1)
    all.maxByOrNull { it.count }?.takeIf { it.count > 1 }?.let { r ->
        item(key = "regular") {
            val c = CategoryStyle.color(r.categoryId)
            Row(Modifier.padding(horizontal = Gutter, vertical = 12.dp).fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(Ink.tone(c)).padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(48.dp).clip(RoundedCornerShape(16.dp)).background(c), contentAlignment = Alignment.Center) {
                    Text(r.name.take(1).uppercase(), style = MaterialTheme.typography.titleLarge, color = Color.White)
                }
                Column(Modifier.padding(start = 12.dp)) {
                    Text("Your regular", style = MaterialTheme.typography.bodySmall, color = Ink.muted)
                    Text(r.name, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text("${r.count} visits, about ${Home.code} ${shownWhole(r.amountMinor / r.count)} each time", style = MaterialTheme.typography.bodySmall, color = Ink.muted)
                }
            }
        }
    }
    item(key = "sort") {
        Row(Modifier.padding(horizontal = Gutter), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("${all.size} ${if (all.size == 1) "place" else "places"}", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
            Pill("Most spent", !byVisits, onClick = { onSort(false) })
            Pill("Most visits", byVisits, onClick = { onSort(true) })
        }
    }
    item(key = "scale") {
        Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp)) {
            Text(start.format(shortDay), style = MaterialTheme.typography.labelSmall, color = Ink.muted)
            Text("Each dot is a visit", style = MaterialTheme.typography.labelSmall, color = Ink.muted, textAlign = TextAlign.Center, modifier = Modifier.weight(1f))
            Text(end.format(shortDay), style = MaterialTheme.typography.labelSmall, color = Ink.muted)
        }
    }
    shops.take(more * 2).forEachIndexed { i, p ->
        val list = visits[p.key].orEmpty()
        item(key = "place-$i-${p.key}") {
            val c = CategoryStyle.color(p.categoryId)
            Panel(Modifier.padding(horizontal = Gutter, vertical = 4.dp).fillMaxWidth(), onClick = { onOpen(if (open == p.key) null else p.key) }, padding = PaddingValues(14.dp)) {
                Row {
                    Column(Modifier.weight(1f)) {
                        Text(p.name, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text("${p.categoryId?.let { rows.catNames[it] } ?: "Uncategorised"}, ${p.count} ${if (p.count == 1) "visit" else "visits"}", style = MaterialTheme.typography.bodySmall, color = Ink.muted)
                    }
                    Text(shownWhole(p.amountMinor), style = MaterialTheme.typography.titleMedium)
                }
                val slots = LongArray(12)
                list.forEach { t -> slots[(ChronoUnit.DAYS.between(start, t.day()) * 12 / span).toInt().coerceIn(0, 11)] += Spending.contributionAedMinor(t.txnTypeOrPurchase(), t.amountAedMinor, true).coerceAtLeast(0L) }
                val top = slots.max().coerceAtLeast(1)
                Row(Modifier.fillMaxWidth().height(22.dp), verticalAlignment = Alignment.CenterVertically) {
                    slots.forEach { v ->
                        Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                            val s = if (v > 0) (6 + 8 * sqrt(v.toFloat() / top)).dp else 4.dp
                            Box(Modifier.size(s).clip(CircleShape).background(if (v > 0) c else Ink.surfaceHighest))
                        }
                    }
                }
                Meter(p.amountMinor.toFloat() / max, Modifier.padding(top = 4.dp), Brush.linearGradient(listOf(c, c)), 7.dp)
            }
        }
        if (open == p.key) {
            val rowMax = list.maxOfOrNull { it.amountAedMinor ?: 0L }?.coerceAtLeast(1) ?: 1L
            items(list.take(12), key = { it.id }) { t -> TimelineRow(t, rowMax, rows, out) }
        }
    }
    if (shops.size > more * 2) item(key = "more") {
        SoftButton("Show more places (${shops.size - more * 2})", onMore, Modifier.fillMaxWidth().padding(horizontal = Gutter, vertical = 12.dp))
    }
}

private fun TransactionEntity.txnTypeOrPurchase(): TxnType = runCatching { TxnType.valueOf(type) }.getOrDefault(TxnType.PURCHASE)

// ================================================================ money in and out

/** What came in, where it went, and how spending is counted. */
@Composable
private fun MoneySheet(txns: List<TransactionEntity>, out: Set<String>, excluded: Set<String>, period: String, onInsights: () -> Unit, onDismiss: () -> Unit) {
    val spend = spendingTotal(txns, out)
    val payments = txns.filter { it.type == TxnType.PAYMENT.name || it.counterpartyKey != null }.sumOf { it.amountAedMinor ?: 0L }
    val moneyIn = txns.filter { it.type == TxnType.TRANSFER_IN.name }.sumOf { it.amountAedMinor ?: 0L }
    val moneyOut = txns.filter { it.type == TxnType.TRANSFER_OUT.name }.sumOf { it.amountAedMinor ?: 0L }
    val notCounted = txns.count { it.cardKey != null && it.cardKey in excluded }
    val max = maxOf(moneyIn, moneyOut, payments, spend, 1L).toFloat()
    Sheet("Money in and out", onDismiss, note = period) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            FlowBar("Account in", moneyIn, moneyIn / max, Ink.green)
            FlowBar("Account out", moneyOut, moneyOut / max, Ink.amber)
            FlowBar("Card payments", payments, payments / max, Ink.violet)
            FlowBar("Spent, ${txns.size} transactions", spend, spend / max, Ink.red)
            if (notCounted > 0) Text("$notCounted ${if (notCounted == 1) "transaction is" else "transactions are"} on cards you don't count.", style = MaterialTheme.typography.bodySmall, color = Ink.muted)
            Text("Spending is counted on its own. Paying a card or moving money between your accounts never adds to it.", style = MaterialTheme.typography.bodyMedium, color = Ink.muted)
            SoftButton("Open insights", { onDismiss(); onInsights() }, Modifier.fillMaxWidth())
        }
    }
}

@Composable
private fun FlowBar(label: String, minor: Long, fraction: Float, color: Color) {
    Column {
        Row {
            Text(label, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
            Text(shown(minor), style = MaterialTheme.typography.titleSmall)
        }
        Meter(fraction, Modifier.padding(top = 6.dp), Brush.linearGradient(listOf(color, color)), 12.dp)
    }
}
