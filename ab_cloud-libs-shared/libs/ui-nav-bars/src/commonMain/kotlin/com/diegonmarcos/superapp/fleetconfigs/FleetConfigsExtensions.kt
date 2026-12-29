package com.diegonmarcos.superapp.fleetconfigs

import kotlin.concurrent.Volatile
import androidx.compose.runtime.Composable

/**
 * #1443 Opt-in Configs tabs beyond the three the lib draws for every app (General | Perms | About).
 *
 * The shared Configs screen draws General | Perms | About from [FleetConfigsPage] for EVERY app that reaches it, with no
 * per-app wiring. Two further tabs — Logcat and X-Ray — are not wanted in every app's APK (they pull a log reader and an
 * on-device profiler), so they are NOT entries of [FleetConfigsPage]; an app opts in by linking the shared lib that carries
 * the tab (libs:fleetconfigs-logcat, libs:fleetconfigs-xray). Each such lib registers its tab here from a ContentProvider at
 * process start, exactly as libs:ui-nav-bars publishes its launcher shortcuts, so the app writes nothing in Kotlin.
 *
 * An opted-in tab is drawn in the shared tail of the Configs strip (#1852, #2031: {own tabs} | General, Notifications, Agents, Cache & Data, Perms,
 * Logcat, X-Ray App, Remote Control, About). An app that links neither lib shows General, Notifications, Cache & Data, Perms and About only
 * (configs-pages.json::tabs.tail.ids is the rule).
 */
public data class FleetConfigsTab(
    /** Stable tab id, distinct from every [FleetConfigsPage] id (e.g. "logcat", "xray"). */
    val id: String,
    /** Strip label. */
    val label: String,
    /** libs:ui-icons / libs:bottomnav icon key (e.g. "code", "bug"). */
    val icon: String,
    /** The page drawn when the tab is selected; [dark] is the current theme. */
    val body: @Composable (dark: Boolean) -> Unit,
)

/** The registry of opted-in Configs tabs. Thread-safe: libs register off the main thread from their init providers. */
public object FleetConfigsExtensions {
    // #2216 copy-on-write as CopyOnWriteArrayList was (a reader always sees one whole immutable list), with the write under the platform lock
    // (platformLocked: synchronized on Android, where libs register from their init providers off the main thread; the browser has one thread)
    @Volatile private var tabs: List<FleetConfigsTab> = emptyList()

    /** Register [tab], or replace a tab already registered under the same id (idempotent across repeated process inits). */
    public fun register(tab: FleetConfigsTab) {
        if (FleetConfigsPage.entries.any { it.id == tab.id }) return  // never shadow a base page
        platformLocked(this) { tabs = tabs.filterNot { it.id == tab.id } + tab }
    }

    /** The opted-in tabs, in registration order (the order they are drawn between Perms and About). */
    public fun all(): List<FleetConfigsTab> = tabs

    /**
     * The opted-in tab with [id], or null. #2031 `cache` always answers: the tab an app registered under that id (its richer page),
     * else the generic Cache & Data page of this lib; null only for a host that declares a `cache` page of its own in its strip
     * ([withTail] saw it), because that host draws its page itself.
     */
    public fun byId(id: String): FleetConfigsTab? =
        tabs.firstOrNull { it.id == id } ?: when {
            id == NOTIFICATIONS_ID -> genericNotifications
            id !in hostPages && id in genericPages -> genericPages[id]
            id == CACHE_ID && !hostDrawsCache() -> genericCache
            else -> null
        }

    /**
     * #1852 / #2031 THE shared tabs of every app's Configs, in the order they sit AFTER the `|`: General, Notifications, Agents, Cache & Data, Perms,
     * Logcat, X-Ray App, Remote Control, About (configs-pages.json::tabs.tail.ids; the app's own tabs come first, on their own row).
     */
    public val TAIL_IDS: List<String> = listOf("general", "notifications", "agents", "cache", "perms", "logcat", "xray", "remote", "about")

    /**
     * #2461 the rest of the Default set: drawn by this lib for every app ([FleetDefaultPage]); an app's richer page keeps the id (a host
     * page of that id, or a registered [FleetConfigsTab]). Not in [TAIL_IDS]: that list also decides which sections General leaves to
     * their own tab, and General keeps its Update and Storage sections (rule 16).
     */
    public val PAGE_IDS: List<String> = listOf("privacy", "update", "health", "storage", "backup", "export")

    /** The strip's flat order: [TAIL_IDS] with [PAGE_IDS] after `cache`, which keeps its place; a drawn row reads in [GROUPS] order. */
    private val ORDER: List<String> = listOf(
        "general", "notifications", "agents", "cache", "storage", "backup", "export", "perms", "logcat", "xray", "remote",
        "privacy", "update", "health", "about",
    )

    private val pageMeta: Map<String, Pair<String, String>> = mapOf(
        "privacy" to ("Privacy & security" to "lock"), "update" to ("Update" to "download"), "health" to ("Health" to "monitor_heart"),
        "storage" to ("Storage" to "storage"), "backup" to ("Backup & restore" to "backup"), "export" to ("Data export" to "cloud"),
    )

    private val genericPages: Map<String, FleetConfigsTab> = pageMeta.mapValues { (id, m) ->
        FleetConfigsTab(id, m.first, m.second) { dark -> FleetDefaultPage(id, dark) }
    }

    /** The [PAGE_IDS] a host declared in its own strip: it draws them. */
    @Volatile private var hostPages: Set<String> = emptySet()

    public const val AGENTS_ID: String = "agents"

    /**
     * #2406 THE grouping of every app's Default configs, declared once: the strip draws one named row per group, in this order. An id a
     * group lists and an app does not have is simply absent (privacy, update, storage, backup, health, export and channels are pages a
     * host brings, e.g. Cloud Mail); every id of [TAIL_IDS] is in exactly one group, so grouping never hides a page.
     */
    public val GROUPS: List<Pair<String, List<String>>> = listOf(
        "General" to listOf("general", "notifications", "channels", "privacy", "update", "health"),
        "Data" to listOf("storage", "cache", "backup", "export"),
        "Perms" to listOf("perms"),
        "Tools" to listOf("agents", "logcat", "xray", "remote"),
        "About" to listOf("about"),
    )

    /** [page] marked with its group's row; unchanged when no group lists it. */
    public fun grouped(page: com.diegonmarcos.superapp.bottomnav.NavPage): com.diegonmarcos.superapp.bottomnav.NavPage {
        val i = GROUPS.indexOfFirst { page.id in it.second }
        return if (i < 0) page else page.copy(rowLabel = GROUPS[i].first, rowRank = i + 1)
    }

    /**
     * #2271 Notifications, in every app's default row. Drawn by this lib with no declaration ([FleetNotificationsPage]: the app's
     * notification switch, channels and system page, formerly a section of General); an app with a richer page registers a [FleetConfigsTab] with this id.
     */
    public const val NOTIFICATIONS_ID: String = "notifications"

    private val genericNotifications = FleetConfigsTab(NOTIFICATIONS_ID, "Notifications", "notifications") { dark -> FleetNotificationsPage(dark) }

    private fun notificationsTab(extras: List<FleetConfigsTab>): FleetConfigsTab = extras.firstOrNull { it.id == NOTIFICATIONS_ID } ?: genericNotifications

    /**
     * #2031 Cache & Data, right before Perms in every app. Drawn by this lib for every app with no declaration ([FleetCachePage]:
     * Android's storage figures, Cache and Data by folder, site storage, export). An app with a richer page keeps the id: it either
     * declares a page `cache` in its own strip (Cloud Me; [withTail] moves it into place and the host draws it) or registers a
     * [FleetConfigsTab] with this id (the lib then draws that body instead of the generic one).
     */
    public const val CACHE_ID: String = "cache"
    public const val CACHE_LABEL: String = "Cache & Data"
    public const val CACHE_ICON: String = "storage"

    private val genericCache = FleetConfigsTab(CACHE_ID, CACHE_LABEL, CACHE_ICON) { dark -> platformCachePage(dark) }

    /**
     * True once a host passed a strip that declares its own `cache` page through [withTail]. Kept as snapshot state too, so a
     * composition that asked [isOptInTail] before the host built its strip recomposes; the plain flag is the truth where no
     * snapshot system runs (a JVM test).
     */
    @Volatile private var hostCacheFlag = false
    private val hostCacheState: androidx.compose.runtime.MutableState<Boolean>? by lazy {
        runCatching { androidx.compose.runtime.mutableStateOf(false) }.getOrNull()
    }

    private fun hostDrawsCache(): Boolean {
        val s = hostCacheState ?: return hostCacheFlag
        return runCatching { s.value }.getOrDefault(hostCacheFlag) || hostCacheFlag
    }

    private fun setHostDrawsCache(v: Boolean) {
        hostCacheFlag = v
        runCatching { hostCacheState?.value = v }
    }

    /** The Cache & Data tab the strip shows when the host declares none: the registered one, else the generic. */
    private fun cacheTab(extras: List<FleetConfigsTab>): FleetConfigsTab = extras.firstOrNull { it.id == CACHE_ID } ?: genericCache
    public const val XRAY_ID: String = "xray"

    @Volatile private var customXray: (@Composable (dark: Boolean) -> Unit)? = null

    /**
     * #1630 CUSTOM X-RAY HOOK: an app supplies its OWN page for the "X-Ray App" tab instead of the generic profiler (e.g. Hardtech CAD
     * and CG Omniverse draw render diagnostics). Call once from Application.onCreate (or any init). The tab keeps its place, label and
     * icon in the fixed tail; when libs:fleetconfigs-xray is not linked the hook registers the tab itself, so it always shows.
     */
    public fun registerXrayPage(body: @Composable (dark: Boolean) -> Unit) {
        customXray = body
        if (byId(XRAY_ID) == null) register(FleetConfigsTab(XRAY_ID, "X-Ray App", "insights") { })
    }

    /** Draws [tab]'s page; the X-Ray tab draws the app's custom page when [registerXrayPage] was called. */
    @Composable
    public fun Body(tab: FleetConfigsTab, dark: Boolean) {
        val custom = if (tab.id == XRAY_ID) customXray else null
        if (custom != null) custom(dark) else tab.body(dark)
    }

    /**
     * #1852 / #2031 THE order of the Configs strip: {the app's own tabs} | General, Notifications, Agents, Cache & Data, Perms, Logcat, X-Ray App, Remote Control, About. A tail tab that is
     * not registered (Agents, Logcat, X-Ray App come from opt-in libs) is simply absent; General, Notifications, Cache & Data, Perms and About are always there. Any other
     * registered tab is an app-own tab and sits before the `|`. The first tail page carries `separatorBefore`, the `|` character, when
     * the app has tabs of its own (an app with none starts straight on General: no leading divider).
     */
    public fun stripOrder(extras: List<FleetConfigsTab> = all()): List<com.diegonmarcos.superapp.bottomnav.NavPage> {
        fun page(id: String, label: String, icon: String) = com.diegonmarcos.superapp.bottomnav.NavPage(id, label, icon)
        val own = extras.filter { it.id !in ORDER }.map { page(it.id, it.label, it.icon) }
        val tail = ORDER.mapNotNull { id ->
            when (id) {
                in PAGE_IDS -> (extras.firstOrNull { it.id == id } ?: genericPages.getValue(id)).let { page(it.id, it.label, it.icon) }
                "general" -> page(FleetConfigsPage.General.id, FleetConfigsPage.General.label, FleetConfigsPage.General.icon)
                "perms" -> page(FleetConfigsPage.Perms.id, FleetConfigsPage.Perms.label, FleetConfigsPage.Perms.icon)
                "about" -> page(FleetConfigsPage.About.id, FleetConfigsPage.About.label, FleetConfigsPage.About.icon)
                CACHE_ID -> cacheTab(extras).let { page(it.id, it.label, it.icon) }
                NOTIFICATIONS_ID -> notificationsTab(extras).let { page(it.id, it.label, it.icon) }
                else -> extras.firstOrNull { it.id == id }?.let { page(it.id, it.label, it.icon) }
            }
        }
        return own + tail.mapIndexed { i, p -> grouped(if (i == 0 && own.isNotEmpty()) p.copy(separatorBefore = true, rowBreakBefore = true) else p) }
    }

    /**
     * #1852 The same order for a HOST that draws its own Configs strip (Dialer, Drive, News, ...): [host] is the strip the app declares
     * (its own tabs, plus General / Perms / About wherever it put them). Returns {the host's own tabs} | General, Agents, Cache & Data,
     * Perms, Logcat, X-Ray App, Remote Control, About: the tail ids leave their declared place and are re-appended in [TAIL_IDS] order, Agents / Logcat / X-Ray App
     * only when their lib registered them, General, Notifications, Cache & Data, Perms and About always (the host's own page entry when it has one: a host
     * page `cache` is that app's own Cache & Data page and keeps its label and icon). The `|` marks the first tail tab
     * when the host has tabs of its own.
     * A host passes its declared pages through this and draws any tail id with [FleetConfigsPageBody].
     */
    public fun withTail(
        host: List<com.diegonmarcos.superapp.bottomnav.NavPage>,
        extras: List<FleetConfigsTab> = all(),
    ): List<com.diegonmarcos.superapp.bottomnav.NavPage> {
        fun page(id: String, label: String, icon: String) = com.diegonmarcos.superapp.bottomnav.NavPage(id, label, icon)
        if (!hostCacheFlag && host.any { it.id == CACHE_ID }) setHostDrawsCache(true)
        val declared = host.map { it.id }.filter { it in PAGE_IDS }
        if (declared.isNotEmpty()) platformLocked(this) { hostPages = hostPages + declared }
        val own = host.filter { it.id !in TAIL_IDS }.map { it.copy(separatorBefore = false) }
        val tail = ORDER.mapNotNull { id ->
            // a host's own page of a PAGE_IDS id stays where the host put it; the generic one is not added beside it
            if (id in PAGE_IDS) {
                return@mapNotNull if (host.any { it.id == id }) null
                else (extras.firstOrNull { it.id == id } ?: genericPages.getValue(id)).let { page(it.id, it.label, it.icon) }
            }
            host.firstOrNull { it.id == id }?.copy(separatorBefore = false) ?: when (id) {
                "general" -> page(FleetConfigsPage.General.id, FleetConfigsPage.General.label, FleetConfigsPage.General.icon)
                "perms" -> page(FleetConfigsPage.Perms.id, FleetConfigsPage.Perms.label, FleetConfigsPage.Perms.icon)
                "about" -> page(FleetConfigsPage.About.id, FleetConfigsPage.About.label, FleetConfigsPage.About.icon)
                CACHE_ID -> cacheTab(extras).let { page(it.id, it.label, it.icon) }
                NOTIFICATIONS_ID -> notificationsTab(extras).let { page(it.id, it.label, it.icon) }
                else -> extras.firstOrNull { it.id == id }?.let { page(it.id, it.label, it.icon) }
            }
        }
        return own + tail.mapIndexed { i, p -> grouped(if (i == 0 && own.isNotEmpty()) p.copy(separatorBefore = true, rowBreakBefore = true) else p) }
    }

    /**
     * #1630 True for a tail tab a host never declares (Agents, Logcat, X-Ray App) that is registered: the host keeps it as the selected id and draws [FleetConfigsPageBody].
     * #2031 Cache & Data counts too (it needs no registration), unless the host declares its own `cache` page.
     */
    public fun isOptInTail(id: String?): Boolean = id != null && (id in TAIL_IDS || id in PAGE_IDS) && FleetConfigsPage.entries.none { it.id == id } && byId(id) != null

    /** Test seam only: drop every registration. */
    public fun clearForTest() {
        platformLocked(this) { tabs = emptyList() }
        customXray = null
        hostPages = emptySet()
        setHostDrawsCache(false)
    }
}
