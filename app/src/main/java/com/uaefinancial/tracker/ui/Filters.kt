package com.uaefinancial.tracker.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.uaefinancial.tracker.core.CardFilter
import com.uaefinancial.tracker.core.Period
import com.uaefinancial.tracker.core.PeriodKind
import java.time.LocalDate
import java.time.YearMonth

/** 3.0: the bottom sheets that choose what Home, Activity, Cards and Insights show. */

internal fun PeriodKind.longName(): String = when (this) {
    PeriodKind.MONTH -> "This month"
    PeriodKind.W1 -> "1 week"
    PeriodKind.M1 -> "1 month"
    PeriodKind.M3 -> "3 months"
    PeriodKind.M6 -> "6 months"
    PeriodKind.M12 -> "12 months"
    PeriodKind.ALL -> "All time"
    PeriodKind.CUSTOM -> "Custom dates"
}

/** "This month", "November 2026", "3 months", or the dates once a rolling period has been moved back. */
internal fun Period.pillName(today: LocalDate = LocalDate.now()): String = when {
    kind == PeriodKind.MONTH -> if (start?.let(YearMonth::from) == YearMonth.from(today)) "This month" else label()
    kind == PeriodKind.CUSTOM || (end != null && end != today) -> label()
    else -> kind.longName()
}

@Composable
internal fun PeriodSheet(period: Period, vm: MainViewModel, onDismiss: () -> Unit) {
    var custom by remember { mutableStateOf(false) }
    if (custom) {
        RangePickerDialog(period, onDone = { a, b -> vm.setCustomPeriod(a, b); onDismiss() }, onDismiss = { custom = false })
        return
    }
    Sheet("Which period?", onDismiss) {
        val thisMonth = period.kind == PeriodKind.MONTH && period.start?.let(YearMonth::from) == YearMonth.now()
        PeriodKind.entries.chunked(2).forEach { row ->
            Row(Modifier.padding(bottom = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                row.forEach { k ->
                    val on = if (k == PeriodKind.MONTH) thisMonth else k == period.kind
                    OptionRow(k.longName(), on, Modifier.weight(1f)) {
                        if (k == PeriodKind.CUSTOM) custom = true else { vm.selectPeriodKind(k); onDismiss() }
                    }
                }
            }
        }
        if (period.isBounded) Text("Showing ${period.label()}", style = MaterialTheme.typography.bodySmall, color = Ink.muted)
    }
}

/** One choice of a sheet: optional colour, name, amount, and a tick when chosen. */
@Composable
internal fun OptionRow(text: String, on: Boolean, modifier: Modifier = Modifier, color: Color? = null, note: String? = null, multi: Boolean = false, onClick: () -> Unit) {
    val shape = RoundedCornerShape(16.dp)
    Row(
        modifier.fillMaxWidth().heightIn(min = 52.dp).clip(shape).background(if (on) Ink.greenDim else Ink.surfaceHigh)
            .border(1.5.dp, if (on) Ink.green else Color.Transparent, shape).semantics { selected = on }
            .clickable(role = if (multi) Role.Checkbox else Role.RadioButton, onClick = onClick).padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (multi) {
            val box = RoundedCornerShape(7.dp)
            Box(Modifier.size(22.dp).clip(box).background(if (on) Ink.green else Ink.surface).border(1.5.dp, if (on) Ink.green else Ink.faint, box), contentAlignment = Alignment.Center) {
                if (on) Icon(Icons.Rounded.Check, null, Modifier.size(16.dp), tint = Ink.onAccent)
            }
            Spacer(Modifier.width(10.dp))
        }
        if (color != null) { Box(Modifier.size(14.dp).clip(RoundedCornerShape(5.dp)).background(color)); Spacer(Modifier.width(10.dp)) }
        Text(text, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (note != null) Text(note, style = MaterialTheme.typography.bodySmall, color = Ink.muted, maxLines = 1)
        if (on && !multi) Icon(Icons.Rounded.Check, null, Modifier.padding(start = 6.dp).size(18.dp), tint = Ink.green)
    }
}

@Composable
internal fun CardsSheet(vm: MainViewModel, onDismiss: () -> Unit) {
    val cards by vm.cards.collectAsStateWithLifecycle()
    val picked by vm.cardFilter.collectAsStateWithLifecycle()
    val amounts by vm.cardAmounts.collectAsStateWithLifecycle()
    val hidden by vm.excludedCards.collectAsStateWithLifecycle()
    val all = amounts.filterKeys { it !in hidden }.values.sum()
    val chosen = if (picked.isEmpty()) all else picked.sumOf { amounts[it] ?: 0L }
    Sheet("Which cards?", onDismiss, note = "Tick one card or several.") {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            OptionRow("All cards", picked.isEmpty(), color = Ink.ink, note = shown(all), multi = true) { vm.selectCard(null) }
            cards.filter { !it.archived || it.cardKey in picked }.sortedByDescending { it.countInSpending }.forEachIndexed { i, c ->
                OptionRow(
                    CardArts.displayName(c) + (c.last4?.takeIf { !c.nickname.isNullOrBlank() }?.let { " ·$it" } ?: "") + if (c.countInSpending) "" else " (not counted)",
                    c.cardKey in picked, color = listColor(i), note = shown(amounts[c.cardKey] ?: 0L), multi = true,
                ) { vm.toggleCard(c.cardKey) }
            }
            if (CardFilter.TYPED in amounts || CardFilter.TYPED in picked) {
                OptionRow("Typed by you", CardFilter.TYPED in picked, color = Ink.muted, note = shown(amounts[CardFilter.TYPED] ?: 0L), multi = true) { vm.toggleCard(CardFilter.TYPED) }
            }
            HeroButton(
                "Show ${if (picked.isEmpty()) "all cards" else if (picked.size == 1) "1 card" else "${picked.size} cards"}, ${shown(chosen)}",
                onDismiss, Modifier.fillMaxWidth().padding(top = 6.dp),
            )
        }
    }
}

@Composable
internal fun CategorySheet(vm: MainViewModel, onDismiss: () -> Unit) {
    val categories by vm.categories.collectAsStateWithLifecycle()
    val chosen by vm.categoryFilter.collectAsStateWithLifecycle()
    val o by vm.overview.collectAsStateWithLifecycle()
    val amounts = o.byCategory.toMap()
    Sheet("Spent on what?", onDismiss) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            OptionRow("Everything", chosen == null, color = Ink.ink, note = shown(o.spentMinor)) { vm.selectCategory(null); onDismiss() }
            categories.sortedByDescending { amounts[it.id] ?: 0L }.forEach { c ->
                OptionRow(c.name, chosen == c.id, color = CategoryStyle.color(c.id), note = shown(amounts[c.id] ?: 0L)) { vm.selectCategory(c.id); onDismiss() }
            }
        }
    }
}

/** Says that a screen shows only part of your data, and shows all of it again with one tap. */
@Composable
internal fun ClearLine(text: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Row(
        modifier.padding(horizontal = Gutter, vertical = 4.dp).fillMaxWidth().heightIn(min = 44.dp).clip(RoundedCornerShape(22.dp)).background(Ink.greenDim)
            .border(1.5.dp, Ink.green, RoundedCornerShape(22.dp)).clickable(role = Role.Button, onClick = onClick).padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(text, style = MaterialTheme.typography.labelLarge, modifier = Modifier.weight(1f))
        Icon(Icons.Rounded.Close, null, Modifier.padding(start = 8.dp).size(18.dp), tint = Ink.text)
    }
}

/** True while the app shows something else than the month we are in. */
internal fun Period.isOther(today: LocalDate = LocalDate.now()): Boolean = !(kind == PeriodKind.MONTH && start?.let(YearMonth::from) == YearMonth.from(today))

/** One period serves the whole app, so every screen says so when it is not this month. */
@Composable
internal fun PeriodNote(period: Period, vm: MainViewModel, modifier: Modifier = Modifier) {
    if (!period.isOther()) return
    val name = period.pillName()
    val dates = period.label()
    ClearLine("${if (name == dates) dates else "$name, $dates"} on every screen. Back to this month", modifier) { vm.thisMonth() }
}
