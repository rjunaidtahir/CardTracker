package com.uaefinancial.tracker.ui

import com.uaefinancial.tracker.toJava
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.material.icons.filled.DragHandle
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import androidx.compose.foundation.border
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.material.icons.filled.NorthEast
import androidx.compose.material.icons.filled.SouthWest
import androidx.compose.material3.SwitchDefaults
import com.uaefinancial.tracker.core.Period
import com.uaefinancial.tracker.core.PeriodKind
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.uaefinancial.tracker.core.DueState
import com.uaefinancial.tracker.core.Utilisation
import com.uaefinancial.tracker.data.CardDue
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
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
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.uaefinancial.tracker.data.CardEntity
import com.uaefinancial.tracker.data.InstalmentPlanEntity
import com.uaefinancial.tracker.data.StatementEntity
import com.uaefinancial.tracker.data.CategoryEntity
import com.uaefinancial.tracker.data.CardTypes
import com.uaefinancial.tracker.data.TransactionEntity
import com.uaefinancial.tracker.parser.CardType
import com.uaefinancial.tracker.parser.Money
import com.uaefinancial.tracker.parser.TxnType
import java.text.DecimalFormat
import java.text.DecimalFormatSymbols
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

// ---------------------------------------------------------------- formatting

// DecimalFormat isn't thread-safe and fmtMoney is also used by the widget and reminder worker.
private val moneyFmt = ThreadLocal.withInitial { DecimalFormat("#,##0.00", DecimalFormatSymbols(Locale.ENGLISH)) }
private val wholeFmt = ThreadLocal.withInitial { DecimalFormat("#,##0", DecimalFormatSymbols(Locale.ENGLISH)) }

/**
 * Your home currency, as the screens see it: every amount is totalled and shown in it. Reading it in a screen redraws
 * the screen when you change it (More → Currency and export).
 */
object Home {
    var code: String by androidx.compose.runtime.mutableStateOf(com.uaefinancial.tracker.parser.SmsParser.homeCurrency)

    /** The eye on Home. Only what the screens draw is hidden ([shown]); notifications, reports and the widget are not. */
    var hidden: Boolean by androidx.compose.runtime.mutableStateOf(false)
}

private const val DOTS = "••••"

/** "AED 1,234.56" on a screen, or dots while amounts are hidden. */
fun shown(minor: Long, currency: String = Home.code): String = if (Home.hidden) "$currency $DOTS" else fmtMoney(minor, currency)

/** "1,234.56" on a screen, or dots while amounts are hidden. */
fun shownAmount(minor: Long, currency: String = Home.code): String = if (Home.hidden) DOTS else fmtAmount(minor, currency)

/** "1,235": the big figures and tiles, rounded to whole units. */
fun shownWhole(minor: Long): String = if (Home.hidden) DOTS else wholeFmt.get()!!.format(Money.fromMinor(minor).toJava())

/** [shownWhole], with the code in front when it is not your own currency. */
fun shownWhole(minor: Long, currency: String): String = if (currency == Home.code) shownWhole(minor) else "$currency ${shownWhole(minor)}"

fun fmtMoney(minor: Long, currency: String = Home.code) = "$currency ${fmtAmount(minor, currency)}"

/** 1,234.56 without a currency (whole numbers for currencies without cents, like JPY or IDR). */
fun fmtAmount(minor: Long, currency: String = Home.code): String {
    val f = if (currency in com.uaefinancial.tracker.parser.Currencies.noDecimals) wholeFmt else moneyFmt
    return f.get()!!.format(Money.fromMinor(minor).toJava())
}

private val dateTimeFmt = DateTimeFormatter.ofPattern("d MMM, HH:mm", Locale.ENGLISH)
val dateFmt: DateTimeFormatter = DateTimeFormatter.ofPattern("d MMM yyyy", Locale.ENGLISH)
val monthFmt: DateTimeFormatter = DateTimeFormatter.ofPattern("MMMM yyyy", Locale.ENGLISH)
fun fmtDateTime(ms: Long): String = Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault()).format(dateTimeFmt)
fun fmtEpochDay(day: Long): String = LocalDate.ofEpochDay(day).format(dateFmt)

private fun typeLabel(t: String) = when (t) {
    CardTypes.DEBIT -> "Debit card"
    CardTypes.ACCOUNT -> "Bank account"
    else -> "Credit card"
}

// ---------------------------------------------------------- transactions

private val dayHeaderFmt = DateTimeFormatter.ofPattern("EEE, d MMM yyyy", Locale.ENGLISH)
private val timeFmt = DateTimeFormatter.ofPattern("HH:mm", Locale.ENGLISH)

/** Bank account view: Net on top, then Money in / Money out as two equal tiles (readable on any width). */
@Composable
internal fun AccountSummary(account: CardEntity, txns: List<TransactionEntity>) {
    val moneyIn = txns.filter { it.type == TxnType.TRANSFER_IN.name || it.type == TxnType.REFUND.name }.sumOf { it.amountAedMinor ?: 0L }
    val moneyOut = txns.filter { it.type == TxnType.TRANSFER_OUT.name || it.type == TxnType.PURCHASE.name }.sumOf { it.amountAedMinor ?: 0L }
    val net = moneyIn - moneyOut
    val spend = spendingTotal(txns, emptySet())
    Panel(Modifier.fillMaxWidth()) {
        Eyebrow("Net · ${CardArts.displayName(account)}")
        Text(
            (if (net >= 0) "+" else "−") + shown(kotlin.math.abs(net)),
            style = MaterialTheme.typography.headlineMedium,
            color = if (net >= 0) Ink.green else Ink.red,
            maxLines = 1,
        )
        Spacer(Modifier.height(12.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            FlowTile("Money in", moneyIn, Icons.Filled.SouthWest, Ink.green, Modifier.weight(1f))
            FlowTile("Money out", moneyOut, Icons.Filled.NorthEast, Ink.violet, Modifier.weight(1f))
        }
        Spacer(Modifier.height(10.dp))
        Text(
            "${txns.size} transactions · " + if (account.countInSpending) "counted as spending: ${shown(spend)}"
            else "not counted in spending",
            style = MaterialTheme.typography.bodySmall,
            color = Ink.muted,
        )
    }
}

@Composable
private fun FlowTile(label: String, minor: Long, icon: androidx.compose.ui.graphics.vector.ImageVector, color: androidx.compose.ui.graphics.Color, modifier: Modifier) {
    Column(
        modifier.clip(RoundedCornerShape(16.dp)).background(color.copy(alpha = 0.10f)).border(1.dp, color.copy(alpha = 0.30f), RoundedCornerShape(16.dp)).padding(12.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(icon, null, Modifier.size(14.dp), tint = color)
            Spacer(Modifier.width(6.dp))
            Eyebrow(label, color = color)
        }
        Spacer(Modifier.height(4.dp))
        val text = shown(minor)
        Text(
            text, style = if (text.length <= 13) MaterialTheme.typography.titleMedium else MaterialTheme.typography.titleSmall,
            color = Ink.text, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
internal fun TransactionRow(
    vm: MainViewModel,
    t: TransactionEntity,
    counted: Boolean,
    categories: List<CategoryEntity>,
    catNames: Map<Long, String>,
    cardNames: Map<String, String>,
    flags: List<com.uaefinancial.tracker.core.Checks.Flag> = emptyList(),
    showIcon: Boolean = true,
    /** 0..1: how much of the row the category colour fills (its size against the biggest spend shown). */
    fill: Float = 0f,
    startOpen: Boolean = false,
) {
    var expanded by remember { mutableStateOf(startOpen) }
    var picking by remember { mutableStateOf(false) }
    if (picking) {
        CategoryPickerDialog(
            merchant = t.merchant,
            applyLabel = if (com.uaefinancial.tracker.parser.CategoryRules.isAmountSpecific(t.merchant, t.txnType()))
                "Apply to every \"${t.merchant.take(24)}\" of ${shown(t.amountMinor, t.currency)} (past and future)" else null,
            current = t.categoryId,
            categories = categories,
            onPick = { id, all -> vm.setCategory(t, id, all); picking = false },
            onCreate = { name, all -> vm.addCategoryAndSet(t, name, all); picking = false },
            onDismiss = { picking = false },
        )
    }
    val spendType = t.type == TxnType.PURCHASE.name || t.type == TxnType.REFUND.name
    // Money leaving an account (transfers, EMIs by transfer) can be given a category too.
    val canCategorise = spendType || t.type == TxnType.TRANSFER_OUT.name || t.type == TxnType.TRANSFER_IN.name
    var raw by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(expanded) { if (expanded && raw == null && t.smsId != null) raw = vm.rawSms(t.smsId) }
    val (icon, color) = t.visual()

    // Refunds and money that only moves are drawn as an outline: they are not spending.
    val quiet = t.type != TxnType.PURCHASE.name
    val shape = RoundedCornerShape(20.dp)
    val dash = Ink.faint
    val tone = Ink.tone(color)
    val look = when {
        expanded -> Modifier.raised(shape, 6.dp).clip(shape).background(Ink.surface).outlined(shape)
        quiet -> Modifier.clip(shape).drawBehind {
            drawRoundRect(
                dash.copy(alpha = 0.6f), cornerRadius = androidx.compose.ui.geometry.CornerRadius(20.dp.toPx()),
                style = androidx.compose.ui.graphics.drawscope.Stroke(1.5.dp.toPx(), pathEffect = androidx.compose.ui.graphics.PathEffect.dashPathEffect(floatArrayOf(6.dp.toPx(), 5.dp.toPx()))),
            )
        }
        else -> Modifier.raised(shape, 6.dp).clip(shape).background(Ink.surface).outlined(shape).drawBehind {
            if (fill > 0f) drawRoundRect(tone, size = androidx.compose.ui.geometry.Size(size.width * fill.coerceIn(0.06f, 1f), size.height), cornerRadius = androidx.compose.ui.geometry.CornerRadius(20.dp.toPx()))
        }
    }
    Column(
        Modifier.fillMaxWidth().padding(start = if (showIcon) 0.dp else 8.dp, end = if (showIcon) 0.dp else 12.dp, top = 4.dp, bottom = 4.dp)
            .then(look).clickable { expanded = !expanded }.padding(horizontal = 14.dp, vertical = 11.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (showIcon) {
                IconBadge(icon, if (counted) color else Ink.faint, 36.dp)
                Spacer(Modifier.width(10.dp))
            }
            Column(Modifier.weight(1f)) {
                Text(t.merchant, style = MaterialTheme.typography.titleSmall, color = if (quiet) Ink.muted else Ink.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                val card = t.cardKey?.let { cardNames[it] ?: it } ?: if (t.cardLast4 != null) "${t.bank} ·${t.cardLast4}" else t.bank
                val kind = when (t.type) {
                    TxnType.REFUND.name -> "Refund"
                    TxnType.PAYMENT.name -> "Card payment"
                    TxnType.TRANSFER_IN.name -> "Money in"
                    TxnType.TRANSFER_OUT.name -> if (t.counterpartyKey != null) "Card payment" else "Money out"
                    else -> null
                }
                val first = when {
                    t.type == TxnType.PURCHASE.name -> t.categoryId?.let { catNames[it] } ?: "Uncategorised"
                    (t.type == TxnType.TRANSFER_OUT.name || t.type == TxnType.TRANSFER_IN.name) && t.categoryId != null -> "${catNames[t.categoryId] ?: ""} · ${kind ?: ""}"
                    else -> kind ?: ""
                }
                val tags = listOfNotNull(first.ifBlank { null }, card, if (t.source == "MANUAL") "typed" else null, if (t.inferred) "from standing instruction" else null, if (!counted) "not counted" else null)
                Text(tags.joinToString(", "), style = MaterialTheme.typography.bodySmall, color = Ink.muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (flags.isNotEmpty()) {
                    Text(
                        "⚠ Check this: " + when (flags.first().kind) {
                            com.uaefinancial.tracker.core.Checks.Kind.BALANCE -> if (t.checkNote != null && flags.first().message == t.checkNote) "amount not in the message" else "balance doesn't add up"
                            com.uaefinancial.tracker.core.Checks.Kind.DUPLICATE -> "possible duplicate"
                            com.uaefinancial.tracker.core.Checks.Kind.UNUSUAL -> "unusually large"
                            com.uaefinancial.tracker.core.Checks.Kind.RESIDUAL -> "a small amount is unaccounted for"
                            com.uaefinancial.tracker.core.Checks.Kind.INCOMPLETE -> "incomplete reading"
                        },
                        style = MaterialTheme.typography.labelSmall.copy(letterSpacing = 0.sp), color = Ink.amber, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            Spacer(Modifier.width(10.dp))
            Column(horizontalAlignment = Alignment.End) {
                val out = t.type == TxnType.PURCHASE.name || t.type == TxnType.TRANSFER_OUT.name
                val amtColor = when {
                    !counted -> Ink.muted
                    out -> Ink.text
                    else -> Ink.green
                }
                // Home-currency amounts without the currency (everything is in it unless shown), so the row stays on one line.
                val amountText = if (t.currency == Home.code) shownAmount(t.amountMinor) else shown(t.amountMinor, t.currency)
                Text((if (out) "−" else "+") + amountText, color = amtColor, style = MaterialTheme.typography.titleMedium, maxLines = 1, softWrap = false)
                Text(
                    if (t.currency != Home.code) (t.amountAedMinor?.let { "≈ " + shown(it) } ?: "no rate")
                    else Instant.ofEpochMilli(t.timestamp).atZone(ZoneId.systemDefault()).format(timeFmt),
                    style = MaterialTheme.typography.labelSmall.copy(letterSpacing = 0.sp),
                    color = Ink.faint,
                    maxLines = 1,
                    softWrap = false,
                )
            }
        }
        if (expanded) {
            Spacer(Modifier.height(8.dp))
            HorizontalDivider(color = Ink.border)
            Spacer(Modifier.height(6.dp))
            Text(fmtDateTime(t.timestamp) + " · " + t.bank, style = MaterialTheme.typography.bodySmall, color = Ink.muted)
            t.availableLimitMinor?.let { Text("Available limit/balance after: ${shown(it)}", style = MaterialTheme.typography.bodySmall, color = Ink.muted) }
            if (flags.isNotEmpty()) {
                Column(
                    Modifier.fillMaxWidth().padding(vertical = 6.dp).clip(RoundedCornerShape(12.dp)).background(Ink.bg).padding(10.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    flags.forEach { Text("⚠ " + it.message, style = MaterialTheme.typography.bodySmall, color = Ink.amber) }
                    Text("Nothing was changed. If it's right, tap It's correct to clear the mark; if not, fix or delete it.", style = MaterialTheme.typography.bodySmall, color = Ink.faint)
                    TextButton(onClick = { vm.dismissCheck(t.id) }) { Text("It's correct") }
                }
            }
            if (canCategorise) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        "Category: ${t.categoryId?.let { catNames[it] } ?: "none"}" + if (t.categoryUserSet) " (set by you)" else "",
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(onClick = { picking = true }) { Text("Change") }
                }
            }
            when {
                t.ruleId?.startsWith("auto-") == true -> Text("Read by the smart reader: check it looks right.", style = MaterialTheme.typography.bodySmall, color = Ink.faint)
                t.inferred -> Text(com.uaefinancial.tracker.data.Repository.SI_PLACED_NOTE + " If the debit message arrives later, it replaces this.", style = MaterialTheme.typography.bodySmall, color = Ink.faint)
                t.ruleId == com.uaefinancial.tracker.data.Repository.FIX_RULE -> Text("Your fix from Needs review.", style = MaterialTheme.typography.bodySmall, color = Ink.faint)
                t.ruleId == com.uaefinancial.tracker.parser.LearnedFormats.RULE_ID -> Text("Read like a similar message you fixed.", style = MaterialTheme.typography.bodySmall, color = Ink.faint)
            }
            raw?.let {
                SelectionContainer {
                    Text(
                        it, style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace, color = Ink.muted,
                        modifier = Modifier.padding(top = 6.dp).clip(RoundedCornerShape(10.dp)).background(Ink.bg).padding(10.dp),
                    )
                }
            }
            TextButton(onClick = { vm.deleteTransaction(t) }) { Text("Delete", color = Ink.red) }
        }
    }
}

// ----------------------------------------------------------------- cards tab

/**
 * Drag-to-reorder list. Rows have a fixed height, so a row swaps with its neighbour once it has been
 * dragged more than half a row. The new order is saved when you let go.
 */
@Composable
internal fun ArrangeCards(cards: List<CardEntity>, onReorder: (List<String>) -> Unit, onToggle: (String, Boolean) -> Unit) {
    val byKey = cards.associateBy { it.cardKey }
    val order = remember(cards.map { it.cardKey }) { mutableStateListOf<String>().apply { addAll(cards.map { it.cardKey }) } }
    var dragging by remember { mutableStateOf<String?>(null) }
    var offset by remember { mutableFloatStateOf(0f) }
    val density = LocalDensity.current
    val rowPx = with(density) { (64.dp + 8.dp).toPx() }
    Column {
        order.forEach { k ->
            val c = byKey[k] ?: return@forEach
            key(k) {
                val art = CardArts.forCard(c)
                val isDragged = dragging == k
                Row(
                    Modifier
                        .zIndex(if (isDragged) 1f else 0f)
                        .graphicsLayer {
                            translationY = if (isDragged) offset else 0f
                            shadowElevation = if (isDragged) 16f else 0f
                            scaleX = if (isDragged) 1.02f else 1f
                            scaleY = if (isDragged) 1.02f else 1f
                        }
                        .fillMaxWidth()
                        .height(64.dp)
                        .clip(RoundedCornerShape(16.dp))
                        .background(if (isDragged) Ink.surfaceHighest else Ink.surface)
                        .border(1.dp, if (isDragged) Ink.green else Ink.border, RoundedCornerShape(16.dp))
                        .padding(horizontal = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    CardThumb(c, 56.dp, 36.dp)
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(CardArts.displayName(c), style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text("${c.bank} · •••• ${c.last4 ?: "----"}", style = MaterialTheme.typography.bodySmall, color = Ink.muted)
                    }
                    Switch(checked = c.countInSpending, onCheckedChange = { onToggle(k, it) })
                    Icon(
                        Icons.Filled.DragHandle, "Drag to move",
                        tint = if (isDragged) Ink.green else Ink.muted,
                        modifier = Modifier
                            .size(44.dp)
                            .padding(10.dp)
                            .pointerInput(k, order) {
                                detectDragGestures(
                                    onDragStart = { dragging = k; offset = 0f },
                                    onDragEnd = { dragging = null; offset = 0f; onReorder(order.toList()) },
                                    onDragCancel = { dragging = null; offset = 0f; onReorder(order.toList()) },
                                ) { change, amount ->
                                    change.consume()
                                    offset += amount.y
                                    val i = order.indexOf(k)
                                    if (i < 0) return@detectDragGestures
                                    if (offset > rowPx / 2 && i < order.lastIndex) {
                                        order.removeAt(i); order.add(i + 1, k); offset -= rowPx
                                    } else if (offset < -rowPx / 2 && i > 0) {
                                        order.removeAt(i); order.add(i - 1, k); offset += rowPx
                                    }
                                }
                            },
                    )
                }
                Spacer(Modifier.height(8.dp))
            }
        }
    }
}

/** Height of a card on screen: the shape of a real card, taller when the phone's text is set larger. */
@Composable
internal fun cardHeight(): Dp = (CARD_HEIGHT * LocalDensity.current.fontScale.coerceIn(1f, 1.6f)).dp
private const val CARD_HEIGHT = 220

/** What a tap on a part of a card does; null = nothing of its own. */
internal class CardTaps(val spent: (() -> Unit)? = null, val all: (() -> Unit)? = null, val since: ((LocalDate) -> Unit)? = null, val statement: (() -> Unit)? = null)

/** A card in its own look, the same in the list and on its own page. */
@Composable
internal fun CardTile(
    s: CardSummary, periodLabel: String, onClick: (() -> Unit)?, onToggle: ((Boolean) -> Unit)?,
    taps: CardTaps = CardTaps(), markedPaid: Boolean = false, showStatement: Boolean = true,
) {
    val c = s.card
    val art = CardArts.forCard(c)
    val image = rememberCardImage(c)
    val shape = RoundedCornerShape(22.dp)
    var m = Modifier.fillMaxWidth().height(cardHeight()).clip(shape).greyed(!c.countInSpending)
    if (onClick != null) m = m.clickable(onClick = onClick)
    Box(m) {
        CardBackground(c, art, image)
        CardFace(s, periodLabel, art, image != null, onToggle, taps, markedPaid, showStatement)
        CardEdge(shape)
    }
}

/** A thin light line, so that two cards of one colour never run into each other. */
@Composable
internal fun BoxScope.CardEdge(shape: RoundedCornerShape) = Box(Modifier.matchParentSize().border(1.dp, Color.White.copy(alpha = 0.45f), shape))

/** The figures on a card: who it is, two main ones, up to three small ones, and what is due. */
@Composable
internal fun CardFace(s: CardSummary, periodLabel: String, art: CardArt, onPicture: Boolean, onToggle: ((Boolean) -> Unit)?, taps: CardTaps, markedPaid: Boolean, showStatement: Boolean) {
    val c = s.card
    val fg = if (onPicture) Color.White else art.content
    val soft = if (onPicture) Color.White.copy(alpha = 0.92f) else art.contentMuted
    val small = MaterialTheme.typography.bodySmall.copy(fontSize = 11.5.sp, lineHeight = 15.sp, fontWeight = FontWeight.Normal)
    val main = MaterialTheme.typography.titleLarge.copy(fontSize = 19.sp, lineHeight = 24.sp, fontWeight = FontWeight.Medium)
    val value = MaterialTheme.typography.titleSmall.copy(fontSize = 14.sp, lineHeight = 18.sp, fontWeight = FontWeight.Medium)

    @Composable
    fun Figure(label: String, amount: String, modifier: Modifier, style: TextStyle, note: String? = null, onTap: (() -> Unit)? = null, below: @Composable () -> Unit = {}) {
        Column(modifier.then(if (onTap != null) Modifier.clip(RoundedCornerShape(8.dp)).clickable(role = androidx.compose.ui.semantics.Role.Button, onClick = onTap) else Modifier)) {
            Text(label + if (onTap != null) " ›" else "", style = small, color = soft, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(amount, style = style, color = fg, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)
            if (note != null) Text(note, style = small, color = soft, maxLines = 1, overflow = TextOverflow.Ellipsis)
            below()
        }
    }

    if (onPicture) Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.32f)))
    Column(Modifier.fillMaxSize().padding(horizontal = 16.dp, vertical = 14.dp), verticalArrangement = Arrangement.SpaceBetween) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            BankBadge(c.bank, onDarkCard = onPicture || art.lightText)
            Column(Modifier.weight(1f).padding(horizontal = 10.dp)) {
                Text(CardArts.displayName(c), style = MaterialTheme.typography.titleSmall, color = fg, maxLines = 1, overflow = TextOverflow.Ellipsis)
                val parts = listOfNotNull(
                    typeLabel(c.cardType), c.last4?.takeIf { !c.nickname.isNullOrBlank() }?.let { "·$it" },
                    if (c.owner == com.uaefinancial.tracker.data.CardOwner.FAMILY) "family" else null, if (c.countInSpending) null else "not in totals",
                )
                Text(parts.joinToString(", "), style = small, color = soft, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            if (onToggle != null) {
                Text(com.uaefinancial.tracker.core.CardWords.switchWord(c.countInSpending), style = small, color = soft, maxLines = 1)
                Switch(
                    checked = c.countInSpending, onCheckedChange = onToggle, modifier = Modifier.height(30.dp).scale(0.78f),
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = fg, checkedTrackColor = fg.copy(alpha = 0.4f), checkedBorderColor = Color.Transparent,
                        uncheckedThumbColor = fg, uncheckedTrackColor = Color.Black.copy(alpha = 0.25f), uncheckedBorderColor = fg.copy(alpha = 0.8f),
                    ),
                )
            } else NetworkMark(art.network, fg)
        }

        val left = s.latestBalanceMinor?.let { shownWhole(it) } ?: "—"
        val basis = s.balanceBasis ?: "not known yet"
        val counts = com.uaefinancial.tracker.core.CardWords.counts(s.monthSpendCount - s.monthRefundCount, s.monthRefundCount)
        val used = c.creditLimitMinor?.takeIf { it > 0 && c.cardType == CardTypes.CREDIT }?.let { l -> s.latestBalanceMinor?.let { Utilisation(l, it).percent } }
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            if (c.cardType == CardTypes.ACCOUNT) {
                val net = s.monthInMinor - s.monthOutMinor
                Figure("Balance", "${Home.code} $left", Modifier.weight(1.15f), main, basis)
                Figure("Difference", (if (net > 0) "+" else if (net < 0) "−" else "") + shownWhole(kotlin.math.abs(net)), Modifier.weight(1f), main, periodLabel)
            } else {
                Figure(com.uaefinancial.tracker.core.CardWords.spentIn(periodLabel), "${Home.code} ${shownWhole(s.monthSpendAedMinor)}", Modifier.weight(1.15f), main, counts, taps.spent)
                Figure("Available", left, Modifier.weight(1f), main, if (used == null) basis else null) {
                    if (used != null) Box(Modifier.padding(top = 6.dp, end = 4.dp).fillMaxWidth().height(4.dp).clip(RoundedCornerShape(50)).background(fg.copy(alpha = 0.28f))) {
                        Box(Modifier.fillMaxHeight().fillMaxWidth((used / 100f).coerceIn(0.02f, 1f)).background(fg))
                    }
                }
            }
        }

        if (c.cardType != CardTypes.DEBIT) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (c.cardType == CardTypes.ACCOUNT) {
                Figure("Money in", shownWhole(s.monthInMinor), Modifier.weight(1f), value, onTap = taps.all)
                Figure("Money out", shownWhole(s.monthOutMinor), Modifier.weight(1f), value, onTap = taps.all)
                Figure("Spent", shownWhole(s.monthSpendAedMinor), Modifier.weight(1f), value, onTap = taps.spent)
            } else {
                val start = s.sinceStatementStart
                Figure("Since statement", if (start == null) "—" else shownWhole(s.sinceStatementMinor), Modifier.weight(1.3f), value, onTap = start?.let { d -> taps.since?.let { { it(d) } } })
                Figure("Paid in", shownWhole(s.monthPaidInMinor), Modifier.weight(0.9f), value)
                Figure("Limit used", if (used == null) "—" else "$used%", Modifier.weight(0.9f), value)
            }
        }

        if (showStatement && c.cardType == CardTypes.CREDIT) StatementStrip(s.due, markedPaid, taps.statement)
    }
}

/** One line: the statement and when it is due. An old settled one never hides that the next has not come. */
@Composable
private fun StatementStrip(d: CardDue?, markedPaid: Boolean, onTap: (() -> Unit)?) {
    val word = d?.let { com.uaefinancial.tracker.core.DueWord.of(it.status, markedPaid) }
    val open = word == com.uaefinancial.tracker.core.DueWord.OPEN
    val (text, end) = when {
        d == null -> "No statement read yet" to ""
        d.missing != null && !open -> missingText(d.missing) to ""
        else -> {
            val cur = d.statement.currency
            val day = LocalDate.ofEpochDay(d.statement.dueDateEpochDay).format(shortDate)
            val days = d.status.daysLeft
            (if (open && d.status.paidMinor > 0) "Left to pay ${shownWhole(d.status.remainingMinor, cur)}, due $day" else "Statement ${shownWhole(d.statement.balanceMinor, cur)}, due $day") to when (word) {
                com.uaefinancial.tracker.core.DueWord.OPEN -> if (days < 0) "${-days} days late" else if (days == 0L) "today" else if (days == 1L) "tomorrow" else "in $days days"
                com.uaefinancial.tracker.core.DueWord.MARKED_PAID, com.uaefinancial.tracker.core.DueWord.PAID -> "Paid"
                com.uaefinancial.tracker.core.DueWord.NOTHING_DUE -> "Nothing due"
                else -> "Old"
            }
        }
    }
    val style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.sp, lineHeight = 16.sp)
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(Color.Black.copy(alpha = 0.45f))
            .then(if (onTap != null) Modifier.clickable(role = androidx.compose.ui.semantics.Role.Button, onClick = onTap) else Modifier).padding(horizontal = 12.dp, vertical = 7.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(text, style = style, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
        if (end.isNotEmpty()) Text(end, style = style, fontWeight = FontWeight.SemiBold, color = if (open) Color(0xFFFFD9A8) else Color(0xFFB9F6CA), maxLines = 1)
    }
}

private val monthOnly = DateTimeFormatter.ofPattern("MMMM", Locale.ENGLISH)

/** "December statement not received yet". */
internal fun missingText(m: com.uaefinancial.tracker.core.StatementTurn.Missing): String = "${m.statementDate.format(monthOnly)} statement not received yet"

/** Two circles side by side: the last statement and how it ended, and the current one and when it is due. */
@Composable
private fun StatementPair(d: CardDue, markedPaid: Boolean, onMarkPaid: (Boolean) -> Unit, onCheckStatement: () -> Unit) {
    val word = com.uaefinancial.tracker.core.DueWord.of(d.status, markedPaid)
    val open = word == com.uaefinancial.tracker.core.DueWord.OPEN
    val cur = d.statement.currency
    fun day(epoch: Long) = LocalDate.ofEpochDay(epoch).format(shortDate)
    @Composable
    fun ended(st: StatementEntity, status: com.uaefinancial.tracker.core.StatementStatus, marked: Boolean, modifier: Modifier) {
        val done = marked || status.state == DueState.PAID || status.state == DueState.NOTHING_DUE
        val share = if (st.balanceMinor > 0) (status.paidMinor * 100 / st.balanceMinor).toInt().coerceIn(0, 100) else 100
        StatementRing(
            "Last statement", if (done) 1f else share / 100f, if (done) Ink.green else Ink.amber, if (done) "✓" else "$share%", if (status.state == DueState.NOTHING_DUE) "nothing due" else "paid",
            shown(st.balanceMinor, st.currency), "Due ${day(st.dueDateEpochDay)}", if (marked) "Marked paid by you" else if (done) "Paid in full" else "Paid ${shownAmount(status.paidMinor, st.currency)}", modifier,
        )
    }
    Panel(Modifier.fillMaxWidth()) {
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            val m = d.missing
            if (m != null) {
                // The newest one read is not the current one any more: say so, never call it the latest.
                if (open) StatementRing(
                    "Last statement", 1f, if (d.status.daysLeft < 0) Ink.red else Ink.amber, "${kotlin.math.abs(d.status.daysLeft)}", if (d.status.daysLeft < 0) "days late" else "days",
                    shown(d.statement.balanceMinor, cur), "Due ${day(d.statement.dueDateEpochDay)}", dueStateText(d), Modifier.weight(1f),
                ) else ended(d.statement, d.status, markedPaid, Modifier.weight(1f))
                StatementRing("Current statement", 0f, Ink.amber, "?", "not read", "Not received yet", "Due about ${m.due.format(shortDate)}", "${m.statementDate.format(monthOnly)} statement", Modifier.weight(1f))
            } else {
                val prev = d.previous
                val prevStatus = d.previousStatus
                if (prev != null && prevStatus != null) ended(prev, prevStatus, false, Modifier.weight(1f))
                else StatementRing("Last statement", 0f, Ink.muted, "—", "", "None read", "", "", Modifier.weight(1f))
                val late = d.status.daysLeft < 0
                StatementRing(
                    "Current statement", if (open) (30 - d.status.daysLeft).coerceIn(1, 30) / 30f else 1f, if (!open) Ink.green else if (late) Ink.red else Ink.amber,
                    if (open) "${kotlin.math.abs(d.status.daysLeft)}" else if (word == com.uaefinancial.tracker.core.DueWord.UNKNOWN) "?" else "✓",
                    if (open) (if (late) "days late" else if (d.status.daysLeft == 1L) "day" else "days") else if (word == com.uaefinancial.tracker.core.DueWord.NOTHING_DUE) "nothing due" else if (word == com.uaefinancial.tracker.core.DueWord.UNKNOWN) "not known" else "paid",
                    shown(d.statement.balanceMinor, cur), "Due ${day(d.statement.dueDateEpochDay)}",
                    if (markedPaid) "Marked paid by you" else d.statement.minimumDueMinor?.takeIf { open }?.let { "Minimum ${shownAmount(it, cur)}" } ?: "", Modifier.weight(1f),
                )
            }
        }
        if (d.missing != null) Text(
            "Your bank's message about the ${d.missing.statementDate.format(monthOnly)} statement was not found. Look in Needs review, or add the statement PDF. The due date is worked out from the last one.",
            style = MaterialTheme.typography.bodySmall, color = Ink.muted, modifier = Modifier.padding(top = 12.dp),
        ) else Text(
            (if (open) dueStateText(d) + ". " else "") + "Paid so far ${shown(d.status.paidMinor, cur)}, from your bank messages.",
            style = MaterialTheme.typography.bodySmall, color = Ink.muted, modifier = Modifier.padding(top = 12.dp),
        )
        Row(Modifier.padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (d.status.state != DueState.PAID && d.status.state != DueState.NOTHING_DUE) SoftButton(if (markedPaid) "Undo paid" else "Mark paid", { onMarkPaid(!markedPaid) }, Modifier.weight(1f))
            if (d.missing != null) SoftButton("Add statement PDF", onCheckStatement, Modifier.weight(1f))
        }
    }
}

@Composable
private fun StatementRing(title: String, fraction: Float, color: Color, figure: String, under: String, amount: String, due: String, note: String, modifier: Modifier) {
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Text(title, style = MaterialTheme.typography.labelLarge, color = Ink.muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Box(Modifier.padding(vertical = 8.dp).size(88.dp), contentAlignment = Alignment.Center) {
            Ring(fraction, color, Modifier.fillMaxSize(), 9.dp)
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(figure, style = MaterialTheme.typography.titleLarge, color = if (figure == "—") Ink.muted else Ink.text)
                if (under.isNotEmpty()) Text(under, style = MaterialTheme.typography.labelSmall, color = Ink.muted, maxLines = 1)
            }
        }
        Text(amount, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(due, style = MaterialTheme.typography.bodySmall, color = Ink.muted, maxLines = 1)
        Text(note, style = MaterialTheme.typography.bodySmall, color = Ink.muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** "<period> on your cards": each card's net spend for the period picked on Home, adding up to Home's total. */
@Composable
internal fun ThisPeriodPanel(
    cards: List<CardSummary>,
    period: Period,
    homeTotalMinor: Long?,
    homeSpendCount: Int?,
    onOpenCard: (String) -> Unit,
) {
    val title = when (period.kind) {
        PeriodKind.MONTH -> period.label()
        PeriodKind.W1 -> "Last week"
        PeriodKind.M1 -> "Last month"
        PeriodKind.M3 -> "Last 3 months"
        PeriodKind.M6 -> "Last 6 months"
        PeriodKind.M12 -> "Last 12 months"
        PeriodKind.ALL -> "All time"
        PeriodKind.CUSTOM -> period.label()
    }
    val sorted = cards.sortedByDescending { it.monthSpendAedMinor }
    val top = sorted.take(5)
    val rest = sorted.drop(5)
    val cardsSum = sorted.sumOf { it.monthSpendAedMinor }
    val total = homeTotalMinor ?: cardsSum
    // Typed entries without a card count on Home but belong to no card.
    val noCard = if (homeTotalMinor != null) homeTotalMinor - cardsSum else 0L
    Panel(Modifier.fillMaxWidth()) {
        Eyebrow("$title on your cards")
        Text(shown(total), style = MaterialTheme.typography.headlineMedium, color = Ink.green, maxLines = 1)
        Text(
            "Same as Home: ${period.label()}" + (homeSpendCount?.let { ", $it spends" } ?: ""),
            style = MaterialTheme.typography.bodySmall, color = Ink.muted,
        )
        top.forEach { s ->
            Row(Modifier.fillMaxWidth().clickable { onOpenCard(s.card.cardKey) }.padding(top = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                CardThumb(s.card, 44.dp, 28.dp)
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Text(CardArts.displayName(s.card), style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(typeLabel(s.card.cardType).lowercase() + " · ${s.monthTxnCount} txns", style = MaterialTheme.typography.bodySmall, color = Ink.muted, maxLines = 1)
                }
                Text(shownAmount(s.monthSpendAedMinor), fontWeight = FontWeight.SemiBold, maxLines = 1, softWrap = false)
            }
        }
        if (rest.isNotEmpty()) {
            Row(Modifier.fillMaxWidth().padding(top = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("Others (${rest.size} cards)", style = MaterialTheme.typography.bodyMedium, color = Ink.muted, modifier = Modifier.weight(1f))
                Text(shownAmount(rest.sumOf { it.monthSpendAedMinor }), fontWeight = FontWeight.SemiBold, maxLines = 1, softWrap = false)
            }
        }
        if (noCard != 0L) {
            Row(Modifier.fillMaxWidth().padding(top = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("Typed entries (no card)", style = MaterialTheme.typography.bodyMedium, color = Ink.muted, modifier = Modifier.weight(1f))
                Text(shownAmount(noCard), fontWeight = FontWeight.SemiBold, maxLines = 1, softWrap = false)
            }
        }
        Text("Cards switched off in totals are left out, like on Home.", style = MaterialTheme.typography.bodySmall, color = Ink.faint, modifier = Modifier.padding(top = 8.dp))
    }
}

/** Spend on each credit card since its last statement: what goes on the next one. */
@Composable
internal fun SinceStatementPanel(cards: List<CardSummary>, onOpenCard: (String) -> Unit) {
    Panel(Modifier.fillMaxWidth()) {
        Eyebrow("Since last statement")
        Text(shown(cards.sumOf { it.sinceStatementMinor }), style = MaterialTheme.typography.headlineMedium, color = Ink.green, maxLines = 1)
        Text("Credit cards only. Spent since each card's own statement date; this is what goes on the next statement. Not the same as the period total above.", style = MaterialTheme.typography.bodySmall, color = Ink.muted)
        cards.sortedByDescending { it.sinceStatementMinor }.forEach { s ->
            Row(Modifier.fillMaxWidth().clickable { onOpenCard(s.card.cardKey) }.padding(top = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                CardThumb(s.card, 44.dp, 28.dp)
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Text(CardArts.displayName(s.card), style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text("since ${s.sinceStatementStart?.format(dateFmt)} · ${s.sinceStatementCount} spends", style = MaterialTheme.typography.bodySmall, color = Ink.muted, maxLines = 1)
                }
                Text(shownAmount(s.sinceStatementMinor), fontWeight = FontWeight.SemiBold, maxLines = 1, softWrap = false)
            }
        }
    }
}

/** Credit cards side by side: available, limit and utilisation. */
@Composable
internal fun BalancesPanel(cards: List<CardSummary>) {
    val totalLimit = cards.sumOf { it.card.creditLimitMinor ?: 0L }
    val totalAvail = cards.sumOf { it.latestBalanceMinor ?: 0L }
    val overall = Utilisation(totalLimit, totalAvail)
    Panel(Modifier.fillMaxWidth()) {
        Eyebrow("Available credit")
        Text(shown(totalAvail), style = MaterialTheme.typography.headlineMedium, color = Ink.green)
        Text("of ${shown(totalLimit)} · ${overall.percent}% used", style = MaterialTheme.typography.bodySmall, color = Ink.muted)
        Spacer(Modifier.height(10.dp))
        cards.forEach { s ->
            val u = Utilisation(s.card.creditLimitMinor ?: 0L, s.latestBalanceMinor ?: 0L)
            Column(Modifier.padding(vertical = 4.dp)) {
                Row {
                    Text(CardArts.displayName(s.card), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                    Text("${u.percent}%", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                }
                ShareBar(u.percent / 100f, utilColor(u.percent))
                Text(
                    "Available ${shown(u.availableMinor)} · used ${shown(u.usedMinor)} of ${shown(u.limitMinor)}",
                    style = MaterialTheme.typography.bodySmall,
                    color = Ink.muted,
                )
            }
        }
    }
}

internal fun utilColor(pct: Int) = when {
    pct < 30 -> Ink.green
    pct < 70 -> Ink.amber
    else -> Ink.red
}

fun dueStateText(d: CardDue): String = when (d.status.state) {
    DueState.PAID -> "Paid in full"
    DueState.MIN_PAID -> "Minimum paid · ${shown(d.status.remainingMinor, d.statement.currency)} still to pay"
    DueState.OVERDUE -> "Overdue by ${-d.status.daysLeft} days"
    DueState.NOTHING_DUE -> "Nothing due"
    DueState.UNPAID -> when {
        d.status.daysLeft == 0L -> "Due today"
        d.status.daysLeft == 1L -> "Due tomorrow"
        else -> "Due in ${d.status.daysLeft} days"
    }
}

/** Thin horizontal meter (kept for older call sites): primary colour on a muted track, 4dp rounded ends. */
@Composable
fun MeterBar(fraction: Float, modifier: Modifier = Modifier) = ShareBar(fraction, Ink.green, modifier)

private val shortDate = DateTimeFormatter.ofPattern("d MMM", Locale.ENGLISH)

/** Card profile: tile, balance history, statement status, payments, then settings. */
@Composable
fun CardDetailScreen(
    summary: CardSummary?,
    periodLabel: String,
    onSetType: (CardType) -> Unit,
    onToggleCounted: (Boolean) -> Unit,
    onShowTransactions: () -> Unit,
    onSaveProfile: (nickname: String, limit: String, statementDay: String, dueDay: String, reminders: Boolean) -> Unit,
    onSetTheme: (String?) -> Unit = {},
    onPickImage: () -> Unit = {},
    onCheckStatement: () -> Unit = {},
    onShowSinceStatement: (LocalDate) -> Unit = {},
    onSetFamily: (Boolean) -> Unit = {},
    onDelete: () -> Unit = {},
    mergeTargets: List<CardEntity> = emptyList(),
    onMerge: (String) -> Unit = {},
    plans: List<InstalmentPlanEntity> = emptyList(),
    recent: List<TransactionEntity> = emptyList(),
    recentRow: @Composable (TransactionEntity) -> Unit = {},
    /** The app's one period bar; changing it here changes Home, Activity and Cards too. */
    periodBar: @Composable () -> Unit = {},
    onShowSpends: () -> Unit = {},
    statements: List<StatementEntity> = emptyList(),
    onShowStatementPeriod: (LocalDate, LocalDate) -> Unit = { _, _ -> },
    markedPaid: Boolean = false,
    onMarkPaid: (Boolean) -> Unit = {},
    /** 0 Now, 1 Statements, 2 Profile, 3 Look, 4 Manage. */
    startTab: Int = 0,
) {
    if (summary == null) {
        Text("Card not found.", Modifier.padding(24.dp))
        return
    }
    val c = summary.card
    var nickname by rememberSaveable(c.cardKey) { mutableStateOf(c.nickname ?: "") }
    var limit by rememberSaveable(c.cardKey) { mutableStateOf(c.creditLimitMinor?.let { Money.fromMinor(it).toPlainString() } ?: "") }
    // Pre-filled from the statement SMS of the last 30 days when you haven't set them; you can still change them.
    val fromSms = remember(summary.latestStatement?.id) {
        summary.latestStatement?.let { st ->
            val received = Instant.ofEpochMilli(st.receivedAt).atZone(ZoneId.systemDefault()).toLocalDate()
            com.uaefinancial.tracker.core.CardDays.fromStatements(
                listOf(Triple(st.statementDateEpochDay?.let { LocalDate.ofEpochDay(it) }, LocalDate.ofEpochDay(st.dueDateEpochDay), received)),
                LocalDate.now(),
            )
        }
    }
    var statementDay by rememberSaveable(c.cardKey, c.statementDay) { mutableStateOf((c.statementDay ?: fromSms?.statementDay)?.toString() ?: "") }
    var dueDay by rememberSaveable(c.cardKey, c.dueDay) { mutableStateOf((c.dueDay ?: fromSms?.dueDay)?.toString() ?: "") }
    var reminders by rememberSaveable(c.cardKey) { mutableStateOf(c.remindersEnabled) }

    var tab by rememberSaveable(c.cardKey, startTab) { mutableStateOf(startTab) }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        // ---- the card, then its five pages
        if (tab == 0) item(key = "period") { Column { periodBar() } }
        item(key = "tile") { CardTile(summary, periodLabel, onClick = null, onToggle = null, taps = CardTaps(onShowSpends, onShowTransactions, onShowSinceStatement), showStatement = false) }
        item(key = "tabs") { Segments(listOf("Now", "Statements", "Profile", "Look", "Manage"), tab, { tab = it }) }
        if (tab == 0) {
        summary.due?.let { d -> item(key = "statements-pair") { StatementPair(d, markedPaid, onMarkPaid, onCheckStatement) } }
        item(key = "actions") {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                SoftButton("Transactions", onShowTransactions, Modifier.weight(1f))
                SoftButton("Check statement", onCheckStatement, Modifier.weight(1f))
            }
        }
        // --- no credit limit yet
        if (c.cardType == CardTypes.CREDIT && c.creditLimitMinor == null) item {
            Panel(Modifier.fillMaxWidth()) {
                Eyebrow("No credit limit yet")
                Text(
                    "Without it the app can't show how much of your limit is used. Enter it under Profile, or read it from a statement.",
                    style = MaterialTheme.typography.bodySmall, color = Ink.muted,
                )
                TextButton(onClick = onCheckStatement) { Text("Read it from a statement") }
            }
        }
        // --- instalment plans (from the statement; not counted as spending)
        if (plans.isNotEmpty()) item {
            Panel(Modifier.fillMaxWidth()) {
                Eyebrow("Instalment plans")
                plans.forEach { p ->
                    val head = buildString {
                        append(p.kind)
                        p.monthlyMinor?.let { append(": ${shown(it)} / month") }
                        p.instalmentsLeft?.let { append(", $it left") }
                    }
                    Text(head, style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = 6.dp))
                    val detail = listOfNotNull(
                        p.outstandingMinor?.let { "outstanding ${shown(it)}" },
                        p.endEpochDay?.let { "ends ${LocalDate.ofEpochDay(it).format(java.time.format.DateTimeFormatter.ofPattern("MMM yyyy"))}" },
                    ).joinToString(" · ")
                    if (detail.isNotEmpty()) Text(detail, style = MaterialTheme.typography.bodySmall, color = Ink.muted)
                }
                Text(
                    "Read from your statement of ${LocalDate.ofEpochDay(plans.maxOf { it.readEpochDay }).format(dateFmt)}. Not counted as spending: the purchase was already counted.",
                    style = MaterialTheme.typography.bodySmall, color = Ink.faint, modifier = Modifier.padding(top = 6.dp),
                )
            }
        }
        summary.due?.let { d ->
            if (d.payments.isNotEmpty()) {
                item {
                    Panel(Modifier.fillMaxWidth()) {
                        Text("Payments to this card", style = MaterialTheme.typography.titleMedium)
                        d.payments.sortedByDescending { it.date }.take(12).forEach { p ->
                            Row(Modifier.padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f)) {
                                    Text(p.date.format(dateFmt))
                                    Text(
                                        if (p.fromBankSms) "confirmed by the card's bank" else "transfer from your account",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = Ink.muted,
                                    )
                                }
                                Text(shown(p.amountMinor, d.statement.currency), fontWeight = FontWeight.SemiBold, color = Ink.green)
                            }
                        }
                    }
                }
            }
        }
        // --- how much of the limit is used, and where the figure comes from
        summary.latestBalanceMinor?.let { left -> item {
            Panel(Modifier.fillMaxWidth()) {
                val limitMinor = c.creditLimitMinor
                if (c.cardType == CardTypes.CREDIT && limitMinor != null) {
                    val u = Utilisation(limitMinor, left)
                    Text("${u.percent}% of the limit used, ${shown(u.usedMinor)} of ${shown(limitMinor)}", style = MaterialTheme.typography.titleSmall)
                    ShareBar(u.percent / 100f, utilColor(u.percent))
                    if (summary.sinceStatementStart != null && limitMinor > 0) Text(
                        "Spent since the statement: ${summary.sinceStatementMinor * 100 / limitMinor}% of the limit. It goes on the next statement.",
                        style = MaterialTheme.typography.bodySmall, color = Ink.muted, modifier = Modifier.padding(top = 6.dp),
                    )
                }
                Text(
                    "${if (c.cardType == CardTypes.ACCOUNT) "Balance" else "Available"} ${shown(left)}, from ${summary.balanceBasis ?: "the latest SMS"}",
                    style = MaterialTheme.typography.bodySmall, color = Ink.muted, modifier = Modifier.padding(top = 6.dp),
                )
            }
        } }
        // --- balance history
        if (summary.balanceHistory.size >= 2) {
            item {
                Panel(Modifier.fillMaxWidth()) {
                    val isAccount = c.cardType == CardTypes.ACCOUNT
                    Text(if (isAccount) "Balance history" else "Available limit history", style = MaterialTheme.typography.titleMedium)
                    Spacer(Modifier.height(8.dp))
                    AreaChart(
                        points = summary.balanceHistory.map { (d, v) -> ChartPoint(d.format(shortDate), d.format(dateFmt), v) },
                        idleTitle = "Latest",
                        idleValue = shown(summary.balanceHistory.last().second),
                        color = if (isAccount) Ink.green else Ink.violet,
                    )
                }
            }
        }
        // --- recent transactions
        if (recent.isNotEmpty()) {
            item {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Eyebrow("Recent transactions", modifier = Modifier.weight(1f))
                    TextButton(onClick = onShowTransactions) { Text("See all") }
                }
            }
            items(recent, key = { "recent-" + it.id }) { t -> recentRow(t) }
        }
        }
        if (tab == 1) {
            item(key = "read-pdf") { HeroButton("Check a statement PDF", onCheckStatement, Modifier.fillMaxWidth(), icon = Icons.Filled.PictureAsPdf) }
            if (statements.isEmpty()) item(key = "no-statements") { EmptyNote("No statements yet", "They appear here when your bank sends a statement SMS, or when you check a PDF.") }
        // --- the statements read so far, each with the period it covers
        if (statements.isNotEmpty()) item {
            Panel(Modifier.fillMaxWidth()) {
                Text("Statements", style = MaterialTheme.typography.titleMedium)
                Text("Each statement and the period it covers. Tap Show to see that period's transactions.", style = MaterialTheme.typography.bodySmall, color = Ink.muted)
                val dated = statements.map { st ->
                    st to (st.statementDateEpochDay?.let { LocalDate.ofEpochDay(it) }
                        ?: Instant.ofEpochMilli(st.receivedAt).atZone(ZoneId.systemDefault()).toLocalDate())
                }
                dated.forEachIndexed { i, (st, end) ->
                    // From the day after the previous statement (or about a month before this one when it's the oldest read).
                    val start = dated.getOrNull(i + 1)?.second?.plusDays(1) ?: end.minusMonths(1).plusDays(1)
                    Row(Modifier.fillMaxWidth().padding(top = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("${start.format(shortDate)} – ${end.format(dateFmt)}", style = MaterialTheme.typography.bodyMedium, maxLines = 1)
                            Text(
                                "Total ${shown(st.balanceMinor)}" + (st.minimumDueMinor?.let { " · min ${shown(it)}" } ?: "") +
                                    " · due ${LocalDate.ofEpochDay(st.dueDateEpochDay).format(shortDate)}",
                                style = MaterialTheme.typography.bodySmall, color = Ink.muted, maxLines = 2,
                            )
                        }
                        TextButton(onClick = { onShowStatementPeriod(start, end) }) { Text("Show") }
                    }
                }
            }
        }
        }
        if (tab == 2) {
        item {
            Panel(Modifier.fillMaxWidth()) {
                Text("Profile", style = MaterialTheme.typography.titleSmall)
                OutlinedTextField(nickname, { nickname = it }, label = { Text("Nickname (optional)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                if (c.cardType == CardTypes.CREDIT) {
                    OutlinedTextField(
                        limit, { limit = it }, label = { Text("Credit limit (${Home.code})") }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            statementDay, { statementDay = it }, label = { Text("Statement day") }, singleLine = true, modifier = Modifier.weight(1f),
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        )
                        OutlinedTextField(
                            dueDay, { dueDay = it }, label = { Text("Due day") }, singleLine = true, modifier = Modifier.weight(1f),
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        )
                    }
                    fromSms?.let { d ->
                        val same = statementDay == d.statementDay?.toString() && dueDay == d.dueDay.toString()
                        Text(
                            if (same) "Filled from the statement SMS of ${d.fromDate.format(dateFmt)}. Change them if needed."
                            else "Statement SMS of ${d.fromDate.format(dateFmt)} says: statement day ${d.statementDay ?: "?"}, due day ${d.dueDay}.",
                            style = MaterialTheme.typography.bodySmall, color = Ink.muted, modifier = Modifier.padding(top = 4.dp),
                        )
                    }
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 6.dp)) {
                        Text("Due-date reminders for this card", modifier = Modifier.weight(1f))
                        Switch(checked = reminders, onCheckedChange = { reminders = it })
                    }
                }
                Spacer(Modifier.height(8.dp))
                HeroButton("Save", { onSaveProfile(nickname, limit, statementDay, dueDay, reminders) }, Modifier.fillMaxWidth())
            }
        }
        }
        if (tab == 3) {
        // --- look
        item {
            Panel(Modifier.fillMaxWidth()) {
                Text("Card look", style = MaterialTheme.typography.titleSmall)
                Text(
                    "Use your own picture of the card (e.g. a screenshot from your wallet app or the bank's website, cropped to the card), " +
                        "or pick a look below. Automatic uses the bank's colour.",
                    style = MaterialTheme.typography.bodySmall, color = Ink.muted,
                )
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = onPickImage, shape = RoundedCornerShape(50)) {
                        Icon(Icons.Filled.Image, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp))
                        Text(if (c.themeKey?.startsWith(CardImages.PREFIX) == true) "Change picture" else "Use my picture")
                    }
                    if (c.themeKey?.startsWith(CardImages.PREFIX) == true) {
                        OutlinedButton(onClick = { onSetTheme(null) }, shape = RoundedCornerShape(50)) { Text("Remove") }
                    }
                }
                Spacer(Modifier.height(10.dp))
                LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    item {
                        Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.clickable { onSetTheme(null) }) {
                            Box(
                                Modifier.size(64.dp, 40.dp).clip(RoundedCornerShape(8.dp)).background(Ink.surfaceHigh)
                                    .border(if (c.themeKey == null) 2.5.dp else 1.dp, if (c.themeKey == null) Ink.green else Ink.border, RoundedCornerShape(8.dp)),
                                contentAlignment = Alignment.Center,
                            ) { Text("Auto", style = MaterialTheme.typography.labelMedium) }
                            Text("Automatic", style = MaterialTheme.typography.bodySmall, color = Ink.muted, maxLines = 1)
                        }
                    }
                    items(CardArts.presets, key = { it.key }) { a ->
                        Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.width(72.dp).clickable { onSetTheme(a.key) }) {
                            CardSwatch(a, selected = c.themeKey == a.key)
                            Text(a.name, style = MaterialTheme.typography.bodySmall, color = Ink.muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }
        }
        }
        if (tab == 4) {
        // --- settings
        item {
            Panel(Modifier.fillMaxWidth()) {
                Text("Card type", style = MaterialTheme.typography.titleSmall)
                Spacer(Modifier.height(6.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Pill("Credit", c.cardType == CardTypes.CREDIT, onClick = { onSetType(CardType.CREDIT) })
                    Pill("Debit", c.cardType == CardTypes.DEBIT, onClick = { onSetType(CardType.DEBIT) })
                    Pill("Account", c.cardType == CardTypes.ACCOUNT, onClick = { onSetType(CardType.ACCOUNT) })
                }
                Text(
                    "Changing the type resets \"Show & count\" to its default (on for credit, off for debit and accounts).",
                    style = MaterialTheme.typography.bodySmall,
                    color = Ink.muted,
                    modifier = Modifier.padding(top = 6.dp),
                )
                Spacer(Modifier.height(12.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Show & count", style = MaterialTheme.typography.titleSmall)
                        Text(
                            "When off, this card is hidden from the Activity tab and left out of all totals and charts.",
                            style = MaterialTheme.typography.bodySmall,
                            color = Ink.muted,
                        )
                    }
                    Switch(checked = c.countInSpending, onCheckedChange = onToggleCounted)
                }
                Spacer(Modifier.height(12.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Someone else's card I pay for", style = MaterialTheme.typography.titleSmall)
                        Text("e.g. a family member's card. Its spends go to the \"Family\" category.", style = MaterialTheme.typography.bodySmall, color = Ink.muted)
                    }
                    Switch(checked = c.owner == com.uaefinancial.tracker.data.CardOwner.FAMILY, onCheckedChange = onSetFamily)
                }
            }
        }
        if (mergeTargets.isNotEmpty()) {
            item {
                var pick by remember { mutableStateOf(false) }
                var chosen by remember { mutableStateOf<CardEntity?>(null) }
                TextButton(onClick = { pick = true }) { Text("This is the same card as another one…") }
                if (pick) Sheet("Merge into which card?", { pick = false }, note = "Everything on this card moves to the one you pick, and later messages go there too.") {
                    // Every card, the same bank first: that is where a card saved twice usually is.
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        mergeTargets.sortedByDescending { it.bank.equals(c.bank, ignoreCase = true) }.forEach { t ->
                            OptionRow(CardArts.displayName(t) + (t.last4?.takeIf { !t.nickname.isNullOrBlank() }?.let { " ·$it" } ?: ""), false, note = "${t.bank}, ${typeLabel(t.cardType).lowercase()}") { chosen = t; pick = false }
                        }
                        SoftButton("Cancel", { pick = false }, Modifier.fillMaxWidth())
                    }
                }
                chosen?.let { c ->
                    AlertDialog(
                        onDismissRequest = { chosen = null },
                        title = { Text("Merge into ${CardArts.displayName(c)}?") },
                        text = { Text("All transactions, statements and plans on this card move there, and this card is removed. This can't be undone.") },
                        confirmButton = { TextButton(onClick = { chosen = null; onMerge(c.cardKey) }) { Text("Merge", color = Ink.red) } },
                        dismissButton = { TextButton(onClick = { chosen = null }) { Text("Cancel") } },
                    )
                }
            }
        }
        if (summary.monthTxnCount == 0 && summary.latestStatement == null && summary.balanceHistory.isEmpty()) {
            item {
                TextButton(onClick = onDelete) { Text("Remove this card", color = Ink.red) }
            }
        }
        }
    }
}
