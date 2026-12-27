package com.uaefinancial.tracker.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.uaefinancial.tracker.parser.ManualEntry
import com.uaefinancial.tracker.parser.Money
import com.uaefinancial.tracker.parser.SmsParser
import com.uaefinancial.tracker.parser.TxnType
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset

/** 3.0 Add: type a spend the way you'd say it, use the full form, or bring messages and statements in. */
@Composable
fun AddScreen(vm: MainViewModel, liveOn: Boolean, onSync: () -> Unit, onStatement: () -> Unit, onLiveToggle: (Boolean) -> Unit) {
    val name by vm.displayName.collectAsStateWithLifecycle()
    val syncing by vm.syncing.collectAsStateWithLifecycle()
    val progress by vm.syncProgress.collectAsStateWithLifecycle()
    val lastSyncAt by vm.lastSyncAt.collectAsStateWithLifecycle()
    var tab by rememberSaveable { mutableIntStateOf(0) }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        HeaderWash { TitleRow("Add a spend", if (name.isBlank()) "What did you buy?" else "What did you buy, ${name.trim()}?") }
        Column(Modifier.padding(Gutter), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                ToneTile(
                    Icons.Rounded.Sync, if (syncing) "Reading…" else "Sync messages",
                    when {
                        syncing -> progress?.takeIf { it.second > 0 }?.let { "${it.first} of ${it.second}" } ?: "Please wait"
                        lastSyncAt == null -> "Not done yet"
                        else -> "Since last time"
                    },
                    Ink.violet, { if (!syncing) onSync() }, Modifier.weight(1f),
                )
                ToneTile(Icons.Outlined.Description, "Check a statement", "PDF from your bank", Color(0xFF2A8FCB), onStatement, Modifier.weight(1f))
            }
            Segments(listOf("Type it", "Full form"), tab, { tab = it })
            if (tab == 0) TypeIt(vm) else FullForm(vm)
            SectionTitle("Recording")
            Panel(Modifier.fillMaxWidth()) {
                SettingSwitchRow("Record new messages automatically", "Reads each bank SMS as it arrives", liveOn, onLiveToggle)
            }
        }
    }
}

@Composable
private fun TypeIt(vm: MainViewModel) {
    var text by rememberSaveable { mutableStateOf("") }
    val categories by vm.categories.collectAsStateWithLifecycle()
    val usuals by vm.usuals.collectAsStateWithLifecycle()
    val entry = remember(text) { vm.previewManual(text) }
    var cat by remember { mutableStateOf<Long?>(null) }
    LaunchedEffect(entry) { cat = entry?.let { vm.previewCategory(it) } }
    fun add() { if (text.isNotBlank() && vm.addManual(text)) text = "" }
    Panel(Modifier.fillMaxWidth()) {
        TextField(
            text, { text = it }, Modifier.fillMaxWidth(), singleLine = true, textStyle = MaterialTheme.typography.titleMedium,
            placeholder = { Text("lunch 45", color = Ink.faint, style = MaterialTheme.typography.titleMedium) },
            label = { Text("Type it like you'd say it") },
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done), keyboardActions = KeyboardActions(onDone = { add() }),
            colors = TextFieldDefaults.colors(
                focusedContainerColor = Color.Transparent, unfocusedContainerColor = Color.Transparent, focusedIndicatorColor = Ink.green, unfocusedIndicatorColor = Ink.green,
            ),
        )
        Row(Modifier.padding(vertical = 12.dp).height(34.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (entry == null) Text("Add an amount, like “lunch 45”", style = MaterialTheme.typography.bodyMedium, color = Ink.muted)
            else {
                Text(fmtMoney(Money.toMinor(entry.amount), entry.currency), style = MaterialTheme.typography.titleLarge, maxLines = 1, softWrap = false)
                val name = when (entry.type) {
                    TxnType.REFUND -> "Refund"
                    TxnType.PAYMENT -> "Card payment"
                    else -> categories.firstOrNull { it.id == cat }?.name ?: "Uncategorised"
                }
                Tag(name, Ink.tone(CategoryStyle.color(cat)))
                Tag("Today", Ink.surfaceHighest)
            }
        }
        HeroButton("Add it", ::add, Modifier.fillMaxWidth(), enabled = entry != null)
        Text("You can add a card with its last 4 digits, another currency, or a refund: “usd 20 netflix #1234”, “refund amazon 50”.", style = MaterialTheme.typography.bodySmall, color = Ink.muted, modifier = Modifier.padding(top = 10.dp))
    }
    if (usuals.isNotEmpty()) {
        SectionTitle("Your usuals")
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            usuals.forEach { u ->
                Column(
                    Modifier.weight(1f).clip(RoundedCornerShape(20.dp)).background(Ink.tone(CategoryStyle.color(u.categoryId)))
                        // Fills the box rather than saving at once: a stray tap must not add a spend.
                        .clickable(role = Role.Button, onClickLabel = "Fill in") { text = "${u.name} ${Money.fromMinor(u.amountMinor).toPlainString()}" }.padding(horizontal = 6.dp, vertical = 12.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Icon(CategoryStyle.icon(u.categoryId), null, Modifier.size(22.dp), tint = Ink.text)
                    Text(u.name, style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 6.dp))
                    Text("${Home.code} ${shownWhole(u.amountMinor)}", style = MaterialTheme.typography.bodySmall, maxLines = 1)
                }
            }
            repeat(4 - usuals.size) { Spacer(Modifier.weight(1f)) }
        }
    }
}

@Composable
private fun Tag(text: String, color: Color) {
    Text(text, style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.clip(RoundedCornerShape(50)).background(color).padding(horizontal = 12.dp, vertical = 5.dp))
}

private val kinds = listOf(
    "Spend" to TxnType.PURCHASE, "Refund" to TxnType.REFUND, "Money in" to TxnType.TRANSFER_IN, "Card payment" to TxnType.PAYMENT, "Money out" to TxnType.TRANSFER_OUT,
)

@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3Api::class)
@Composable
private fun FullForm(vm: MainViewModel) {
    val cards by vm.cards.collectAsStateWithLifecycle()
    val categories by vm.categories.collectAsStateWithLifecycle()
    var amount by rememberSaveable { mutableStateOf("") }
    var currency by rememberSaveable { mutableStateOf(Home.code) }
    var merchant by rememberSaveable { mutableStateOf("") }
    var dayNo by rememberSaveable { mutableLongStateOf(LocalDate.now().toEpochDay()) }
    var cardKey by rememberSaveable { mutableStateOf<String?>(null) }
    var kind by rememberSaveable { mutableIntStateOf(0) }
    var cat by rememberSaveable { mutableStateOf<Long?>(null) }
    var pickingDay by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val day = LocalDate.ofEpochDay(dayNo)
    if (pickingDay) {
        val state = rememberDatePickerState(initialSelectedDateMillis = day.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli())
        DatePickerDialog(
            onDismissRequest = { pickingDay = false },
            confirmButton = { TextButton({ state.selectedDateMillis?.let { dayNo = Instant.ofEpochMilli(it).atZone(ZoneOffset.UTC).toLocalDate().toEpochDay() }; pickingDay = false }) { Text("Use this date") } },
            dismissButton = { TextButton({ pickingDay = false }) { Text("Cancel") } },
        ) { DatePicker(state) }
    }
    Panel(Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(
                currency, { currency = it.filter(Char::isLetter).uppercase().take(3) }, Modifier.weight(0.32f), label = { Text("Currency") }, singleLine = true, shape = RoundedCornerShape(16.dp),
            )
            OutlinedTextField(
                amount, { amount = it; error = null }, Modifier.weight(0.68f), label = { Text("Amount") }, placeholder = { Text("0.00") }, singleLine = true, shape = RoundedCornerShape(16.dp),
                textStyle = MaterialTheme.typography.titleLarge, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), isError = error != null,
            )
        }
        OutlinedTextField(
            merchant, { merchant = it }, Modifier.fillMaxWidth().padding(top = 8.dp), label = { Text("Merchant or description") }, placeholder = { Text("Where was it?") }, singleLine = true, shape = RoundedCornerShape(16.dp),
        )
        SoftButton(if (day == LocalDate.now()) "Today" else day.format(dateFmt), { pickingDay = true }, Modifier.padding(top = 10.dp), icon = Icons.Outlined.CalendarMonth)
        FormLabel("Card or cash")
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Pill("Cash", cardKey == null, { cardKey = null })
            cards.filter { !it.archived }.forEach { c -> Pill(CardArts.displayName(c), cardKey == c.cardKey, { cardKey = c.cardKey }) }
        }
        FormLabel("Kind")
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            kinds.forEachIndexed { i, (n, _) -> Pill(n, kind == i, { kind = i }) }
        }
        FormLabel("Category")
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Pill("Work it out", cat == null, { cat = null })
            categories.forEach { c -> Pill(c.name, cat == c.id, { cat = c.id }, icon = CategoryStyle.icon(c.id), tint = CategoryStyle.color(c.id)) }
        }
        error?.let { Text(it, color = Ink.red, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(top = 10.dp)) }
        HeroButton("Add", {
            val a = SmsParser.parseTyped(amount)
            val type = kinds[kind].second
            when {
                a == null || a.signum() <= 0 -> error = "Enter an amount, like 45 or 45.50."
                !com.uaefinancial.tracker.parser.Currencies.isCode(currency) -> error = "“$currency” isn't a currency code. Try ${Home.code} or USD."
                type == TxnType.PAYMENT && cardKey == null -> error = "Choose the card you paid."
                else -> {
                    vm.addForm(ManualEntry(merchant.trim().ifBlank { kinds[kind].first }, a, currency, null, type), cardKey, cat, day)
                    amount = ""; merchant = ""; cat = null; error = null
                }
            }
        }, Modifier.fillMaxWidth().padding(top = 16.dp))
    }
}

@Composable
private fun FormLabel(text: String) = Text(text, style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = 16.dp, bottom = 8.dp))
