package com.uaefinancial.tracker.core

import org.junit.Assert.assertEquals
import org.junit.Test

class FirstStepsTest {
    @Test fun a_step_is_done_when_you_did_it_or_when_the_app_can_see_it() {
        assertEquals(emptySet<FirstStep>(), FirstStep.done(emptySet(), hasMessages = false, hasBudget = false))
        assertEquals(setOf(FirstStep.READ, FirstStep.BUDGET), FirstStep.done(emptySet(), hasMessages = true, hasBudget = true))
        assertEquals(setOf(FirstStep.DUE, FirstStep.TYPE), FirstStep.done(setOf("DUE", "TYPE"), hasMessages = false, hasBudget = false))
    }

    @Test fun a_name_from_another_version_is_ignored() {
        assertEquals(emptySet<FirstStep>(), FirstStep.done(setOf("SOMETHING_ELSE"), hasMessages = false, hasBudget = false))
    }
}
