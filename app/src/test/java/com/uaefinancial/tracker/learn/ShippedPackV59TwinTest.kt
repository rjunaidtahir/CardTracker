package com.uaefinancial.tracker.learn

import com.uaefinancial.tracker.parser.RulesPack
import java.io.File
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** 5 Dec 2026. Pack v59: ENBD X notifications belong to Emirates NBD, and an SMS + notification twin is merged. */
class ShippedPackV59TwinTest {
    private val file = listOf(File("../rules/pack.json"), File("rules/pack.json")).first { it.exists() }

    @AfterTest fun reset() { RulesPack.apply(null) }

    @Test fun enbdXNotificationsAreEmiratesNbdAndTwinsMerge() {
        val out = RulesPack.parse(file.readText(), currentVersion = 4)
        assertIs<RulesPack.Outcome.Ok>(out, (out as? RulesPack.Outcome.Rejected)?.reason)
        assertTrue(out.pack.version >= 59)
        RulesPack.apply(out.pack)
        assertTrue(RulesPack.levers.on(RulesPack.Lever.CROSS_SOURCE_MERGE))
        assertEquals("Emirates NBD", RulesPack.notificationBankFor("com.emiratesnbd.android", "any title")?.bank)
        assertNull(RulesPack.notificationBankFor("com.example.other", "any title"))
    }
}
