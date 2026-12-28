package com.uaefinancial.tracker.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.rounded.ArrowBackIos
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** 3.0: the pieces every redesigned screen is built from. Colours come from [Ink]; nothing here knows about money or data. */

/** Side margin of every screen. */
val Gutter = 16.dp

/** The coloured top of a page, under the status bar, with rounded bottom corners. */
@Composable
fun HeaderWash(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    val shape = RoundedCornerShape(bottomStart = 30.dp, bottomEnd = 30.dp)
    Column(
        modifier.fillMaxWidth().clip(shape).background(Brush.linearGradient(Ink.wash)).statusBarsPadding()
            .padding(start = Gutter, end = Gutter, top = 12.dp, bottom = 16.dp),
        content = content,
    )
}

/** Keeps the clock and battery readable once a page has scrolled under them. */
@Composable
fun Modifier.coverStatusBar(state: androidx.compose.foundation.lazy.LazyListState): Modifier {
    val height = androidx.compose.foundation.layout.WindowInsets.statusBars.getTop(androidx.compose.ui.platform.LocalDensity.current).toFloat()
    val color = Ink.bg.copy(alpha = 0.94f)
    return drawWithContent {
        drawContent()
        if (state.canScrollBackward) drawRect(color, size = size.copy(height = height))
    }
}

/** Title row: back button (when [onBack] is given), title with a one-line note, and round buttons at the end. */
@Composable
fun TitleRow(title: String, note: String? = null, onBack: (() -> Unit)? = null, actions: @Composable RowScope.() -> Unit = {}) {
    Row(Modifier.fillMaxWidth().heightIn(min = 52.dp), verticalAlignment = Alignment.CenterVertically) {
        if (onBack != null) {
            RoundButton(Icons.AutoMirrored.Rounded.ArrowBackIos, "Back", onBack, iconSize = 18.dp)
            Spacer(Modifier.width(12.dp))
        }
        Column(Modifier.weight(1f)) {
            Text(
                title, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold, color = Ink.text, maxLines = 1, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.semantics { heading() },
            )
            if (!note.isNullOrBlank()) Text(note, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold, color = Ink.muted, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), content = actions)
    }
}

/** A page behind a tab: wash header with a back button, then [content]. */
@Composable
fun SubPage(title: String, note: String? = null, onBack: () -> Unit, actions: @Composable RowScope.() -> Unit = {}, content: @Composable () -> Unit) {
    Column(Modifier.fillMaxSize()) {
        HeaderWash { TitleRow(title, note, onBack, actions) }
        Box(Modifier.weight(1f)) { content() }
    }
}

/** White rounded button with one icon (48dp, so it is easy to hit). [on] = filled with the main gradient. */
@Composable
fun RoundButton(icon: ImageVector, label: String, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true, on: Boolean = false, iconSize: Dp = 22.dp) {
    val shape = RoundedCornerShape(17.dp)
    Box(
        modifier.size(48.dp).raised(shape, 6.dp).clip(shape).then(if (on) Modifier.background(Ink.hero) else Modifier.background(Ink.surface)).outlined(shape)
            .clickable(enabled = enabled, role = Role.Button, onClickLabel = label, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { Icon(icon, label, Modifier.size(iconSize), tint = if (on) Ink.onAccent else if (enabled) Ink.text else Ink.faint) }
}

/** The main action of a screen. */
@Composable
fun HeroButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true, icon: ImageVector? = null) {
    Row(
        modifier.heightIn(min = 52.dp).alpha(if (enabled) 1f else 0.45f).clip(RoundedCornerShape(50)).background(Ink.hero)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick).padding(horizontal = 22.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) { Icon(icon, null, Modifier.size(20.dp), tint = Ink.onAccent); Spacer(Modifier.width(8.dp)) }
        Text(text, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, color = Ink.onAccent, textAlign = TextAlign.Center)
    }
}

/** The quieter action: a white pill with a thin line. */
@Composable
fun SoftButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true, icon: ImageVector? = null, color: Color = Ink.text) {
    val shape = RoundedCornerShape(50)
    Row(
        modifier.heightIn(min = 48.dp).alpha(if (enabled) 1f else 0.45f).clip(shape).background(Ink.surface).border(1.dp, Ink.border, shape)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick).padding(horizontal = 18.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) { Icon(icon, null, Modifier.size(18.dp), tint = color); Spacer(Modifier.width(8.dp)) }
        Text(text, style = MaterialTheme.typography.labelLarge, color = color, textAlign = TextAlign.Center)
    }
}

/** Small dark button inside a banner. */
@Composable
fun InkButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Box(
        modifier.heightIn(min = 40.dp).clip(RoundedCornerShape(50)).background(Ink.ink).clickable(role = Role.Button, onClick = onClick).padding(horizontal = 16.dp, vertical = 9.dp),
        contentAlignment = Alignment.Center,
    ) { Text(text, style = MaterialTheme.typography.labelLarge, color = Ink.onInk, maxLines = 1) }
}

/** Tabs in one pale track; the chosen one is dark. Scrolls when there are many. */
@Composable
fun Segments(names: List<String>, selected: Int, onSelect: (Int) -> Unit, modifier: Modifier = Modifier, badges: List<Int> = emptyList()) {
    val scrolls = names.size > 3
    val shape = RoundedCornerShape(50)
    Row(
        modifier.fillMaxWidth().clip(shape).background(Ink.surfaceHighest).then(if (scrolls) Modifier.horizontalScroll(rememberScrollState()) else Modifier).padding(4.dp),
    ) {
        names.forEachIndexed { i, n ->
            val on = i == selected
            Row(
                (if (scrolls) Modifier else Modifier.weight(1f)).heightIn(min = 44.dp).clip(shape).background(if (on) Ink.ink else Color.Transparent)
                    .selectable(selected = on, role = Role.Tab, onClick = { onSelect(i) }).padding(horizontal = 16.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(n, style = MaterialTheme.typography.labelLarge, color = if (on) Ink.onInk else Ink.text, maxLines = 1)
                badges.getOrNull(i)?.takeIf { it > 0 }?.let { Spacer(Modifier.width(6.dp)); CountBadge(it) }
            }
        }
    }
}

@Composable
fun CountBadge(n: Int, modifier: Modifier = Modifier) {
    Box(modifier.clip(RoundedCornerShape(50)).background(Ink.red).padding(horizontal = 7.dp, vertical = 2.dp), contentAlignment = Alignment.Center) {
        Text(if (n > 99) "99+" else "$n", style = MaterialTheme.typography.labelSmall, color = if (Ink.isLight) Color.White else Ink.bg)
    }
}

/** Icon tabs with a line under the chosen one. */
@Composable
fun LineTabs(tabs: List<Pair<String, ImageVector>>, selected: Int, onSelect: (Int) -> Unit, modifier: Modifier = Modifier) {
    Row(modifier.fillMaxWidth()) {
        tabs.forEachIndexed { i, (name, icon) ->
            val on = i == selected
            Column(
                Modifier.weight(1f).clip(RoundedCornerShape(topStart = 12.dp, topEnd = 12.dp)).selectable(selected = on, role = Role.Tab, onClick = { onSelect(i) }),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Row(Modifier.heightIn(min = 46.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Icon(icon, null, Modifier.size(18.dp), tint = if (on) Ink.text else Ink.muted)
                    Text(name, style = MaterialTheme.typography.labelLarge, color = if (on) Ink.text else Ink.muted, maxLines = 1)
                }
                Box(Modifier.fillMaxWidth().height(3.dp).clip(RoundedCornerShape(2.dp)).background(if (on) Ink.green else Ink.border))
            }
        }
    }
}

/** "This month ⌄": opens a sheet. */
@Composable
fun FilterPill(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, active: Boolean = false) {
    val shape = RoundedCornerShape(50)
    Row(
        modifier.heightIn(min = 44.dp).clip(shape).background(if (active) Ink.greenDim else Ink.surface.copy(alpha = 0.55f)).border(1.dp, if (active) Ink.green else Ink.border, shape)
            .clickable(role = Role.Button, onClick = onClick).padding(start = 14.dp, end = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(text, style = MaterialTheme.typography.labelLarge, color = Ink.text, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = 200.dp)) // not weight(): inside a sideways-scrolling row that is zero wide
        Icon(Icons.Rounded.KeyboardArrowDown, null, Modifier.size(20.dp), tint = Ink.muted)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun Sheet(title: String, onDismiss: () -> Unit, note: String? = null, content: @Composable ColumnScope.() -> Unit) {
    ModalBottomSheet(
        onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = Ink.surface, contentColor = Ink.text, shape = RoundedCornerShape(topStart = 30.dp, topEnd = 30.dp),
    ) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).padding(bottom = 20.dp).navigationBarsPadding()) {
            Text(title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
            if (note != null) Text(note, style = MaterialTheme.typography.bodyMedium, color = Ink.muted, modifier = Modifier.padding(top = 2.dp))
            Spacer(Modifier.height(12.dp))
            content()
        }
    }
}

/** A pale bar filled to [fraction]. */
@Composable
fun Meter(fraction: Float, modifier: Modifier = Modifier, brush: Brush = Ink.hero, height: Dp = 10.dp) {
    val shape = RoundedCornerShape(50)
    Box(modifier.fillMaxWidth().height(height).clip(shape).background(Ink.surfaceHighest)) {
        Box(Modifier.fillMaxHeight().fillMaxWidth(fraction.coerceIn(0f, 1f)).clip(shape).background(brush))
    }
}

/** The gradient card with the figure a page is about. */
@Composable
fun HeroPanel(label: String, figure: String, note: String? = null, modifier: Modifier = Modifier, action: String? = null, onAction: () -> Unit = {}) {
    val shape = RoundedCornerShape(28.dp)
    Column(modifier.fillMaxWidth().raised(shape).clip(shape).background(Ink.hero).padding(20.dp)) {
        Text(label, style = MaterialTheme.typography.labelLarge, color = Ink.onAccent)
        Text(figure, style = MaterialTheme.typography.displaySmall, color = Ink.onAccent, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)
        if (note != null) Text(note, style = MaterialTheme.typography.bodyMedium, color = Ink.onAccent, modifier = Modifier.padding(top = 4.dp))
        if (action != null) {
            Box(
                Modifier.padding(top = 12.dp).heightIn(min = 40.dp).clip(RoundedCornerShape(50)).background(Ink.onAccent.copy(alpha = 0.2f))
                    .clickable(role = Role.Button, onClick = onAction).padding(horizontal = 16.dp, vertical = 9.dp),
            ) { Text(action, style = MaterialTheme.typography.labelLarge, color = Ink.onAccent) }
        }
    }
}

/** Section title on a page, with an optional link at the end. */
@Composable
fun SectionTitle(text: String, modifier: Modifier = Modifier, action: String? = null, onAction: () -> Unit = {}) {
    Row(modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(text, style = MaterialTheme.typography.titleLarge.copy(fontSize = 19.sp), color = Ink.text, modifier = Modifier.weight(1f).semantics { heading() })
        if (action != null) LinkText(action, onAction)
    }
}

@Composable
fun LinkText(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, color: Color = Ink.green) {
    Box(modifier.heightIn(min = 40.dp).clip(RoundedCornerShape(12.dp)).clickable(role = Role.Button, onClick = onClick).padding(horizontal = 8.dp), contentAlignment = Alignment.Center) {
        Text(text, style = MaterialTheme.typography.labelLarge, color = color)
    }
}

/** Pale coloured tile with an icon, a title and a note. */
@Composable
fun ToneTile(icon: ImageVector, title: String, note: String, color: Color, onClick: () -> Unit, modifier: Modifier = Modifier, badge: Int = 0) {
    Box(modifier.clip(RoundedCornerShape(22.dp)).background(Ink.tone(color)).clickable(role = Role.Button, onClick = onClick).padding(14.dp)) {
        Column {
            Icon(icon, null, Modifier.size(26.dp), tint = Ink.text)
            Spacer(Modifier.height(10.dp))
            Text(title, style = MaterialTheme.typography.titleSmall, color = Ink.text)
            Text(note, style = MaterialTheme.typography.bodySmall, color = Ink.muted, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        if (badge > 0) CountBadge(badge, Modifier.align(Alignment.TopEnd))
    }
}

/** One line of a list of pages. */
@Composable
fun NavRow(icon: ImageVector, title: String, note: String, color: Color, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).clickable(role = Role.Button, onClick = onClick).padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconBadge(icon, color, 44.dp)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleSmall)
            Text(note, style = MaterialTheme.typography.bodySmall, color = Ink.muted, maxLines = 2)
        }
        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, tint = Ink.green)
    }
}

/** Small figure tile: label, value, note. */
@Composable
fun StatTile(label: String, value: String, note: String?, modifier: Modifier = Modifier, color: Color? = null, onClick: (() -> Unit)? = null) {
    val shape = RoundedCornerShape(20.dp)
    var m = modifier.raised(shape, 6.dp).clip(shape).background(if (color != null) Ink.tone(color) else Ink.surface).outlined(shape)
    if (onClick != null) m = m.clickable(role = Role.Button, onClick = onClick)
    Column(m.padding(horizontal = 8.dp, vertical = 12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Text(label, style = MaterialTheme.typography.bodySmall, color = Ink.muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(value, style = MaterialTheme.typography.titleMedium, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)
        if (note != null) Text(note, style = MaterialTheme.typography.bodySmall, color = Ink.muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** Dark square with a day and a month, as on the timeline. */
@Composable
fun DateBlock(day: String, month: String, modifier: Modifier = Modifier, dark: Boolean = true) {
    Column(
        modifier.width(46.dp).clip(RoundedCornerShape(16.dp)).background(if (dark) Ink.ink else Ink.greenDim).padding(vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        val c = if (dark) Ink.onInk else Ink.text
        Text(day, style = MaterialTheme.typography.titleMedium, color = c)
        Text(month, style = MaterialTheme.typography.labelSmall, color = c)
    }
}

/** Which page of several you are on. */
@Composable
fun PageDots(count: Int, selected: Int, modifier: Modifier = Modifier, center: Boolean = false) {
    Row(modifier, horizontalArrangement = if (center) Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally) else Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
        // Twelve dots at most; with more pages they share the dots, so one is always lit.
        val lit = if (count > 12) selected * 12 / count else selected
        repeat(count.coerceAtMost(12)) { i ->
            val wide = androidx.compose.animation.core.animateDpAsState(if (i == lit) 22.dp else 7.dp, label = "dot").value
            Box(Modifier.size(width = wide, height = 7.dp).clip(CircleShape).background(if (i == lit) Ink.green else Ink.green.copy(alpha = 0.28f)))
        }
    }
}

/** What to do when there is nothing to show. */
@Composable
fun EmptyNote(title: String, text: String, modifier: Modifier = Modifier, action: String? = null, onAction: () -> Unit = {}) {
    Panel(modifier.fillMaxWidth(), padding = PaddingValues(22.dp)) {
        Text(title, style = MaterialTheme.typography.titleMedium)
        Text(text, style = MaterialTheme.typography.bodyMedium, color = Ink.muted, modifier = Modifier.padding(top = 4.dp))
        if (action != null) SoftButton(action, onAction, Modifier.padding(top = 12.dp))
    }
}

/** Makes plain [Text] inside a coloured block use [color]. */
@Composable
fun OnColor(color: Color, content: @Composable () -> Unit) = CompositionLocalProvider(LocalContentColor provides color, content = content)
