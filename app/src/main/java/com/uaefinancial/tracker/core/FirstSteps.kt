package com.uaefinancial.tracker.core

/** "Get to know Fils" on Home: five things worth doing once. Each ticks itself. */
enum class FirstStep(val title: String, val note: String) {
    READ("Read your bank messages", "Your spending fills in by itself"),
    CATEGORY("See where it went", "Open one category"),
    DUE("Check a card's due date", "On the Cards screen"),
    TYPE("Type a cash spend", "Tap +, then write: lunch 45"),
    BUDGET("Set a budget", "In More, then Plan");

    companion object {
        /** [did] holds the names of the steps you did; messages and budgets can be seen from your data. */
        fun done(did: Set<String>, hasMessages: Boolean, hasBudget: Boolean): Set<FirstStep> =
            entries.filter { it.name in did || (it == READ && hasMessages) || (it == BUDGET && hasBudget) }.toSet()
    }
}
