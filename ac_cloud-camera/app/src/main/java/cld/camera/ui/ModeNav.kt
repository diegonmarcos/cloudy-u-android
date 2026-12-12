package cld.camera.ui

import android.view.View
import android.view.ViewGroup
import android.widget.Toast
import androidx.camera.extensions.ExtensionMode
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import cld.camera.CameraMode
import cld.camera.R
import com.diegonmarcos.superapp.bottomnav.BottomNavIslandView
import com.diegonmarcos.superapp.bottomnav.BottomNavViewItem
import com.diegonmarcos.superapp.bottomnav.ChromeScrollPolicy
import com.diegonmarcos.superapp.bottomnav.NavDecl
import com.diegonmarcos.superapp.bottomnav.NavPage
import com.diegonmarcos.superapp.bottomnav.NavSection
import com.diegonmarcos.superapp.bottomnav.PageTabsView

/**
 * #868 THE camera mode switcher: libs:bottomnav's island and page strip in place of the
 * hand-rolled snapping TabLayout (ui/BottomTabLayout.kt, deleted).
 *
 * The modes are build.json::ui. The island carries the five families (QR Code | Objects | Camera | Video | VR)
 * and the Camera family's `pages` are the photo flavours (Auto, Face retouch, Portrait, Night,
 * HDR, Camera) as a [PageTabsView] strip above it. Every declared id is the lower-cased
 * [CameraMode] name, so nothing here maps ids to modes by hand.
 *
 * Which modes can RUN is decided at run time (a vendor extension may or may not be usable), but
 * what is SHOWN never is: the island carries every declared item and the strip every declared page
 * from the first frame, and a mode the device cannot run is greyed and disabled with a reason
 * ([reasonOf], spoken as its state and toasted on a tap) instead of vanishing (the 2026-12 report: the
 * modes were no longer visible on the phone). Swiping the preview walks the flat list of the modes
 * that can run ([modeAt] / [selectedIndex]), which is the declaration's order.
 *
 * The island is the icons-only form ([BottomNavIslandView.collapsed]) under [ChromeScrollPolicy.Pinned].
 * Since #2045 the fleet's default policy (Hide) turns `collapsed` into "the island has slid away", so the
 * unpinned compact island was hidden for good on every phone: the camera has no scrolling content
 * and nothing could ever bring it back. Pinned keeps the compact form and never moves it.
 *
 * It owns no camera logic: a tap on an island item or a strip pill is handed to [onPick], and
 * the host (MainActivity.finalizeMode) switches the camera and calls [select] back.
 */
class ModeNav(
    /** What camera_mode_tabs lays out: the strip above the island. Hidden/shown as one. */
    val view: ViewGroup,
    private val island: BottomNavIslandView,
    private val strip: PageTabsView,
    private val decl: NavDecl,
    /** #1839 an island item that is a page of its own, not a camera mode (the Scanner), was tapped. */
    private val onLaunch: (String) -> Unit = {},
    /** Why a mode the device cannot run is greyed (spoken as the item's state, toasted on a tap). Null = the app's strings. */
    reasonFor: ((CameraMode) -> String)? = null,
    private val onPick: (CameraMode) -> Unit,
) {
    private val reasonOf: (CameraMode) -> String = reasonFor ?: { m ->
        view.context.getString(
            if (m.extensionMode != ExtensionMode.NONE) R.string.mode_unavailable_extension
            else R.string.mode_unavailable_secure
        )
    }

    /** The bar's sections first, then the declared sections the bar does not carry (the Filters/VR mode: its button is on the Camera page). */
    private val allSections: List<NavSection> =
        decl.bottomSections() + decl.sections.filter { s -> decl.bottomSections().none { it.id == s.id } }

    /** Called whenever the highlight moves (the host shows or hides the Filters button with it). */
    var onSelected: ((CameraMode?) -> Unit)? = null

    private var available: List<CameraMode> = emptyList()

    /** False until the first [setModes]: nothing is greyed before the camera has said what it can run. */
    private var known = false

    /** The island items (section ids) greyed because none of their modes can run on this device. */
    var disabledItems: Set<String> = emptySet()
        private set

    /** The strip pages (mode ids) greyed because the device cannot run them. */
    var disabledPages: Set<String> = emptySet()
        private set
    private val lastInSection = HashMap<String, CameraMode>()

    /** The mode the highlight is on, or null before the first [setModes]. */
    var selected: CameraMode? = null
        private set

    /** Taps are ignored while false (a video-only screen has no mode to switch to). */
    var isEnabled: Boolean = true

    var visibility: Int
        get() = view.visibility
        set(v) { view.visibility = v }

    var alpha: Float
        get() = view.alpha
        set(v) { view.alpha = v }

    var isClickable: Boolean
        get() = view.isClickable
        set(v) { view.isClickable = v }

    /** The available modes in the declaration's order. */
    val modes: List<CameraMode> get() = available
    val tabCount: Int get() = available.size
    val selectedIndex: Int get() = selected?.let { available.indexOf(it) } ?: -1
    fun modeAt(index: Int): CameraMode? = available.getOrNull(index)
    fun getAllModes(): Set<CameraMode> = available.toSet()

    /** Every declared bar item, in the declaration's order (what the island always shows). */
    val itemIds: List<String> get() = island.items.map { it.id }

    /** Every declared page of the family the strip is on (what the strip always shows). */
    val pageIds: List<String> get() = strip.pages.map { it.id }

    init {
        island.onSelect = { id ->
            val s = decl.section(id)
            if (s != null) {
                if (id in disabledItems) {
                    explain(modesOf(s).firstOrNull())
                } else if (isLauncher(s)) {
                    onLaunch(s.id)
                    // The Scanner is a page of its own: the highlight stays on the camera mode.
                    island.selectedId = selected?.let { m -> sectionOf(m)?.id?.takeIf { it in decl.bottomNav } }
                } else {
                    pick(modeOfSection(s))
                }
            }
        }
        island.onReselect = {}
        // The smaller nav: icons only, no labels (the island's own compact form).
        island.collapsed = true
        // Pinned: under the fleet's default Hide policy `collapsed` slides the island out of sight (#2045).
        island.scrollPolicy = ChromeScrollPolicy.Pinned
        strip.underTopChrome = false
        // #2099 CAM4 a page the device cannot run is dimmed by the strip itself (NavPage.enabled) and a tap on it toasts its
        // reason (NavPage.unavailableReason) in the lib; only a usable page reaches onSelect.
        strip.onSelect = { page -> modeOf(page.id)?.let { pick(it) } }
        strip.onReselect = {}
        strip.visibility = View.GONE
        // Every declared item is on screen before the camera has reported anything.
        render()
    }

    private fun pick(mode: CameraMode?) {
        if (mode != null && isEnabled && mode in available) onPick(mode)
    }

    private fun explain(mode: CameraMode?) {
        if (mode != null && isEnabled) Toast.makeText(view.context, reasonOf(mode), Toast.LENGTH_SHORT).show()
    }

    /** The modes the camera can run right now, [current] highlighted. Cheap to call again; shows every declared item either way. */
    fun setModes(offered: Set<CameraMode>, current: CameraMode?) {
        available = allSections.flatMap { s -> modesOf(s) }.filter { it in offered }
        known = true
        render()
        select(current?.takeIf { it in available } ?: available.firstOrNull())
    }

    /** The island's items: EVERY declared bar section; the ones that cannot run are greyed, never dropped. */
    private fun render() {
        val bar = decl.bottomSections()
        disabledItems = if (!known) emptySet()
            else bar.filter { s -> !isLauncher(s) && modesOf(s).none { it in available } }.map { it.id }.toSet()
        disabledPages = if (!known) emptySet()
            else allSections.flatMap { s -> s.pages }.map { it.id }.filter { id -> modeOf(id)?.let { it !in available } == true }.toSet()
        val reasons = disabledItems.associateWith { id -> decl.section(id)?.let { modesOf(it).firstOrNull() }?.let(reasonOf).orEmpty() }
        island.items = bar.map { s -> BottomNavViewItem(s.id, labelOf(s), iconOf(s)) }
        island.itemModifier = { id ->
            val why = reasons[id]
            if (why == null) Modifier
            else Modifier.alpha(DISABLED_ALPHA).semantics { disabled(); stateDescription = why }
        }
    }

    /** Move the highlight to [mode] (and the strip, when its family has one). */
    fun select(mode: CameraMode?) {
        selected = mode
        val section = mode?.let { sectionOf(it) }
        island.selectedId = section?.id?.takeIf { it in decl.bottomNav }
        if (section != null && mode != null) lastInSection[section.id] = mode
        // Every declared page, usable or not; with nothing selected the default family's strip stands.
        val pages = (section ?: decl.section(decl.defaultSection.ifBlank { decl.bottomNav.firstOrNull().orEmpty() })
            ?: decl.bottomSections().firstOrNull())?.pages.orEmpty()
        strip.pages = pages.map { p ->
            val off = known && p.id in disabledPages
            p.copy(label = labelOf(p), enabled = !off, unavailableReason = if (off) modeOf(p.id)?.let(reasonOf) else null)
        }
        strip.selectedId = mode?.let { idOf(it) }
        strip.visibility = if (pages.size >= 2) View.VISIBLE else View.GONE
        onSelected?.invoke(mode)
    }

    // ── the declaration, read once ───────────────────────────────────────────────────────

    private fun modesOf(s: NavSection): List<CameraMode> =
        if (s.pages.isEmpty()) listOfNotNull(modeOf(s.id)) else s.pages.mapNotNull { modeOf(it.id) }

    /** A section that is no camera mode (no page, no CameraMode of its name): the island item opens a page of its own. */
    private fun isLauncher(s: NavSection): Boolean = s.pages.isEmpty() && modeOf(s.id) == null

    private fun sectionOf(mode: CameraMode): NavSection? =
        allSections.firstOrNull { s -> mode in modesOf(s) }

    /** Where tapping a family lands: the mode last used in it, else its Camera page, else its first. */
    private fun modeOfSection(s: NavSection): CameraMode? {
        val offered = modesOf(s).filter { it in available }
        return lastInSection[s.id]?.takeIf { it in offered }
            ?: offered.firstOrNull { it == CameraMode.CAMERA }
            ?: offered.firstOrNull()
    }

    private fun modeOf(id: String): CameraMode? = CameraMode.entries.firstOrNull { it.name.lowercase() == id }
    private fun idOf(mode: CameraMode): String = mode.name.lowercase()

    private fun labelOf(p: NavPage): String =
        modeOf(p.id)?.let { view.context.getString(it.uiName) } ?: p.label

    /** A page-less family is its one mode's label; a family with pages reads as the plain Camera. */
    private fun labelOf(s: NavSection): String {
        val mode = if (s.pages.isEmpty()) modeOf(s.id) else CameraMode.CAMERA
        return mode?.let { view.context.getString(it.uiName) } ?: s.label
    }

    private companion object {
        /** A greyed item: dim, same as a disabled control. */
        const val DISABLED_ALPHA = 0.38f
    }

    private fun iconOf(s: NavSection): Int =
        view.resources.getIdentifier("ic_mode_${s.icon}", "drawable", view.context.packageName)
            .takeIf { it != 0 } ?: R.drawable.photo
}
