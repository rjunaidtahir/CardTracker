package com.uaefinancial.tracker.ui

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ReceiptLong
import androidx.compose.material.icons.outlined.CreditCard
import androidx.compose.material.icons.outlined.GridView
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.rounded.Add
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.ui.graphics.vector.ImageVector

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
    /** The five cards after the first setup. */
    data object Stories : Route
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

class Navigator {
    val stack = mutableStateListOf<Route>(Route.Home(Tab.HOME))
    val current: Route get() = stack.last()
    val currentTab: Tab get() = stack.filterIsInstance<Route.Home>().last().tab
    val canGoBack: Boolean get() = stack.size > 1

    fun selectTab(tab: Tab) { stack.clear(); stack.add(Route.Home(tab)) }
    fun push(route: Route) { stack.add(route) }
    fun back() { if (canGoBack) stack.removeAt(stack.lastIndex) }
}
