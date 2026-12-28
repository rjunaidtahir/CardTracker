package com.uaefinancial.tracker.ui

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ReceiptLong
import androidx.compose.material.icons.outlined.CreditCard
import androidx.compose.material.icons.outlined.GridView
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.rounded.Add
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.vector.ImageVector
import com.uaefinancial.tracker.core.BackEntry
import com.uaefinancial.tracker.core.BackStack

/** Bottom-bar tabs plus a back stack for detail screens. Add a Route + a branch in AppRoot's `when` for new screens. */
enum class Tab(val label: String, val icon: ImageVector) {
    HOME("Home", Icons.Outlined.Home),
    ACTIVITY("Activity", Icons.AutoMirrored.Outlined.ReceiptLong),
    ADD("Add", Icons.Rounded.Add),
    CARDS("Cards", Icons.Outlined.CreditCard),
    MORE("More", Icons.Outlined.GridView),
}

sealed interface Route {
    data class Home(val tab: Tab) : Route
    /** Card profile: limit, statement/due day, reminders, utilisation, statement status, payments. */
    data class CardDetail(val cardKey: String, val tab: Int = 0) : Route
    /** One transaction on its own, opened from a tile. */
    data class Transaction(val id: Long) : Route
    /** One period seen seven ways (see InsightsScreen for the tabs). */
    data class Insights(val tab: Int) : Route
    /** Coming up, budgets, fixed payments, recurring, goals. */
    data class Plan(val tab: Int) : Route
    data class MessagesAlerts(val tab: Int) : Route
    data class SecurityBackup(val tab: Int) : Route
    data object Appearance : Route
    /** Home currency, exchange rates, reports. */
    data class CurrencyExport(val tab: Int) : Route
    data object LockWidget : Route
    data object Practise : Route
    /** The guided tour, after the first setup and from More. */
    data object Tour : Route
    /** Compare a card's statement PDF with the app. */
    data class StatementCheck(val cardKey: String?) : Route
    /** Bank messages the app couldn't read: fix, ignore or dismiss them. */
    data object Review : Route
    /** Bank sender IDs: built-in banks, senders you added, and a scan of your inbox. */
    data object Senders : Route
    /** Help & questions. */
    data object Help : Route
    /** Share feedback (2.8): a separate form, every field optional. */
    data object Feedback : Route
}

/** Where you are and what Back returns to (core.BackStack). */
class Navigator {
    var stack by mutableStateOf<List<BackEntry<Route>>>(listOf(BackEntry(Route.Home(Tab.HOME))))
        private set
    val top: BackEntry<Route> get() = stack.last()
    val current: Route get() = top.route
    val canGoBack: Boolean get() = stack.size > 1

    fun selectTab(tab: Tab) { stack = if (tab == Tab.HOME) BackStack.home(stack) else BackStack.tab(stack, Route.Home(tab)) }
    /** [undo] runs when you leave this screen with Back. */
    fun push(route: Route, undo: (() -> Unit)? = null) { stack = BackStack.open(stack, route, undo) }
    fun back() { stack = BackStack.back(stack) }
}
