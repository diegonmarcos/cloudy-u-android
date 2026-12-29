package com.diegonmarcos.superapp.bottomnav

import android.content.Context
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/**
 * #2463 field parity of the preference seam: what the app stored before libs:bottomnav became multiplatform (the SharedPreferences
 * files nav_ui and nav_modes, their keys and value types) is read unchanged through NavStore, and what NavStore writes is stored the same way.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class NavStoreParityTest {
    private val app: Context get() = RuntimeEnvironment.getApplication()

    private fun raw(name: String) = app.getSharedPreferences(name, Context.MODE_PRIVATE)

    @Test fun `the stored files, keys and types are the ones of the previous version`() {
        assertEquals("nav_ui", NavUiPrefs.NAME)
        assertEquals(listOf("nav_mode", "scroll_hide"), listOf(NavUiPrefs.KEY_MODE, NavUiPrefs.KEY_SCROLL_HIDE))
        assertEquals("nav_modes", NavModePrefs.NAME)
        assertEquals(listOf("side_expanded", "mode."), listOf(NavModePrefs.KEY_EXPANDED, NavModePrefs.MODE_PREFIX))
    }

    @Test fun `values written before are read, values written now are stored as before`() {
        raw(NavModePrefs.NAME).edit().putString("mode.home", "x").putBoolean("side_expanded", false).commit()
        val store = platformNavModeStore(app)
        assertEquals("x", store.getString("mode.home"))
        assertEquals(false, store.getBoolean("side_expanded"))
        assertNull(store.getBoolean("absent"))
        assertEquals(mapOf("mode.home" to "x", "side_expanded" to false), store.all())
        store.putString("mode.work", "y")
        store.putString("mode.home", null)
        store.putBoolean("side_expanded", null)
        assertEquals(mapOf("mode.work" to "y"), raw(NavModePrefs.NAME).all)

        raw(NavUiPrefs.NAME).edit().putString("nav_mode", "z").commit()
        val ui = platformNavUiStore(app)
        assertEquals("z", ui.getString("nav_mode"))
        ui.putBoolean("scroll_hide", true)
        assertEquals(mapOf("nav_mode" to "z", "scroll_hide" to true), raw(NavUiPrefs.NAME).all)
    }
}
