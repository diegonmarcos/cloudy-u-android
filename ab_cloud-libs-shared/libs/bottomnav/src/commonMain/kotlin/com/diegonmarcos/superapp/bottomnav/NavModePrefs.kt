package com.diegonmarcos.superapp.bottomnav

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import kotlin.concurrent.Volatile

/**
 * The persisted [NavModeStore]: the user's per-section navigation mode and the side menu's expanded/rail choice, in the
 * `nav_modes` SharedPreferences. It is declared in the fleet manifest (libs:fleetconfig-model, class config), so it migrates to a
 * new phone and rides the app's backup with the rest of the settings. Reads are Compose state, so a change redraws the chrome.
 */
public class NavModePrefs private constructor(context: NavContext) : NavModeStore {
    private val prefs = platformNavModeStore(platformAppContext(context))
    private val modes = mutableStateMapOf<String, SecondRowMode>().also { map ->
        for ((k, v) in prefs.all()) {
            if (k.startsWith(MODE_PREFIX) && v is String) SecondRowMode.of(v)?.let { map[k.removePrefix(MODE_PREFIX)] = it }
        }
    }
    private var expanded: Boolean? by mutableStateOf(prefs.getBoolean(KEY_EXPANDED))

    override fun mode(sectionId: String): SecondRowMode? = modes[sectionId]

    override fun setMode(sectionId: String, mode: SecondRowMode?) {
        if (mode == null) { modes.remove(sectionId); prefs.putString(MODE_PREFIX + sectionId, null) }
        else { modes[sectionId] = mode; prefs.putString(MODE_PREFIX + sectionId, mode.declared) }
    }

    override fun sideExpanded(): Boolean? = expanded

    override fun setSideExpanded(expanded: Boolean) {
        this.expanded = expanded
        prefs.putBoolean(KEY_EXPANDED, expanded)
    }

    public companion object {
        public const val NAME: String = NAV_MODES_STORE
        public const val KEY_EXPANDED: String = "side_expanded"
        public const val MODE_PREFIX: String = "mode."

        @Volatile private var instance: NavModePrefs? = null

        /** The process's one store: the chrome that reads it and the Configs card that writes it must be the same object. */
        public fun of(context: NavContext): NavModePrefs =
            instance ?: platformNavLocked(this) { instance ?: NavModePrefs(context).also { instance = it } }
    }
}

/** The enclosing store (null outside [ProvideNavModes]: every section then draws as declared). */
public val LocalNavModeStore = staticCompositionLocalOf<NavModeStore?> { null }

/** The app's persisted store: the process's one [NavModePrefs]. */
@Composable
public fun rememberNavModePrefs(): NavModePrefs {
    val ctx = navContext()
    return remember(ctx) { NavModePrefs.of(ctx) }
}
