package com.diegonmarcos.superapp.fleetconfigs

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.diegonmarcos.superapp.bottomnav.NavContext

/** #2484 a shared Configs page asked for while a scaffold is on screen: it is drawn inside that scaffold, under Settings. */
public class FleetInlineConfigs(
    public val page: FleetConfigsPage,
    public val startId: String?,
    public val onDismiss: () -> Unit,
    public val onAppConfigs: () -> Unit,
)

/**
 * #2484 what Settings needs from the rest of the chrome: which windows host the shared scaffold (there every Configs page is drawn
 * inline, never as a second screen), the Configs request being drawn, a navigation that leaves Settings, and the bottom bar's top edge.
 */
public object FleetSettingsRoute {
    private val hosts = mutableStateListOf<NavContext>()
    public var inline: FleetInlineConfigs? by mutableStateOf(null)

    /** A Configs tab id asked for from outside the window (a launcher shortcut, a page's button): the scaffold opens it inline. */
    public var pending: String? by mutableStateOf(null)

    /** Bumped by every navigation from the bottom bar: Settings closes. */
    public var closes: Int by mutableIntStateOf(0)
        private set

    /** The window y of the bottom bar's top edge (NaN = none on screen): Settings ends there, so the bar stays usable. */
    public var barTop: Float by mutableFloatStateOf(Float.NaN)

    public fun hosts(ctx: NavContext): Boolean = ctx in hosts
    internal fun host(ctx: NavContext) { hosts.add(ctx) }
    internal fun unhost(ctx: NavContext) { hosts.remove(ctx) }

    public fun closeInline() {
        inline?.let { inline = null; it.onDismiss() }
    }

    public fun close() {
        closeInline()
        closes++
    }
}

/** A back press closes what is open ([platformBack] is the platform's). */
@Composable
internal fun FleetBackHandler(onBack: () -> Unit) { platformBack(onBack) }
