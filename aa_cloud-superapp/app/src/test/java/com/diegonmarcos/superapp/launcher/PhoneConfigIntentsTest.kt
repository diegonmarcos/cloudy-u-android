package com.diegonmarcos.superapp.launcher

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Phone > Configs: a Settings tile opens its own screen, else its parent screen, else is drawn disabled; it never throws or does nothing. */
class PhoneConfigIntentsTest {
    private val deep = "intent:#Intent;action=android.settings.DEEP;end"
    private val parent = "intent:#Intent;action=android.settings.PARENT;end"
    private fun tile(target: String, fallback: String = "", id: String = "t") =
        Sections.AggTile(id = id, label = id, iconName = "ic_settings", target = target, fallback = fallback)

    @Test fun resolvingTargetIsKept() {
        val t = PhoneConfigIntents.resolve(tile(deep, parent)) { true }
        assertEquals(deep, t.target); assertFalse(t.comingSoon)
    }

    @Test fun missingTargetFallsBackToItsParentScreen() {
        val t = PhoneConfigIntents.resolve(tile(deep, parent)) { it == parent }
        assertEquals(parent, t.target); assertFalse(t.comingSoon)
    }

    @Test fun nothingResolvingDimsTheTile() {
        assertTrue(PhoneConfigIntents.resolve(tile(deep, parent)) { false }.comingSoon)
        assertTrue(PhoneConfigIntents.resolve(tile(deep)) { false }.comingSoon)
    }

    @Test fun nonIntentTargetsAreUntouched() {
        val a = tile("action:toggle_animations")
        assertEquals(a, PhoneConfigIntents.resolve(a) { false })
    }

    @Test fun folderIsDimmedOnlyWhenEveryScreenInsideIsDead() {
        val f = Sections.AggTile("f", "F", "ic_settings", "", children = listOf(tile(deep, "", "a"), tile(parent, "", "b")))
        val some = PhoneConfigIntents.resolve(f) { it == parent }
        assertFalse(some.comingSoon); assertTrue(some.children[0].comingSoon); assertFalse(some.children[1].comingSoon)
        assertTrue(PhoneConfigIntents.resolve(f) { false }.comingSoon)
    }
}
