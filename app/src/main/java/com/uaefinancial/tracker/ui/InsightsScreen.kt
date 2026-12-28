package com.uaefinancial.tracker.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.IosShare
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.uaefinancial.tracker.core.MerchantTotal
import com.uaefinancial.tracker.core.Bucket
import com.uaefinancial.tracker.core.PeriodKind
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.util.Locale

private val shortMonth = DateTimeFormatter.ofPattern("MMM", Locale.ENGLISH)

/** 3.0 Insights: one period, seen seven ways. [startTab]: 0 Categories, 1 Days, 2 Months, 3 Merchants, 4 Cards, 5 Currency, 6 Recurring. */
@Composable
fun InsightsScreen(
    vm: MainViewModel, startTab: Int, onBack: () -> Unit, onActivity: () -> Unit, onOpenCategory: (Long?) -> Unit, onOpenShop: (MerchantTotal) -> Unit, onOpenCurrency: (String) -> Unit,
    onOpenCard: (String) -> Unit, onRates: () -> Unit, onReport: () -> Unit,
) {
    val o by vm.overview.collectAsStateWithLifecycle()
    val categories by vm.categories.collectAsStateWithLifecycle()
    val cards by vm.cards.collectAsStateWithLifecycle()
    val picked by vm.cardFilter.collectAsStateWithLifecycle()
    val names = categories.associate { it.id to it.name }
    var tab by rememberSaveable { mutableIntStateOf(startTab) }
    val top = o.byCategory.firstOrNull()
    val note = if (top == null || o.spentMinor <= 0) "No spends in this period." else "${names[top.first] ?: "Uncategorised"} is where most of your money went."
    SubPage("Insights", note, onBack, actions = { RoundButton(Icons.Outlined.IosShare, "Export report", onReport) }) {
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(top = 12.dp, bottom = 28.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            item(key = "period") { PeriodSelector(o.period, vm::selectPeriodKind, vm::shiftPeriod, vm::setCustomPeriod) }
            if (o.period.isOther()) item(key = "period-note") { PeriodNote(o.period, vm) }
            item(key = "total") {
                val prev = o.previous
                val change = if (prev != null && o.previousMinor > 0) {
                    val d = o.spentMinor - o.previousMinor
                    "${kotlin.math.abs(d) * 100 / o.previousMinor}% ${if (d > 0) "more" else "less"} than ${prev.beforeName()}"
                } else null
                HeroPanel(
                    "Total spent, ${o.period.label()}", "${Home.code} ${shownWhole(o.spentMinor)}",
                    listOfNotNull(change, if (picked.isEmpty()) null else if (picked.size == 1) "one card only" else "${picked.size} cards only").joinToString(", ").ifEmpty { null },
                    Modifier.padding(horizontal = Gutter), "See transactions", onActivity,
                )
            }
            item(key = "tabs") { Segments(listOf("Categories", "Days", "Months", "Merchants", "Cards", "Currency", "Recurring"), tab, { tab = it }, Modifier.padding(horizontal = Gutter)) }
            item(key = "body-$tab") {
                Column(Modifier.padding(horizontal = Gutter), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    when (tab) {
                        0 -> Categories(o, names, onOpenCategory)
                        1 -> Days(o)
                        2 -> Months(o, vm)
                        3 -> if (o.merchants.isEmpty()) Nothing() else Panel(Modifier.fillMaxWidth(), padding = PaddingValues(10.dp)) {
                            val max = o.merchants.first().amountMinor.coerceAtLeast(1)
                            o.merchants.take(25).forEachIndexed { i, m -> MerchantRow(i + 1, m, o.spentMinor, m.amountMinor.toFloat() / max, Modifier.padding(bottom = 7.dp), compared = o.merchants.any { it.changePercent != null }) { onOpenShop(m) } }
                            if (o.merchants.size > 25) Text("The 25 largest of ${o.merchants.size}. Activity, Places lists them all.", style = MaterialTheme.typography.bodySmall, color = Ink.muted, modifier = Modifier.padding(4.dp))
                        }
                        4 -> if (o.byCard.isEmpty()) Nothing() else Panel(Modifier.fillMaxWidth()) {
                            val max = o.byCard.first().amountMinor.coerceAtLeast(1)
                            o.byCard.forEachIndexed { i, s ->
                                val c = cards.firstOrNull { it.cardKey == s.key }
                                BarRow(c?.let { CardArts.displayName(it) } ?: "Typed by you", s.amountMinor, o.spentMinor, s.amountMinor.toFloat() / max, listColor(i), null) { if (c != null) onOpenCard(s.key) }
                            }
                        }
                        5 -> {
                            if (o.byCurrency.isEmpty()) EmptyNote("No foreign spends", "Spending in other currencies shows here with its ${Home.code} amount.")
                            else {
                                Stamps(o.byCurrency, onOpenCurrency)
                                Panel(Modifier.fillMaxWidth()) {
                                    o.byCurrency.forEach { c ->
                                        Row(Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
                                            Text("${shown(c.originalMinor, c.currency)}, ${c.count} ${if (c.count == 1) "spend" else "spends"}", Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, color = Ink.muted)
                                            Text("≈ ${shown(c.aedMinor)}", style = MaterialTheme.typography.titleSmall)
                                        }
                                    }
                                }
                            }
                            SoftButton("Change exchange rates", onRates, Modifier.fillMaxWidth())
                        }
                        else -> RecurringList(vm)
                    }
                }
            }
        }
    }
}

@Composable
private fun Nothing() = EmptyNote("Nothing spent in this period", "Choose another period above.")

@Composable
private fun Categories(o: OverviewState, names: Map<Long, String>, onOpen: (Long?) -> Unit) {
    if (o.byCategory.isEmpty()) { Nothing(); return }
    var selected by remember(o.period) { mutableStateOf<DonutSlice?>(null) }
    val slices = o.byCategory.map { (id, v) -> DonutSlice(id, v, CategoryStyle.color(id), names[id] ?: "Uncategorised") }
    val centre = selected ?: slices.first()
    Panel(Modifier.fillMaxWidth()) {
        DonutChart(slices, selected?.key, selected != null, { selected = it }, "${percentOf(centre.value, o.spentMinor)}%", if (Home.hidden) "••••" else fmtCompactMoney(centre.value), centre.label)
        Spacer(Modifier.height(8.dp))
        val max = slices.first().value.coerceAtLeast(1)
        slices.forEach { s -> BarRow(s.label, s.value, o.spentMinor, s.value.toFloat() / max, s.color, s.key ?: -1L) { onOpen(s.key) } }
    }
    Text("Tap a category to see its transactions.", style = MaterialTheme.typography.bodyMedium, color = Ink.muted)
}

/** Name, amount, a bar against the largest, and the share of the total. [icon] = a category id to show its icon. */
@Composable
private fun BarRow(name: String, minor: Long, total: Long, fraction: Float, color: androidx.compose.ui.graphics.Color, icon: Long?, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onClick).padding(vertical = 9.dp), verticalAlignment = Alignment.CenterVertically) {
        if (icon != null) IconBadge(CategoryStyle.icon(icon), color, 42.dp)
        Column(Modifier.weight(1f).padding(start = if (icon != null) 12.dp else 0.dp, end = 12.dp)) {
            Text(name, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Meter(fraction, Modifier.padding(top = 6.dp), Brush.linearGradient(listOf(color, color)), 8.dp)
        }
        Column(horizontalAlignment = Alignment.End) {
            Text(shownWhole(minor), style = MaterialTheme.typography.titleMedium)
            Text("${percentOf(minor, total)}%", style = MaterialTheme.typography.bodySmall, color = Ink.muted)
        }
    }
}

@Composable
private fun Days(o: OverviewState) {
    if (o.timeline.size < 2) { Nothing(); return }
    Panel(Modifier.fillMaxWidth()) {
        Text(when (o.bucket) { Bucket.DAY -> "Day by day"; Bucket.WEEK -> "Week by week"; Bucket.MONTH -> "Month by month" }, style = MaterialTheme.typography.titleMedium)
        if (Home.hidden) { Text("Amounts are hidden. Tap the eye on Home to show them.", style = MaterialTheme.typography.bodyMedium, color = Ink.muted); return@Panel }
        AreaChart(points = o.timeline.map { it.toChartPoint(o.bucket) }, idleTitle = "Average", idleValue = fmtMoney(o.spentMinor / o.timeline.size))
        Text("Touch or drag across the chart to read a value.", style = MaterialTheme.typography.bodySmall, color = Ink.muted, modifier = Modifier.padding(top = 6.dp))
    }
}

@Composable
private fun Months(o: OverviewState, vm: MainViewModel) {
    val sel = o.history.indexOfFirst { o.period.kind == PeriodKind.MONTH && o.period.start?.let(YearMonth::from) == it.month }.takeIf { it >= 0 }
    Panel(Modifier.fillMaxWidth()) {
        Text("Last 12 months", style = MaterialTheme.typography.titleMedium)
        BarChart(
            data = o.history.map { it.month.format(shortMonth).take(3) to it.amountMinor }, selectedIndex = sel, onSelect = { vm.selectMonth(o.history[it].month) },
            headline = sel?.let { "${o.history[it].month.format(monthFmt)}: ${shown(o.history[it].amountMinor)}" } ?: "Tap a month to open it",
        )
    }
}
