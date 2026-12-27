package com.uaefinancial.tracker.notify

import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** 3.0 task 12: which bank a ticked app belongs to; null means Fils asks you. */
class NotifAppsTest {
    @Test fun `an app named after a known bank is that bank`() {
        assertEquals("ADCB", NotifApps.bankFor("com.example.app", "ADCB"))
    }

    @Test fun `an app Fils cannot place is asked about`() {
        assertNull(NotifApps.bankFor("com.example.zzpocket", "Zz Pocket"))
    }
}
