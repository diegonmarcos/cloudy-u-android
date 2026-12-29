package com.diegonmarcos.superapp.bottomnav

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import kotlin.concurrent.Volatile

/**
 * The persisted [NavUiStore]: the user's nav mode (Classic / Clean) and scroll-hide choice for THIS app, in the `nav_ui`
 * SharedPreferences. It is declared in the fleet manifest (libs:fleetconfig-model, class config), so it migrates to a new phone and
 * rides the app's backup with the rest of the settings. Reads are Compose state, so a change redraws the chrome at once.
 */
public class NavUiPrefs internal constructor(context: NavContext) : NavUiStore {
    private val app = platformAppContext(context)
    // The SharedPreferences file and the global pin are read OFF the main thread (StrictMode caught a 1.4-2.9 s disk read here at
    // CG-Omniverse launch): the chrome draws the app's declared default for that moment, then redraws with the stored choice.
    private val prefs by lazy { platformNavUiStore(app) }
    private var chosenMode: NavUiMode? by mutableStateOf(null)
    private var chosenScrollHide: Boolean? by mutableStateOf(null)
    @Volatile private var touched = false

    // The runtime nav walk (cloud-android-nav-walk.py) drives the pages through the Classic title dropdown: it pins the mode with the global
    // setting `cloud_nav_ui_mode` (only adb or the system can write it). Unset on a phone: the user's choice stands.
    private var pinned: NavUiMode? by mutableStateOf(null)

    init {
        platformBackground("nav-ui-prefs") {
            val p = prefs
            pinned = runCatching {
                platformGlobalSetting(app, GLOBAL_PIN)?.let { v -> NavUiMode.entries.firstOrNull { it.declared == v } }
            }.getOrNull()
            // a choice the user made meanwhile wins over the stored one
            if (!touched) {
                chosenMode = NavUiMode.entries.firstOrNull { it.declared == p.getString(KEY_MODE) }
                chosenScrollHide = p.getBoolean(KEY_SCROLL_HIDE)
            }
        }
    }

    override fun mode(): NavUiMode? = pinned ?: chosenMode

    override fun setMode(mode: NavUiMode?) {
        touched = true
        chosenMode = mode
        prefs.putString(KEY_MODE, mode?.declared)
    }

    override fun scrollHide(): Boolean? = chosenScrollHide

    override fun setScrollHide(on: Boolean?) {
        touched = true
        chosenScrollHide = on
        prefs.putBoolean(KEY_SCROLL_HIDE, on)
    }

    public companion object {
        public const val NAME: String = NAV_UI_STORE
        public const val KEY_MODE: String = "nav_mode"
        public const val KEY_SCROLL_HIDE: String = "scroll_hide"
        public const val GLOBAL_PIN: String = "cloud_nav_ui_mode"

        @Volatile private var instance: NavUiPrefs? = null

        /** The process's one store: the chrome that reads it and the Configs card that writes it must be the same object. */
        public fun of(context: NavContext): NavUiPrefs =
            instance ?: platformNavLocked(this) { instance ?: NavUiPrefs(context).also { instance = it } }
    }
}

/** The app's persisted store: the process's one [NavUiPrefs]. */
@Composable
public fun rememberNavUiPrefs(): NavUiPrefs {
    val ctx = navContext()
    return remember(ctx) { NavUiPrefs.of(ctx) }
}

/** The settings in force: the user's choice (the enclosing [LocalNavUiStore], else the persisted prefs) over the app's [LocalNavUiDefault]. */
@Composable
public fun rememberNavUiSettings(): NavUiSettings = resolveNavUi(LocalNavUiDefault.current, LocalNavUiStore.current ?: rememberNavUiPrefs())

/** The settings of the enclosing shared scaffold ([ProvideNavUi]), else resolved here: a bar reads this and is never without. */
@Composable
public fun currentNavUi(): NavUiSettings = LocalNavUiSettings.current ?: rememberNavUiSettings()

/** The scroll policy in force: a host's override ([LocalChromeScrollPolicy]), else the settings' (scroll-hide on = [ChromeScrollPolicy.Hide]). */
@Composable
public fun currentScrollPolicy(): ChromeScrollPolicy = LocalChromeScrollPolicy.current ?: currentNavUi().scrollPolicy()

/** Resolves the settings once for everything in [content] (an outer scaffold's win), so every bar below agrees. */
@Composable
public fun ProvideNavUi(content: @Composable () -> Unit) {
    if (LocalNavUiSettings.current != null) { content(); return }
    val settings = rememberNavUiSettings()
    CompositionLocalProvider(LocalNavUiSettings provides settings, content = content)
}

/** The first row's fill: [NavTokens.topRowFill], transparent in every mode, so no bar paints a grey box behind the app. */
@Composable
public fun navTopRowFill(): Color = (LocalNavTokens.current ?: NavTokens()).topRowFill
