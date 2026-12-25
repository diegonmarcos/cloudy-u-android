package app.sterna.ui.settings

import app.sterna.core.data.account.StoredAccount
import com.diegonmarcos.superapp.bottomnav.NavPage
import com.diegonmarcos.superapp.fleetconfigs.FleetConfigsExtensions

/**
 * #2406 Cloud Mail's Configs as DATA: two parents (this app's own groups, and the fleet's Default configs), one named row per group.
 * The chrome ([MailConfigsChrome]) draws it, the parity test walks it. Default configs rows come from the shared declaration
 * ([FleetConfigsExtensions.GROUPS]); nothing here restates them.
 */
internal enum class ConfigParent(val label: String, val sub: String) {
    APP("Cloud Mail configs", "this app"),
    DEFAULT("Default configs", "every fleet app"),
}

/** The id the account selector uses for the feed (RSS) account, which is no [StoredAccount]. */
internal const val RSS_ACCOUNT_ID = "rss"

internal data class ConfigPage(
    val id: String,
    val label: String,
    val icon: String,
    /** A route of the settings graph; `{id}` is the selected account. */
    val route: String,
    /** The row it sits on (Cloud Mail configs), or "" for a Default configs page, whose row the shared grouping names. */
    val row: String = "",
    /** It works on the selected mail account: a feed account has none of it. */
    val needsMailbox: Boolean = false,
    /** A shared Configs page a lib registers: listed only when it is linked. */
    val fleetId: String = "",
)

private fun app(row: String, id: String, label: String, icon: String, route: String = id, mailbox: Boolean = false) =
    ConfigPage(id, label, icon, route, row, mailbox)

private fun fleet(id: String, fleetId: String, label: String, icon: String) =
    ConfigPage(id, label, icon, "fleet/$fleetId", fleetId = fleetId)

/** Cloud Mail configs, after the Accounts row, in the owner's order. */
internal val APP_PAGES: List<ConfigPage> = listOf(
    app("Account", "account", "Account", "person", "hub"),
    app("Account", "identities", "Identities", "badge", mailbox = true),
    app("Account", "server", "Server", "dns", "accountFocus/$FOCUS_SERVER/{id}", true),
    app("Account", "security", "Security", "security", mailbox = true),
    app("Account", "quota", "Quota", "pie_chart", mailbox = true),
    app("Account", "sync", "Sync", "sync", mailbox = true),
    app("Account", "signatures", "Signatures", "edit", "accountFocus/$FOCUS_SIGNATURES/{id}", true),
    app("Account", "folders", "Folders", "folder", "accountFocus/$FOCUS_FOLDERS/{id}", true),
    app("Account", "labels", "Labels", "label", mailbox = true),
    app("Account", "filter", "Filter", "manage_accounts", "filters", true),
    app("Account", "blocked", "Blocked senders", "lock", mailbox = true),
    app("Account", "vacation", "Vacation", "explore", "vacation", true),
    app("Account", "suppressions", "Suppressions", "mail", mailbox = true),
    app("Account", "accountSettings", "Account settings", "settings", "accountFocus/$FOCUS_OTHERS/{id}", true),

    app("Text", "textAiRouting", "AI Routing", "hub"),
    app("Text", "mailIntel", "Mail intelligence", "psychology"),
    app("Text", "textEnhance", "Enhancement", "auto_fix_high"),
    app("Text", "textResume", "Resume", "info"),
    app("Text", "textAnswer", "Answer Prediction", "insights"),
    app("Text", "textTranslation", "Translation", "navigation"),
    app("Text", "costModels", "Cost & models", "payments"),

    app("MCP", "mcpMail", "Mail App", "devices"),
    app("MCP", "mcpGraph", "Graph RAG", "account_tree"),
    app("MCP", "mcpSemantic", "Semantic", "search"),
    app("MCP", "mcpAccess", "Access", "key"),
    app("MCP", "mcpIndex", "Index status", "history"),

    app("UI", "appearance", "Appearance", "palette"),
    app("UI", "reading", "Reading & writing", "mail"),
    app("UI", "swipe", "Swipe actions", "navigation"),
    app("UI", "density", "Density & threading", "memory"),
    app("UI", "pagenav", "Page nav", "explore"),
)

/** Default configs, in the order the shared grouping draws them; labels and rows come from [FleetConfigsExtensions.GROUPS]. */
internal val DEFAULT_PAGES: List<ConfigPage> = listOf(
    fleet("general", "general", "General", "settings"),
    ConfigPage("notifications", "Notifications", "notifications", "notifications"),
    fleet("channels", "notifications", "Android channels", "notifications"),
    ConfigPage("privacy", "Privacy & security", "lock", "privacy"),
    ConfigPage("update", "Update", "download", "update"),
    ConfigPage("health", "Health", "monitor_heart", "health"),
    ConfigPage("storage", "Storage", "storage", "storage"),
    fleet("cache", "cache", "Cache & Data", "storage"),
    ConfigPage("backup", "Backup & restore", "backup", "backup"),
    ConfigPage("export", "Data export", "cloud", "export"),
    fleet("perms", "perms", "Perms", "security"),
    fleet("agents", "agents", "Agents", "hub"),
    fleet("logcat", "logcat", "Logcat", "code"),
    fleet("xray", "xray", "X-Ray App", "search"),
    fleet("remote", "remote", "Remote Control", "devices"),
    fleet("about", "about", "About", "info"),
)

internal fun parentOf(page: ConfigPage): ConfigParent = if (page.row.isEmpty()) ConfigParent.DEFAULT else ConfigParent.APP

/** The page a parent opens on. */
internal fun firstPageOf(parent: ConfigParent): ConfigPage = if (parent == ConfigParent.APP) APP_PAGES.first() else DEFAULT_PAGES.first()

/** The shared Configs pages this build has, as the lib's own tail lists them (the opt-in ones only when their lib is linked). */
internal fun sharedPageIds(): Set<String> = FleetConfigsExtensions.withTail(emptyList()).map { it.id }.toSet()

/** The pages of one parent as strip pages: a named row each; [linked] are the shared pages this build has. */
internal fun stripPages(parent: ConfigParent, feedSelected: Boolean, linked: Set<String> = sharedPageIds()): List<NavPage> =
    if (parent == ConfigParent.APP) {
        val rows = APP_PAGES.map { it.row }.distinct()
        APP_PAGES.map {
            val off = feedSelected && it.needsMailbox
            NavPage(it.id, it.label, it.icon, enabled = !off, unavailableReason = if (off) "RSS is a feed account" else null,
                rowLabel = it.row, rowRank = rows.indexOf(it.row) + 1)
        }
    } else {
        DEFAULT_PAGES.filter { it.fleetId.isEmpty() || it.fleetId in linked }.map { FleetConfigsExtensions.grouped(NavPage(it.id, it.label, it.icon)) }
    }

/** Where a tap on [page] goes for the selected account ([selectedId], or [RSS_ACCOUNT_ID]). */
internal fun routeFor(page: ConfigPage, selectedId: String?, accounts: List<StoredAccount>): String {
    if (selectedId == RSS_ACCOUNT_ID) {
        if (page.id == "account") return "alertAccounts"
        if (page.needsMailbox) return "noAccount"
    }
    if (!page.route.contains("{id}")) return page.route
    val id = selectedId?.takeIf { s -> accounts.any { it.id == s } } ?: return "accountPage/${page.route.split('/')[1]}"
    return focusRouteFor(page.route.split('/')[1], id, accounts)
}

/** The page a settings route shows, for the highlighted chip and the title; null for routes that are no Configs page. */
internal fun pageForRoute(route: String?): ConfigPage? {
    if (route == null) return null
    if (route == "alertAccounts") return APP_PAGES.first()
    return (APP_PAGES + DEFAULT_PAGES).firstOrNull { it.route == route }
}

/**
 * The routes the Configs rows stay above. Every other route is a full screen of its own, as before: the editors hold unsaved text,
 * and switching a chip away from one would drop it without the leave prompt.
 */
internal fun chromeShown(route: String?): Boolean =
    route != null && (route.startsWith("fleet/") || route == "noAccount" || route == "tree/{section}" ||
        (pageForRoute(route) != null && route != "filters" && route != "vacation"))

/** An old deep link `tree/<section>`: the page of the new layout that section starts on. */
internal fun pageForTree(section: String): ConfigPage = when (section) {
    "text" -> APP_PAGES.first { it.row == "Text" }
    "ui" -> APP_PAGES.first { it.row == "UI" }
    "app" -> DEFAULT_PAGES.first()
    else -> APP_PAGES.first()
}
