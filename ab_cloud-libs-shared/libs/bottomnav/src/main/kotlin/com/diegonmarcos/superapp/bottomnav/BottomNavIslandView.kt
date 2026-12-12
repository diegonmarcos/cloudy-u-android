package com.diegonmarcos.superapp.bottomnav

import android.content.Context
import android.util.AttributeSet
import android.view.View
import android.view.ViewGroup
import android.view.ViewTreeObserver
import android.widget.ScrollView
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.AbstractComposeView
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowInsetsCompat

/**
 * [BottomNavIsland] for an app whose shell is still an XML layout (superapp, cloud-me,
 * cloud-wallet — #531). It is a Compose HOST, not a View port: everything it draws is the
 * island, so the geometry every app shows is the one this module measures. What it adds is the
 * View-side contract those shells already speak:
 *
 *  - [items] / [selectedId] are plain properties. Setting [selectedId] only MOVES the pill; it
 *    never calls back, so a shell syncing the bar to where it navigated needs no re-entry guard.
 *  - a tap on an unselected item calls [onSelect], a tap on the selected one [onReselect]. The
 *    host decides whether the pill moves, by setting [selectedId].
 *  - the system-bar clearance is MEASURED, not configured (#477): the island is lifted by the live
 *    bottom inset minus whatever room the host layout already leaves below it (a padded shell, a
 *    fitsSystemWindows root, a bottom margin), so a host that pads for the bars and one that does
 *    not both land the island the same distance above the gesture bar, and none lifts it twice.
 *  - there is no colour scheme, size or inset to pass: [BottomNavIslandImpl] is the one island
 *    every host renders, in [FleetChrome]'s colours.
 *  - [collapseOnScrollIn] drives [collapsed] from the host's own scrolling content (#673). Until
 *    it existed, [collapsed] was a property nothing in a View shell ever wrote, so #532's
 *    scroll-collapse reached the Compose hosts only.
 *  - #2045 the scroll policy in force ([scrollPolicy], else the app's nav UI settings: scroll-hide on = [ChromeScrollPolicy.Hide], the
 *    fleet default) decides what [collapsed] does: under Hide the island slides away entirely ([hidden]) on a downward scroll and comes
 *    back on an upward one, as the bars of every Compose shell do; under Shrink / Pinned it folds to its icons as before. [onHiddenChange]
 *    hands the state to the host's own top bar (the SuperApp's toolbar island), so both bars leave and return together.
 *  - #2099 under Hide the hide follows the lib's ONE gesture rule ([BottomNavCollapse] / [chromeGestureStep], the Compose shells' own):
 *    the touch that hid the bars cannot bring them back by reversing; they return on a scroll up in a LATER gesture. The host feeds the
 *    window's touch through [onWindowTouch] (one call in its Activity's dispatchTouchEvent); it writes no hide logic of its own.
 */
public class BottomNavIslandView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
) : AbstractComposeView(context, attrs) {

    public var items: List<BottomNavViewItem> by mutableStateOf(emptyList())
    public var selectedId: String? by mutableStateOf(null)
    /** The SCROLL state: a downward scroll sets it, an upward one clears it (under Hide, only in a later gesture: #2099). Under the Hide policy it hides the island ([hidden]). */
    public var collapsed: Boolean by mutableStateOf(false)
    /**
     * #2099 the host's TOP bar (SuperApp's toolbar island): the island owns the one hide state, so this bar leaves upward and
     * returns with it, and the room it reserves above [collapseOnScrollIn]'s content is released and restored, both animated.
     * Set once by the host; no hide code of its own.
     */
    public var topBar: View? = null
    /** #2045 the host's scroll policy override (null = the app's nav UI settings, [currentScrollPolicy]). */
    public var scrollPolicy: ChromeScrollPolicy? by mutableStateOf(null)
    private var policyInForce: ChromeScrollPolicy by mutableStateOf(ChromeScrollPolicy.Hide)
    /** #2045 the island is away: a downward scroll under the Hide policy (the fleet default). */
    public val hidden: Boolean get() = collapsed && policyInForce == ChromeScrollPolicy.Hide
    /** #2045 called with [hidden] each time it changes (and once on the first frame), for the host's top bar to follow. */
    public var onHiddenChange: (Boolean) -> Unit = {}
    /** A test's injected clearance; null = the clearance this view measures for itself. Internal: no app sets it. */
    internal var insetsOverride: WindowInsets? by mutableStateOf(null)
    public var itemModifier: (String) -> Modifier by mutableStateOf<(String) -> Modifier>({ Modifier })
    public var onSelect: (String) -> Unit = {}
    public var onReselect: (String) -> Unit = {}

    // #673 the scroll driver's state. [collapseOnScrollIn] REPLACES rather than stacks: the
    // superapp re-configures the bar on every Apps/Admin mode change, and a listener per call
    // would leave the bar driven by as many observers as the user has switched modes.
    private var collapseContent: ViewGroup? = null
    private var collapseListener: ViewTreeObserver.OnScrollChangedListener? = null
    private var collapseOffset: Int = 0
    // #2099 while the content's reserved room animates (and a moment after), a scroll offset that moved only because the page
    // was resized (a ScrollView clamping to its new, taller viewport) is not the user's scroll: it must not flip the hide state back.
    private var releaseSettlesAt = 0L
    private var releaseAnimator: android.animation.ValueAnimator? = null

    /**
     * Drive [collapsed] from the scrolling views inside [content] (#673): scrolling the content
     * down collapses the island to icons, scrolling back up restores the labels.
     *
     * The rule is [collapseFor] — the SAME function [BottomNavCollapse] applies to its own delta,
     * so a View shell and a Compose shell collapse on one definition rather than two that can
     * drift. Called ONCE by the host: pages swapped into [content] later are picked up on their
     * own, so a shell adopting the bar writes no Kotlin beyond this call. It only observes:
     * nothing here consumes a scroll or an inset, so #477's read-never-consume rule holds by
     * construction.
     *
     * Two notification channels, ONE measurement ([onContentScrolled]) and one rule. A scroll
     * listener on each scrolling view is the channel that does the work; the window's
     * ViewTreeObserver is the backstop. The direct listener exists because View.onScrollChanged
     * reaches the ViewTreeObserver only while the view is attached to a window, and calls a
     * directly-registered listener unconditionally. A second notification for the same scroll is
     * harmless: it re-measures the same offset and reads a delta of zero.
     *
     * Scoped to [content]'s own subtree, so scrolling elsewhere in the window — a navigation
     * drawer's list — measures a zero delta and leaves the bar alone.
     *
     * LIMITATION: the offset is [scrolledOffset], which reads [View.getScrollY]. That is the real
     * scrolled distance for every surface the View shells use (android.widget.ScrollView and
     * androidx NestedScrollView) and always 0 for a RecyclerView, which scrolls by moving its
     * children instead. A RecyclerView content pane would leave the bar expanded. [scrolledOffset]
     * is the ONE function that has to change for that, which is why the limitation is localized
     * there rather than spread across the shells.
     */
    public fun collapseOnScrollIn(content: ViewGroup) {
        detachCollapse()
        collapseContent = content
        collapseListener = ViewTreeObserver.OnScrollChangedListener { onContentScrolled() }
        removeOnAttachStateChangeListener(collapseAttachment)
        addOnAttachStateChangeListener(collapseAttachment)
        // The direct channel, and the one that does the work. Views added to the content host
        // later — every fragment the shell swaps in — are picked up by the layout hook.
        content.removeOnLayoutChangeListener(collapseLayout)
        content.addOnLayoutChangeListener(collapseLayout)
        hookScrollables(content)
        attachCollapse()
    }

    /**
     * The same collapse, fed by Compose scrolling instead of View scroll offsets: attach it with
     * Modifier.nestedScroll around a Compose page (ui-kit's KitScroll hands it to every KitComposeFragment page).
     * A Compose list moves no View's scrollY, so [collapseOnScrollIn] alone cannot see it. Observes only - consumes nothing.
     */
    public val composeScroll: androidx.compose.ui.input.nestedscroll.NestedScrollConnection =
        object : androidx.compose.ui.input.nestedscroll.NestedScrollConnection {
            override fun onPreScroll(
                available: androidx.compose.ui.geometry.Offset,
                source: androidx.compose.ui.input.nestedscroll.NestedScrollSource,
            ): androidx.compose.ui.geometry.Offset {
                // #2099 under Hide the lib's ONE gesture machine decides (a reversal in the touch that hid the bars keeps them away);
                // the fold of Shrink / Pinned keeps [collapseFor]. y goes negative as the content travels down.
                if (policyInForce == ChromeScrollPolicy.Hide) hideStep { gestures.onPreScroll(available, source) }
                else collapsed = collapseFor(collapsed, -available.y)
                return androidx.compose.ui.geometry.Offset.Zero
            }

            override suspend fun onPreFling(available: androidx.compose.ui.unit.Velocity): androidx.compose.ui.unit.Velocity {
                gestures.onPreFling(available)   // the finger is up: the gesture ends, its fling still belongs to it
                return androidx.compose.ui.unit.Velocity.Zero
            }
        }

    // ── #2099 the ONE scroll-hide gesture rule, the lib's: the island does not keep a copy ───────────────────────────────
    //
    // Under the Hide policy the island's [collapsed] follows libs:bottomnav's gesture machine ([BottomNavCollapse] /
    // [chromeGestureStep]), the same one every Compose shell's chrome runs: a downward scroll hides the bars and LATCHES them for the
    // rest of that touch (a reversal while the finger is still down, or that gesture's fling, does not bring them back); they come back
    // only on a scroll up in a LATER gesture (the finger lifted, then a new touch). The touch reaches it through [onWindowTouch] and
    // the lib's one finger watcher ([ChromeTouchWatch]), the same one [chromeScroll] feeds.

    /** The lib's gesture machine, under Hide (its policy is only consulted when [policyInForce] is Hide). */
    private val gestures = BottomNavCollapse().apply { policy = ChromeScrollPolicy.Hide }
    private val touch = ChromeTouchWatch(gestures)
    private val touchSlop: Float by lazy { android.view.ViewConfiguration.get(context).scaledTouchSlop.toFloat() }

    /**
     * #2099 the window's raw touch, for the gesture rule: the host Activity calls this from its dispatchTouchEvent (before super, so
     * every touch in the window is seen, whichever view takes it). It observes only and never consumes. A finger-down starts a
     * gesture, ACTION_UP / ACTION_CANCEL ends it, and a finger dragging down the screen is a scroll up (a reveal on a new gesture only).
     */
    public fun onWindowTouch(ev: android.view.MotionEvent) {
        when (ev.actionMasked) {
            android.view.MotionEvent.ACTION_DOWN -> hideStep { touch.onDown(ev.x, ev.y) }
            android.view.MotionEvent.ACTION_MOVE -> hideStep { touch.onMove(ev.x, ev.y, touchSlop) }
            android.view.MotionEvent.ACTION_UP, android.view.MotionEvent.ACTION_CANCEL -> hideStep { touch.onUp() }
        }
    }

    /**
     * One step of the machine under Hide, mirrored into [collapsed] when the machine moved. A host that brought the bars back itself
     * ([collapsed] = false) restores the machine first, so the next downward scroll hides them again.
     */
    private inline fun hideStep(step: () -> Unit) {
        val hide = policyInForce == ChromeScrollPolicy.Hide
        if (hide && !collapsed && gestures.hidden) gestures.restore()
        val was = gestures.hidden
        step()
        if (hide && gestures.hidden != was) collapsed = gestures.hidden
    }

    /** One scroll event, from either channel: re-measure the offset and apply the rule once. */
    private fun onContentScrolled() {
        val content = collapseContent ?: return
        val now = scrolledOffset(content)
        if (android.os.SystemClock.uptimeMillis() < releaseSettlesAt) { collapseOffset = now; return }
        val delta = (now - collapseOffset).toFloat()
        // #2099 under Hide the lib's ONE gesture machine decides ([hideStep]); the fold of Shrink / Pinned keeps [collapseFor]
        if (policyInForce == ChromeScrollPolicy.Hide) hideStep { gestures.onScrollDelta(delta) } else collapsed = collapseFor(collapsed, delta)
        collapseOffset = now
    }

    private val collapseScroll = View.OnScrollChangeListener { _, _, _, _, _ -> onContentScrolled() }

    private val collapseLayout = View.OnLayoutChangeListener { _, _, _, _, _, _, _, _, _ ->
        // A fragment that just arrived is only measurably scrollable once it has been laid out,
        // which is also the moment it becomes possible to hook.
        collapseContent?.let { hookScrollables(it) }
    }

    /**
     * Put the direct listener on every view under [root] that can scroll vertically. Idempotent —
     * the slot holds one listener and this sets the same one — and re-run after every layout, so a
     * page swapped in later is covered without the host re-configuring anything.
     *
     * Only scrollable views are touched, so the single OnScrollChangeListener slot is taken on the
     * few views that have scroll to report rather than on the whole tree.
     */
    private fun hookScrollables(root: View) {
        if (root === this) return
        // A ScrollView is hooked on sight. canScrollVertically alone is a LAYOUT-dependent answer —
        // false until the view has been measured — so a page hooked at the moment it is added would
        // be missed; by type it cannot be. android.widget, so this costs no dependency, and it is
        // every scrolling surface the View shells actually have. canScrollVertically then covers
        // the rest (NestedScrollView, and a RecyclerView once laid out).
        if (root is ScrollView || root.canScrollVertically(1) || root.canScrollVertically(-1)) {
            root.setOnScrollChangeListener(collapseScroll)
        }
        if (root is ViewGroup) {
            for (i in 0 until root.childCount) hookScrollables(root.getChildAt(i))
        }
    }

    /** Re-arm on the live observer, removing first so no call can leave two listeners behind. */
    private fun attachCollapse() {
        val listener = collapseListener ?: return
        val content = collapseContent ?: return
        val observer = content.viewTreeObserver?.takeIf { it.isAlive } ?: return
        observer.removeOnScrollChangedListener(listener)
        observer.addOnScrollChangedListener(listener)
        collapseOffset = scrolledOffset(content)
    }

    private fun detachCollapse() {
        val listener = collapseListener ?: return
        collapseContent?.viewTreeObserver?.takeIf { it.isAlive }?.removeOnScrollChangedListener(listener)
    }

    // A listener rather than an onAttachedToWindow override: AbstractComposeView overrides both
    // window-attach callbacks to run the composition, and hooking alongside it keeps this driver
    // out of the way of that.
    private val collapseAttachment = object : View.OnAttachStateChangeListener {
        // The observer a DETACHED view hands out is a floating one that is merged away on attach,
        // so the listener has to be re-armed on the window's own observer here.
        override fun onViewAttachedToWindow(v: View): Unit = attachCollapse()

        override fun onViewDetachedFromWindow(v: View): Unit = detachCollapse()
    }

    // ── #2099 the one hide state: bars away, their room released ────────────────────────

    /** Called when [hidden] changes (and once on the first frame): publishes the window's hide state, moves the top bar, releases the room. */
    private fun applyHidden(away: Boolean) {
        chromeHideState().hidden = away
        topBar?.let { slideChromeBar(it, away) }
        releaseContentRoom(away)
        onHiddenChange(away)
    }

    /**
     * Another host that reserves the bars' room (the shell's modal overlay container pads exactly like its page container): it is
     * released and restored with [collapseOnScrollIn]'s content. Called once by the host, like [collapseOnScrollIn].
     */
    public fun releaseRoomIn(host: ViewGroup) { if (host !in extraRoomHosts) extraRoomHosts += host }

    private val extraRoomHosts = mutableListOf<ViewGroup>()
    private val reservedRoom = HashMap<ViewGroup, IntArray>()

    /**
     * The room the bars reserve above and below the content host ([collapseOnScrollIn]'s content, only when the host named one:
     * the shell's page container, plus every [releaseRoomIn] host) goes to the page while the bars are away and comes back with
     * them. The top room is released only when a [topBar] leaves with it. The reserved values are read when the bars LEAVE (never
     * while released), so a host that re-pads its container later is honoured on the next hide.
     */
    private fun releaseContentRoom(away: Boolean) {
        val hosts = listOfNotNull(collapseContent?.takeIf { it !== parent }) + extraRoomHosts
        if (hosts.isEmpty()) return
        releaseAnimator?.cancel()
        val moves = hosts.mapNotNull { h ->
            if (away) reservedRoom[h] = intArrayOf(h.paddingTop, h.paddingBottom)
            val keep = reservedRoom[h] ?: return@mapNotNull null
            val toTop = if (away && topBar != null) 0 else if (topBar != null) keep[0] else h.paddingTop
            val toBottom = if (away) 0 else keep[1]
            arrayOf<Any>(h, h.paddingTop, h.paddingBottom, toTop, toBottom)
        }
        if (moves.isEmpty()) return
        releaseSettlesAt = android.os.SystemClock.uptimeMillis() + RELEASE_MS + RELEASE_SETTLE_MS
        releaseAnimator = android.animation.ValueAnimator.ofFloat(0f, 1f).apply {
            duration = RELEASE_MS
            addUpdateListener {
                val f = it.animatedFraction
                for (m in moves) {
                    val h = m[0] as ViewGroup
                    val fromTop = m[1] as Int; val fromBottom = m[2] as Int; val toTop = m[3] as Int; val toBottom = m[4] as Int
                    h.setPadding(h.paddingLeft, animatedPadding(fromTop, toTop, f), h.paddingRight, animatedPadding(fromBottom, toBottom, f))
                }
            }
            start()
        }
    }

    // ── the measured clearance ──────────────────────────────────────────────────────────

    /** The bottom system-bar / cutout inset last dispatched to this view (0 when an ancestor consumed it). */
    private var dispatchedBottom by mutableIntStateOf(0)

    /** The room the host layout leaves between this view's bottom edge and the window's. */
    private var roomBelow by mutableIntStateOf(0)

    override fun onApplyWindowInsets(insets: android.view.WindowInsets): android.view.WindowInsets {
        val compat = WindowInsetsCompat.toWindowInsetsCompat(insets, this)
        val bars = compat.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
        dispatchedBottom = bars.bottom
        return super.onApplyWindowInsets(insets)
    }

    private val measureRoom = ViewTreeObserver.OnGlobalLayoutListener {
        val decor = rootView ?: return@OnGlobalLayoutListener
        val at = IntArray(2)
        getLocationInWindow(at)
        roomBelow = (decor.height - (at[1] + height)).coerceAtLeast(0)
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        viewTreeObserver.addOnGlobalLayoutListener(measureRoom)
        // The fleet's scroll-collapse is not optional (#673): a host that never named its content gets
        // its own parent, so the bar collapses on the same gesture in every View shell.
        if (collapseContent == null) (parent as? ViewGroup)?.let { collapseOnScrollIn(it) }
    }

    override fun onDetachedFromWindow() {
        viewTreeObserver.removeOnGlobalLayoutListener(measureRoom)
        super.onDetachedFromWindow()
    }

    @Composable
    override fun Content() {
        // A host resolves icons by name (getIdentifier), which returns 0 when the name is wrong or
        // the release shrinker stripped the drawable. painterResource(0) throws
        // Resources.NotFoundException on the first frame (Cloud Notes crashed at launch this way),
        // so a missing icon draws a neutral dot instead of taking the app down.
        val entries = items.map { BottomNavEntry(it.id, it.label, navIcon(it.icon)) }
        val tap: (BottomNavEntry) -> Unit = { if (it.id == selectedId) onReselect(it.id) else onSelect(it.id) }
        val modify = itemModifier
        val clearance = insetsOverride ?: WindowInsets(0, 0, 0, (dispatchedBottom - roomBelow).coerceAtLeast(0))
        // #2045 Hide (the fleet default): the island leaves on a downward scroll; Shrink / Pinned keep the fold to icons
        val policy = scrollPolicy ?: currentScrollPolicy()
        androidx.compose.runtime.SideEffect {
            // #2099 a policy change starts the gesture machine afresh; switching scroll-hide ON shows the bars, so the machine and the
            // island agree (a fold left by Shrink is not a hide the machine latched)
            if (policyInForce != policy) { policyInForce = policy; gestures.restore(); if (policy == ChromeScrollPolicy.Hide) collapsed = false }
        }
        val away = collapsed && policy == ChromeScrollPolicy.Hide
        androidx.compose.runtime.LaunchedEffect(away) { applyHidden(away) }
        androidx.compose.animation.AnimatedVisibility(
            visible = !away,
            enter = androidx.compose.animation.slideInVertically { it } + androidx.compose.animation.fadeIn(),
            exit = androidx.compose.animation.slideOutVertically { it } + androidx.compose.animation.fadeOut(),
        ) {
            BottomNavIslandImpl(entries, selectedId, tap, Modifier, collapsed, clearance) { modify(it.id) }
        }
    }
}

/**
 * How far [root]'s subtree is scrolled, in pixels, as the sum of every view's own scroll offset.
 * A sum rather than a search: which descendant scrolls changes every time the host swaps a
 * fragment, and summing needs no knowledge of that. Only views that actually scroll contribute,
 * so an unscrolled tree reads 0 and a delta of 0 leaves the bar where it is.
 *
 * This is the one place the driver's RecyclerView limitation lives — see
 * [BottomNavIslandView.collapseOnScrollIn].
 */
internal fun scrolledOffset(root: View): Int {
    var total = root.scrollY
    if (root is ViewGroup) {
        for (i in 0 until root.childCount) total += scrolledOffset(root.getChildAt(i))
    }
    return total
}

/** The island's test tags, for a HOST's tests that measure the island it configured. */
public object BottomNavTags {
    public const val ISLAND: String = TAG_ISLAND
    public fun item(id: String): String = itemTag(id)
    public fun icon(id: String): String = iconTag(id)
    public fun label(id: String): String = labelTag(id)
}

/**
 * [id]'s drawable, or a neutral dot when a by-name lookup returned 0 (never a crash). The dot is
 * built in code: the lib ships no drawables (BottomNavIslandTest).
 */
@Composable
internal fun navIcon(id: Int): Painter =
    if (id != 0) painterResource(id) else rememberVectorPainter(MissingNavIcon)

private val MissingNavIcon: ImageVector =
    ImageVector.Builder("bottomnav_missing_icon", 24.dp, 24.dp, 24f, 24f)
        .addPath(addPathNodes("M12,7a5,5 0,1 1,0 10a5,5 0,1 1,0 -10z"), fill = SolidColor(Color.White))
        .build()

private const val RELEASE_MS = 180L
private const val RELEASE_SETTLE_MS = 120L

/** A top bar leaves upward (by its own bottom edge) and fades while the chrome is away, and comes back in place. The fleet's one motion. */
public fun slideChromeBar(bar: View, away: Boolean) {
    bar.animate().cancel()
    bar.animate().translationY(if (away) -(bar.bottom.toFloat().coerceAtLeast(bar.height.toFloat())) else 0f)
        .alpha(if (away) 0f else 1f).setDuration(RELEASE_MS).start()
}
