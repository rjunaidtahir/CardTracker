package com.uaefinancial.tracker.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.uaefinancial.tracker.core.ToPay
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

private val monthOnly = DateTimeFormatter.ofPattern("MMM", Locale.ENGLISH)

/** 3.0 Plan. [startTab]: 0 Coming up, 1 Budgets, 2 Fixed, 3 Recurring, 4 Goals. */
@Composable
fun PlanScreen(vm: MainViewModel, startTab: Int, onBack: () -> Unit, onOpenCard: (String) -> Unit, onCards: () -> Unit) {
    var tab by rememberSaveable { mutableIntStateOf(startTab) }
    SubPage("Your plan", "What's coming, and what you set aside.", onBack) {
        Column(Modifier.fillMaxSize()) {
            Segments(listOf("Coming up", "Budgets", "Fixed", "Recurring", "Goals"), tab, { tab = it }, Modifier.padding(horizontal = Gutter, vertical = 12.dp))
            if (tab == 2) FixedPaymentsScreen(vm)
            else Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = Gutter).padding(bottom = 28.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                when (tab) {
                    0 -> ComingUp(vm, onOpenCard, onCards) { tab = 2 }
                    1 -> BudgetsTab(vm)
                    3 -> RecurringList(vm)
                    else -> { val goals by vm.goals.collectAsStateWithLifecycle(); GoalsSection(goals, onSave = { vm.saveGoal(it) }, onDelete = { vm.deleteGoal(it) }) }
                }
            }
        }
    }
}

@Composable
private fun ComingUp(vm: MainViewModel, onOpenCard: (String) -> Unit, onCards: () -> Unit, onFixed: () -> Unit) {
    val items by vm.toPay.collectAsStateWithLifecycle()
    val today = LocalDate.now()
    val (cards, fixed) = items.partition { it.id.startsWith("card:") }
    HeroPanel(
        "Still to pay", "${Home.code} ${shownWhole(ToPay.totalMinor(items))}",
        if (items.isEmpty()) "Nothing waiting." else "Cards ${shownWhole(cards.sumOf { it.amountMinor })} and fixed ${shownWhole(fixed.sumOf { it.amountMinor })}",
    )
    if (items.isEmpty()) EmptyNote("All clear", "Card statements appear here when your bank sends one. Add rent, school fees or a loan under Fixed.", action = "Add a fixed payment", onAction = onFixed)
    items.forEach { i ->
        val left = ToPay.daysLeft(i, today)
        val isCard = i.id.startsWith("card:")
        Panel(Modifier.fillMaxWidth(), onClick = { if (isCard) onOpenCard(i.id.removePrefix("card:")) else onFixed() }, padding = PaddingValues(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                DateBlock("${i.due.dayOfMonth}", i.due.format(monthOnly), dark = false)
                Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                    Text(i.name, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    val whenText = when { left < 0 -> "${-left} days late"; left == 0L -> "due today"; left == 1L -> "due tomorrow"; else -> "due in $left days" }
                    Text(
                        (if (isCard) whenText.replaceFirstChar { it.uppercase() } else "Fixed payment, $whenText") + (i.minimumMinor?.let { ". Minimum ${shownAmount(it)}" } ?: ""),
                        style = MaterialTheme.typography.bodySmall, color = if (left < 0) Ink.red else Ink.muted,
                    )
                }
                Text(i.original.takeIf { !Home.hidden } ?: shownAmount(i.amountMinor), style = MaterialTheme.typography.titleMedium)
            }
        }
    }
    SoftButton("All cards", onCards, Modifier.fillMaxWidth())
}

@Composable
private fun BudgetsTab(vm: MainViewModel) {
    val status by vm.budgetStatus.collectAsStateWithLifecycle()
    val limits by vm.budgetLimits.collectAsStateWithLifecycle()
    val categories by vm.categories.collectAsStateWithLifecycle()
    var editing by remember { mutableStateOf(false) }
    if (editing) BudgetDialog(categories, limits, onSave = { vm.saveBudgets(it) }, onDismiss = { editing = false })
    val names = categories.associate { it.id to it.name }
    if (status.isNotEmpty()) BudgetJars(status, names) { editing = true }
    BudgetsPanel(status, names, onEdit = { editing = true })
    HeroButton("Set budgets", { editing = true }, Modifier.fillMaxWidth())
}

/** Monthly payments Fils noticed, each as a ticket with a way to track it. */
@Composable
internal fun RecurringList(vm: MainViewModel) {
    val o by vm.overview.collectAsStateWithLifecycle()
    val fixed by vm.fixedPayments.collectAsStateWithLifecycle()
    val categories by vm.categories.collectAsStateWithLifecycle()
    val cards by vm.cards.collectAsStateWithLifecycle()
    val names = categories.associate { it.id to it.name }
    val cardNames = cards.associate { it.cardKey to CardArts.displayName(it) }
    if (o.recurring.isEmpty()) { EmptyNote("None found yet", "A payment shows here after 3 roughly monthly charges."); return }
    o.recurring.forEach { r ->
        val cat = r.categoryId?.let { names[it] }
        // Generic texts ("Account debit", "Transfer to ·2001") read better with the category you gave them.
        val generic = r.merchantKey.startsWith("ACCOUNT DEBIT") || r.merchantKey.startsWith("TRANSFER") || r.merchantKey.startsWith("PAYMENT TO")
        val tracked = fixed.any { it.cardKey == r.cardKey && kotlin.math.abs(it.amountMinor - r.averageMinor) * 20 <= r.averageMinor }
        Ticket(
            r, title = if (generic && cat != null) cat else r.merchant,
            note = "${r.occurrences} times" + (r.cardKey?.let { ", " + (cardNames[it] ?: it) } ?: "") + if (tracked) ". In fixed payments" else "",
            action = if (tracked) null else "Track as fixed payment", onAction = { vm.trackRecurring(r) },
        )
    }
    Box(Modifier.padding(horizontal = 4.dp)) {
        Text("Tip: give a bank-account debit a category (Activity, tap it, Change) and it is recognised here by its amount.", style = MaterialTheme.typography.bodySmall, color = Ink.muted)
    }
}
