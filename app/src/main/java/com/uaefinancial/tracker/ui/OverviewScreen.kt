package com.uaefinancial.tracker.ui

import com.uaefinancial.tracker.parser.SmsParser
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Repeat
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.uaefinancial.tracker.core.Bucket
import com.uaefinancial.tracker.core.TimePoint
import com.uaefinancial.tracker.data.CategoryEntity
import com.uaefinancial.tracker.data.FxRateEntity
import com.uaefinancial.tracker.data.GoalEntity
import com.uaefinancial.tracker.parser.Money
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.util.Locale

private val shortMonth = DateTimeFormatter.ofPattern("MMM", Locale.ENGLISH)
private val dayMonth = DateTimeFormatter.ofPattern("d MMM", Locale.ENGLISH)
private val weekdayDayMonth = DateTimeFormatter.ofPattern("EEE, d MMM", Locale.ENGLISH)
private val monthYearShort = DateTimeFormatter.ofPattern("MMM yy", Locale.ENGLISH)

/** Axis label and tooltip for a timeline bucket. */
fun TimePoint.toChartPoint(bucket: Bucket): ChartPoint = when (bucket) {
    Bucket.DAY -> ChartPoint(start.format(dayMonth), start.format(weekdayDayMonth), amountMinor)
    Bucket.WEEK -> ChartPoint(start.format(dayMonth), "Week of " + start.format(dayMonth), amountMinor)
    Bucket.MONTH -> ChartPoint(start.format(monthYearShort), start.format(monthFmt), amountMinor)
}

/** AED 12.3K style for tight spaces (full amounts elsewhere). */
fun fmtCompactMoney(minor: Long): String =
    if (kotlin.math.abs(minor) < 100_000_00) fmtMoney(minor).substringBeforeLast('.') else Home.code + " " + fmtCompact(minor)

@Composable
fun Muted(text: String, modifier: Modifier = Modifier) {
    Text(text, modifier = modifier, style = MaterialTheme.typography.bodyMedium, color = Ink.muted)
}

// ================================================================ savings goals (Phase 4)

@Composable
internal fun GoalsSection(goals: List<GoalEntity>, onSave: (GoalEntity) -> Unit, onDelete: (Long) -> Unit) {
    var editing by remember { mutableStateOf<GoalEntity?>(null) }
    var adding by remember { mutableStateOf(false) }
    var contributing by remember { mutableStateOf<GoalEntity?>(null) }

    if (adding || editing != null) {
        GoalDialog(editing, onSave = { onSave(it); adding = false; editing = null }, onDismiss = { adding = false; editing = null })
    }
    contributing?.let { g ->
        AmountDialog(
            title = "Add to \"${g.name}\"",
            onDone = { minor -> onSave(g.copy(savedMinor = (g.savedMinor + minor).coerceAtLeast(0))); contributing = null },
            onDismiss = { contributing = null },
        )
    }

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Savings goals", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
            TextButton(onClick = { adding = true }) { Text("Add goal") }
        }
        if (goals.isEmpty()) Muted("Set a target and log what you put aside.")
        goals.forEach { g ->
            val frac = if (g.targetMinor > 0) g.savedMinor.toFloat() / g.targetMinor else 0f
            Panel(Modifier.fillMaxWidth(), padding = PaddingValues(14.dp)) {
                Column {
                    Row {
                        Text(g.name, fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f))
                        Text("${(frac * 100).toInt()}%", fontWeight = FontWeight.SemiBold, color = Ink.green)
                    }
                    ShareBar(frac, Ink.green)
                    val remaining = (g.targetMinor - g.savedMinor).coerceAtLeast(0)
                    val perMonth = g.targetDateEpochDay?.let { d ->
                        val months = java.time.temporal.ChronoUnit.MONTHS.between(YearMonth.now(), YearMonth.from(LocalDate.ofEpochDay(d))).coerceAtLeast(1)
                        " · about ${fmtMoney(remaining / months)} a month to reach it by ${fmtEpochDay(d)}"
                    } ?: ""
                    Text(
                        "${fmtMoney(g.savedMinor)} of ${fmtMoney(g.targetMinor)}$perMonth",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        TextButton(onClick = { contributing = g }) { Text("Add money") }
                        TextButton(onClick = { editing = g }) { Text("Edit") }
                        TextButton(onClick = { onDelete(g.id) }) { Text("Delete") }
                    }
                }
            }
        }
    }
}

@Composable
private fun GoalDialog(existing: GoalEntity?, onSave: (GoalEntity) -> Unit, onDismiss: () -> Unit) {
    var name by remember { mutableStateOf(existing?.name ?: "") }
    var target by remember { mutableStateOf(existing?.targetMinor?.let { Money.fromMinor(it).toPlainString() } ?: "") }
    var saved by remember { mutableStateOf(existing?.savedMinor?.let { Money.fromMinor(it).toPlainString() } ?: "0") }
    var date by remember { mutableStateOf(existing?.targetDateEpochDay?.let { LocalDate.ofEpochDay(it).toString() } ?: "") }
    var error by remember { mutableStateOf<String?>(null) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (existing == null) "New savings goal" else "Edit goal") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(name, { name = it }, label = { Text("Name") }, singleLine = true)
                OutlinedTextField(target, { target = it }, label = { Text("Target (${Home.code})") }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal))
                OutlinedTextField(saved, { saved = it }, label = { Text("Saved so far (${Home.code})") }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal))
                OutlinedTextField(date, { date = it }, label = { Text("Target date (YYYY-MM-DD, optional)") }, singleLine = true)
                error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                val t = SmsParser.parseTyped(target)
                val s = SmsParser.parseTyped(saved.ifBlank { "0" })
                val d = date.trim().takeIf { it.isNotEmpty() }?.let { runCatching { LocalDate.parse(it) }.getOrNull() }
                when {
                    name.isBlank() -> error = "Give it a name"
                    t == null || t.signum() <= 0 -> error = "Enter a target amount"
                    s == null -> error = "Saved amount isn't a number"
                    date.isNotBlank() && d == null -> error = "Date must look like 2027-06-30"
                    else -> onSave(
                        (existing ?: GoalEntity(name = "", targetMinor = 0, savedMinor = 0, targetDateEpochDay = null, createdAt = System.currentTimeMillis()))
                            .copy(name = name.trim(), targetMinor = Money.toMinor(t), savedMinor = Money.toMinor(s), targetDateEpochDay = d?.toEpochDay()),
                    )
                }
            }) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

@Composable
private fun AmountDialog(title: String, onDone: (Long) -> Unit, onDismiss: () -> Unit) {
    var text by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            OutlinedTextField(
                text, { text = it }, label = { Text("Amount (${Home.code}, use - to take out)") }, singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Text),
            )
        },
        confirmButton = {
            TextButton(onClick = { SmsParser.parseTyped(text)?.let { onDone(Money.toMinor(it)) } }) { Text("Add") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

// ================================================================ category picker (Phase 3 learning)

@Composable
fun CategoryPickerDialog(
    merchant: String,
    current: Long?,
    categories: List<CategoryEntity>,
    onPick: (Long, Boolean) -> Unit,
    onCreate: (String, Boolean) -> Unit,
    onDismiss: () -> Unit,
    applyLabel: String? = null,
) {
    var selected by remember { mutableStateOf(current) }
    var applyAll by remember { mutableStateOf(true) }
    var newName by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Category") },
        text = {
            LazyColumn(Modifier.height(420.dp)) {
                items(categories, key = { it.id }) { c ->
                    Row(Modifier.fillMaxWidth().clickable { selected = c.id }, verticalAlignment = Alignment.CenterVertically) {
                        RadioButton(selected = selected == c.id, onClick = { selected = c.id })
                        Text(c.name)
                    }
                }
                item {
                    OutlinedTextField(newName, { newName = it }, label = { Text("…or a new category") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                }
                item {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(checked = applyAll, onCheckedChange = { applyAll = it })
                        Text(applyLabel ?: "Apply to all \"${merchant.take(28)}\" (past and future)", style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                val sel = selected
                when {
                    newName.isNotBlank() -> onCreate(newName, applyAll)
                    sel != null -> onPick(sel, applyAll)
                    else -> onDismiss()
                }
            }) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

// ================================================================ exchange rates (Phase 4)

/**
 * Exchange rates as "1 unit = x in your home currency". [inHome] turns a currency into that rate (the stored rates are
 * against AED, which stays the app's pivot); [onSave] takes a rate in the home currency.
 */
@Composable
fun RatesScreen(rates: List<FxRateEntity>, inHome: (String) -> String?, onSave: (String, String) -> Unit) {
    var newCur by rememberSaveable { mutableStateOf("") }
    var newRate by rememberSaveable { mutableStateOf("") }
    val home = Home.code
    // AED is listed too when your home currency isn't AED (it's the pivot, so it has no row of its own in the table).
    val codes = remember(rates, home) {
        (rates.map { it.currency } + com.uaefinancial.tracker.parser.Currencies.PIVOT).distinct().filter { it != home }.sorted()
    }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item {
            Text(
                "1 unit of each currency in $home. Changing a rate recalculates the $home amount of every past transaction.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        items(codes, key = { it }) { code ->
            val current = remember(rates, home, code) { inHome(code) ?: "" }
            var text by rememberSaveable(code, current) { mutableStateOf(current) }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(code, modifier = Modifier.width(56.dp), fontWeight = FontWeight.Medium)
                OutlinedTextField(
                    text, { text = it }, singleLine = true, modifier = Modifier.weight(1f),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                )
                TextButton(onClick = { onSave(code, text) }, enabled = text != current) { Text("Save") }
            }
        }
        item {
            HorizontalDivider()
            Text("Add a currency", style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = 8.dp))
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(newCur, { newCur = it.uppercase().take(3) }, label = { Text("Code") }, singleLine = true, modifier = Modifier.width(96.dp))
                OutlinedTextField(
                    newRate, { newRate = it }, label = { Text("$home per unit") }, singleLine = true, modifier = Modifier.weight(1f),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                )
                TextButton(onClick = { if (newCur.length == 3) { onSave(newCur, newRate); newCur = ""; newRate = "" } }) { Text("Add") }
            }
        }
    }
}

// ================================================================ app lock (Phase 2)

@Composable
fun SetPinDialog(onSet: (String) -> Unit, onDismiss: () -> Unit) {
    var pin by remember { mutableStateOf("") }
    var again by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Set a PIN") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    pin, { pin = it.filter(Char::isDigit).take(8) }, label = { Text("PIN (4–8 digits)") }, singleLine = true,
                    visualTransformation = PasswordVisualTransformation(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                )
                OutlinedTextField(
                    again, { again = it.filter(Char::isDigit).take(8) }, label = { Text("Repeat PIN") }, singleLine = true,
                    visualTransformation = PasswordVisualTransformation(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                )
                error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                error = when {
                    pin.length < 4 -> "Use at least 4 digits"
                    pin != again -> "The PINs don't match"
                    else -> { onSet(pin); null }
                }
            }) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

/** Wraps the whole UI: shows the lock screen while locked. */
@Composable
fun AppLockGate(vm: MainViewModel, onBiometric: (() -> Unit)?, content: @Composable () -> Unit) {
    val locked by vm.locked.collectAsStateWithLifecycle()
    if (!locked) {
        content()
        return
    }
    var pin by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(Unit) { onBiometric?.invoke() }
    Surface(Modifier.fillMaxSize()) {
        Column(
            Modifier.fillMaxSize().padding(32.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Icon(Icons.Filled.Lock, contentDescription = null)
            Spacer(Modifier.height(12.dp))
            Text("Fils is locked", style = MaterialTheme.typography.titleLarge)
            Spacer(Modifier.height(20.dp))
            OutlinedTextField(
                pin, { pin = it.filter(Char::isDigit).take(8); error = null }, label = { Text("PIN") }, singleLine = true,
                visualTransformation = PasswordVisualTransformation(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
            )
            error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            Spacer(Modifier.height(12.dp))
            Button(onClick = { if (!vm.unlockWithPin(pin)) { error = "Wrong PIN"; pin = "" } }) { Text("Unlock") }
            if (onBiometric != null) {
                OutlinedButton(onClick = onBiometric, modifier = Modifier.padding(top = 8.dp)) { Text("Use fingerprint / face") }
            }
        }
    }
}
