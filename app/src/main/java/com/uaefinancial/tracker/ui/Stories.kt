package com.uaefinancial.tracker.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.uaefinancial.tracker.parser.CategoryRules

private class Story(val title: String, val line: String, val tone: Color, val art: @Composable ColumnScope.() -> Unit)

private val stories = listOf(
    Story("Your bank texts become your spending", "Fils reads each bank SMS on your phone and files it for you.", Color(0xFFFFE7A3)) {
        Bubble("Your card ending 8841 was used for AED 77.00 at TALABAT")
        Icon(Icons.Rounded.Sync, null, tint = Ink.text)
        Row(Modifier.fillMaxWidth().raised(RoundedCornerShape(20.dp)).clip(RoundedCornerShape(20.dp)).background(Ink.surface).padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            IconBadge(CategoryStyle.icon(CategoryRules.DINING), CategoryStyle.color(CategoryRules.DINING), 42.dp)
            Column(Modifier.weight(1f).padding(horizontal = 12.dp)) { Text("Talabat", style = MaterialTheme.typography.titleSmall); Text("Dining, today", style = MaterialTheme.typography.bodySmall, color = Ink.muted) }
            Text("77.00", style = MaterialTheme.typography.titleMedium)
        }
    },
    Story("See what you've already spent", "The total comes first, with where it went underneath.", Color(0xFFD5F0EE)) {
        Text("Spent this month", style = MaterialTheme.typography.bodyMedium)
        Text("6,755", style = MaterialTheme.typography.displaySmall)
        listOf("Education" to 1f, "Groceries" to 0.37f, "Dining" to 0.31f).forEachIndexed { i, (n, f) ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(n, Modifier.width(90.dp), style = MaterialTheme.typography.bodyMedium)
                Meter(f, brush = Brush.linearGradient(listOf(listColor(i + 1), listColor(i + 1))))
            }
        }
    },
    Story("Pick any time and any card", "The whole app follows the period and cards you choose.", Color(0xFFE6E0FF)) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { listOf("Week", "Month", "Year").forEachIndexed { i, t -> Tag(t, i == 1) } }
        CardArts.presets.take(3).forEachIndexed { i, a -> Box(Modifier.padding(horizontal = (16 - 8 * i).dp).fillMaxWidth().height(40.dp).clip(RoundedCornerShape(16.dp)).cardArt(a)) }
    },
    Story("Paid cash? Just type it", "Tap + and write it the way you'd say it.", Color(0xFFFCE6C9)) {
        Bubble("lunch 45 aed")
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { Tag("45.00", true); Tag("Dining", false); Tag("Today", false) }
        Box(Modifier.size(58.dp).clip(CircleShape).background(Ink.hero), contentAlignment = Alignment.Center) { Icon(Icons.Rounded.Add, null, Modifier.size(30.dp), tint = Ink.onAccent) }
    },
    Story("It all stays on your phone", "No account needed, and one-time passwords are never read.", Color(0xFFDCEBFF)) {
        Box(Modifier.size(130.dp).clip(CircleShape).background(Ink.surface.copy(alpha = 0.5f)), contentAlignment = Alignment.Center) {
            Box(Modifier.size(90.dp).clip(CircleShape).background(Ink.surface), contentAlignment = Alignment.Center) { Icon(Icons.Outlined.Lock, null, Modifier.size(44.dp), tint = Ink.text) }
        }
    },
)

@Composable
private fun Bubble(text: String) = Text(
    text, Modifier.raised(RoundedCornerShape(20.dp)).clip(RoundedCornerShape(20.dp, 20.dp, 20.dp, 4.dp)).background(Ink.surface).padding(16.dp), style = MaterialTheme.typography.titleSmall,
)

@Composable
private fun Tag(text: String, on: Boolean) = Text(
    text, Modifier.clip(RoundedCornerShape(50)).background(if (on) Ink.ink else Ink.surface).padding(horizontal = 14.dp, vertical = 9.dp),
    style = MaterialTheme.typography.labelLarge, color = if (on) Ink.onInk else Ink.text,
)

/** Five cards after the setup: what Fils does, in a minute. */
@Composable
fun StoriesScreen(onDone: () -> Unit) {
    var at by rememberSaveable { mutableIntStateOf(0) }
    val s = stories[at]
    // On the dark themes the pale colour would hide the light text, so only a hint of it is kept.
    val tone = if (Ink.isLight) s.tone else lerp(Ink.surface, s.tone, 0.25f)
    SubPage("Welcome to Fils", "A one-minute look around.", { if (at > 0) at-- else onDone() }) {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(Gutter)) {
            val shape = RoundedCornerShape(30.dp)
            Column(Modifier.fillMaxWidth().raised(shape).clip(shape).background(Brush.verticalGradient(listOf(tone, Ink.surface))).outlined(shape).padding(16.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                    stories.indices.forEach { i -> Box(Modifier.weight(1f).height(5.dp).clip(RoundedCornerShape(50)).background(if (i <= at) Ink.text else Ink.text.copy(alpha = 0.18f))) }
                }
                Column(
                    Modifier.fillMaxWidth().heightIn(min = 270.dp).padding(horizontal = 14.dp, vertical = 22.dp),
                    horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterVertically),
                ) { s.art(this) }
                Text(s.title, style = MaterialTheme.typography.headlineSmall)
                Text(s.line, style = MaterialTheme.typography.bodyLarge, color = Ink.muted, modifier = Modifier.padding(top = 6.dp))
                Row(Modifier.padding(top = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    SoftButton(if (at == 0) "Skip" else "Back", { if (at == 0) onDone() else at-- }, Modifier.weight(1f))
                    HeroButton(if (at == stories.lastIndex) "Start using Fils" else "Next", { if (at == stories.lastIndex) onDone() else at++ }, Modifier.weight(1f))
                }
            }
        }
    }
}

// ================================================================ practise

/** Four quick tries with made-up figures. Nothing here touches your data. */
@Composable
fun PractiseScreen(vm: MainViewModel, onBack: () -> Unit, onHome: () -> Unit) {
    var text by rememberSaveable { mutableStateOf("") }
    var added by rememberSaveable { mutableStateOf<String?>(null) }
    var hint by rememberSaveable { mutableStateOf(false) }
    var period by rememberSaveable { mutableStateOf<String?>(null) }
    var turned by rememberSaveable { mutableStateOf(false) }
    var flipped by rememberSaveable { mutableStateOf(false) }
    var category by rememberSaveable { mutableStateOf<String?>(null) }
    val count = listOf(added != null, period != null, flipped, category != null).count { it }
    SubPage("Practise Fils", "Four quick tries. Nothing is saved.", onBack) {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(Gutter), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Panel(Modifier.fillMaxWidth()) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(72.dp), contentAlignment = Alignment.Center) {
                        Ring(count / 4f, Ink.violet, Modifier.fillMaxSize())
                        Text("$count/4", style = MaterialTheme.typography.titleMedium)
                    }
                    Column(Modifier.padding(start = 16.dp)) {
                        Text(if (count == 4) "You're ready" else "Try four things", style = MaterialTheme.typography.titleMedium)
                        Text(if (count == 4) "That's all you need to know." else "Practice only. Nothing is saved.", style = MaterialTheme.typography.bodyMedium, color = Ink.muted)
                    }
                }
            }
            Task("Add a cash spend", added != null) {
                OutlinedTextField(text, { text = it; hint = false }, placeholder = { Text("Type: lunch 45") }, singleLine = true, modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(16.dp))
                HeroButton("Try it", { val e = vm.previewManual(text); added = e?.let { "${it.currency} ${it.amount.toPlainString()}, ${it.description}" }; hint = e == null }, Modifier.fillMaxWidth().padding(top = 8.dp))
                val a = added
                if (a != null) Text("Read as $a. In the app it goes to its category.", style = MaterialTheme.typography.bodySmall, color = Ink.muted, modifier = Modifier.padding(top = 6.dp))
                else if (hint) Text("Add an amount, like: lunch 45", style = MaterialTheme.typography.bodySmall, color = Ink.red, modifier = Modifier.padding(top = 6.dp))
            }
            Task("Change the period", period != null) {
                val figures = listOf("Week" to "1,412", "Month" to "6,755", "Year" to "119,055")
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { figures.forEach { (n, _) -> Pill(n, period == n, onClick = { period = n }) } }
                period?.let { p -> Text("Spent this ${p.lowercase()}: ${figures.first { it.first == p }.second}", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(top = 8.dp)) }
            }
            Task("Turn a card over", flipped) {
                val art = CardArts.presets.first()
                Column(
                    Modifier.fillMaxWidth().height(110.dp).clip(RoundedCornerShape(20.dp)).cardArt(art).clickable(role = Role.Button) { turned = !turned; flipped = true }.padding(16.dp),
                    verticalArrangement = Arrangement.Center,
                ) {
                    Text(if (turned) "Due on the 18th: 4,210" else "Example card •• 5210", style = MaterialTheme.typography.titleMedium, color = art.content)
                    Text(if (turned) "Minimum 210.50" else "Tap to turn over", style = MaterialTheme.typography.bodyMedium, color = art.contentMuted)
                }
            }
            Task("Open a category", category != null) {
                val cats = listOf(Triple("Groceries", CategoryRules.GROCERIES, "1,140"), Triple("Dining", CategoryRules.DINING, "964"), Triple("Transport", CategoryRules.TRANSPORT, "402"))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    cats.forEach { (n, id, _) -> Pill(n, category == n, onClick = { category = n }, icon = CategoryStyle.icon(id), tint = CategoryStyle.color(id)) }
                }
                category?.let { c -> Text("$c: ${cats.first { it.first == c }.third} this month.", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(top = 8.dp)) }
            }
            if (count == 4) HeroButton("Go to Home", onHome, Modifier.fillMaxWidth()) else SoftButton("Skip for now", onHome, Modifier.fillMaxWidth())
        }
    }
}

@Composable
private fun Task(title: String, done: Boolean, content: @Composable ColumnScope.() -> Unit) = Panel(Modifier.fillMaxWidth()) {
    Row(Modifier.padding(bottom = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(26.dp).clip(CircleShape).background(if (done) Ink.green else Ink.surfaceHighest), contentAlignment = Alignment.Center) {
            if (done) Icon(Icons.Rounded.Check, "Done", Modifier.size(16.dp), tint = Ink.onAccent)
        }
        Text(title, style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(start = 10.dp))
    }
    content()
}
