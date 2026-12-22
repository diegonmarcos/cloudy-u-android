package com.diegonmarcos.superapp.uiicons

import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.unit.dp

/**
 * One catalog entry (#1160): the glyph and how the bar draws it. [tinted] = the bar colours it (the selected / idle ink),
 * which is every ordinary icon; false = a BRAND icon drawn in its own colours (the assistant's gradient), left untinted.
 */
public class UiIcon(public val vector: ImageVector, public val tinted: Boolean = true)

/**
 * #2207 the Material glyphs come through the platform seam `outlined(name)` (Android: androidx.compose.material.icons.outlined; the wasm page: the same glyph paths, since the
 * extended icon set is not a wasm dependency), so this catalog is one file on both targets.
 *
 * THE icon catalog of the fleet's navigation (#1160): a declared icon name (a Material symbol in snake_case, a semantic name
 * such as `profile` / `configs` / `ai`, or a name an app declared before the catalog existed) to its glyph. It is the single
 * source of every nav-bar icon in every app on the shared nav libs; an app's nav declaration reaches it through
 * libs:bottomnav's `islandEntries()` / `navEntry()` and never names a material icon itself (the nav-icons guard).
 *
 * A nav item ALWAYS draws a glyph: a name this table does not hold draws [FALLBACK] (never a letter or nothing), and [has] is
 * what the guard tests hold every declaration to. Add a name here, once, and every app has it.
 */
public object UiIcons {
    /** The semantic names (#1160), for code that needs one without spelling the string. */
    public object Names {
        public const val INBOX: String = "inbox"
        public const val PROFILE: String = "profile"
        public const val CONFIGS: String = "configs"
        public const val AI: String = "ai"
        public const val ASSISTANT: String = "assistant"
        public const val SEARCH: String = "search"
        public const val SETTINGS: String = "settings"
        public const val HOME: String = "home"
    }

    /** `.ai-nav-icon`: linear-gradient(135deg, #ff416c, #8a2387, #24d292), Cloud Search's assistant mark. */
    public val BRAND_GRADIENT: List<Color> = listOf(Color(0xFFFF416C), Color(0xFF8A2387), Color(0xFF24D292))

    // Material's auto_awesome (the sparkles) path, filled with the brand gradient across the 24x24 viewport.
    private const val SPARKLES =
        "M19,9l1.25,-2.75L23,5l-2.75,-1.25L19,1l-1.25,2.75L15,5l2.75,1.25L19,9zM19,15l-1.25,2.75L15,19l2.75,1.25L19,23l1.25,-2.75L23,19l-2.75,-1.25L19,15z" +
            "M11.5,9.5L9,4L6.5,9.5L1,12l5.5,2.5L9,20l2.5,-5.5L17,12L11.5,9.5z"

    private val assistantMark: ImageVector by lazy {
        ImageVector.Builder("ui_icons_assistant", 24.dp, 24.dp, 24f, 24f)
            .addPath(
                pathData = addPathNodes(SPARKLES),
                fill = Brush.linearGradient(BRAND_GRADIENT, start = Offset(0f, 0f), end = Offset(24f, 24f)),
            )
            .build()
    }

    /** The tinted entries: name to glyph. */
    private val tintedTable: Map<String, ImageVector> by lazy {
        mapOf(
        "event" to outlined("Event"),
        "calendar_month" to outlined("CalendarMonth"),
        "palette" to outlined("Palette"),
        "inbox" to outlined("Inbox"),
        // #1189 Cloud Mail's folders and labels in the side menu (their roles; the account's own folders draw "folder"/"label").
        "send" to outlined("Send"),
        "drafts" to outlined("Drafts"),
        "delete" to outlined("Delete"),
        "archive" to outlined("Archive"),
        "report" to outlined("Report"),
        "label" to outlined("Label"),
        "rss_feed" to outlined("RssFeed"),
        "checklist" to outlined("Checklist"),
        "home" to outlined("Home"),
        "forum" to outlined("Forum"),
        "contacts" to outlined("Contacts"),
        "chat" to outlined("Chat"),
        "mark_email_unread" to outlined("MarkEmailUnread"),
        "edit" to outlined("Edit"),
        "code" to outlined("Code"),
        "visibility" to outlined("Visibility"),
        "vertical_split" to outlined("VerticalSplit"),
        "accessibility_new" to outlined("AccessibilityNew"),
        "monitor_heart" to outlined("MonitorHeart"),
        "bedtime" to outlined("Bedtime"),
        "bloodtype" to outlined("Bloodtype"),
        "restaurant" to outlined("Restaurant"),
        "fitness_center" to outlined("FitnessCenter"),
        "directions_run" to outlined("DirectionsRun"),
        "badge" to outlined("Badge"),
        "route" to outlined("Route"),
        "person" to outlined("Person"),
        "emoji_events" to outlined("EmojiEvents"),
        "public" to outlined("Public"),
        "flight" to outlined("Flight"),
        "account_circle" to outlined("AccountCircle"),
        "work" to outlined("Work"),
        "rocket_launch" to outlined("RocketLaunch"),
        "assessment" to outlined("Assessment"),
        "account_balance_wallet" to outlined("AccountBalanceWallet"),
        "folder" to outlined("Folder"),
        "payments" to outlined("Payments"),
        "account_balance" to outlined("AccountBalance"),
        "pie_chart" to outlined("PieChart"),
        "trending_up" to outlined("TrendingUp"),
        "manage_accounts" to outlined("ManageAccounts"),
        "settings" to outlined("Settings"),
        "smartphone" to outlined("Smartphone"),
        "cloud" to outlined("Cloud"),
        "apps" to outlined("Apps"),
        "dns" to outlined("Dns"),
        "computer" to outlined("Computer"),
        "inventory_2" to outlined("Inventory2"),
        "bar_chart" to outlined("BarChart"),
        "backup" to outlined("Backup"),
        "info" to outlined("Info"),
        "luggage" to outlined("Luggage"),
        "map" to outlined("Map"),
        "timeline" to outlined("Timeline"),
        "directions_walk" to outlined("DirectionsWalk"),
        "my_location" to outlined("MyLocation"),
        "api" to outlined("Api"),
        "update" to outlined("Update"),
        "cached" to outlined("Cached"),
        "layers" to outlined("Layers"),
        "auto_fix_high" to outlined("AutoFixHigh"),
        "language" to outlined("Language"),
        "content_paste" to outlined("ContentPaste"),
        "android" to outlined("Android"),
        "games" to outlined("SportsEsports"),   // #1895 Store > Search > Games
        "menu_book" to outlined("MenuBook"),
        "notifications" to outlined("Notifications"),
        "admin_panel_settings" to outlined("AdminPanelSettings"),
        "terminal" to outlined("Terminal"),
        "desktop_windows" to outlined("DesktopWindows"),
        "key" to outlined("Key"),
        "hub" to outlined("Hub"),
        "vpn_key" to outlined("VpnKey"),
        "token" to outlined("Token"),
        "verified_user" to outlined("VerifiedUser"),
        "file_upload" to outlined("FileUpload"),
        "storage" to outlined("Storage"),
        "devices" to outlined("Devices"),
        "lan" to outlined("Lan"),
        "edit_note" to outlined("EditNote"),
        "compare_arrows" to outlined("CompareArrows"),
        "insights" to outlined("Insights"),
        "link" to outlined("Link"),
        "lock" to outlined("Lock"),
        "login" to outlined("Login"),
        "download_done" to outlined("DownloadDone"),
        "build" to outlined("Build"),
        "swap_horiz" to outlined("SwapHoriz"),
        "fingerprint" to outlined("Fingerprint"),
        "auto_awesome" to outlined("AutoAwesome"),
        "memory" to outlined("Memory"),
        "account_tree" to outlined("AccountTree"),
        "table_chart" to outlined("TableChart"),
        "smart_toy" to outlined("SmartToy"),
        "miscellaneous_services" to outlined("MiscellaneousServices"),
        "schedule" to outlined("Schedule"),
        "bolt" to outlined("Bolt"),
        "tab" to outlined("Tab"),
        // #1369 Obsidian mobile's history bar (libs:bottomnav HistoryBarItem): Back, Forward, New, Menu.
        "chevron_left" to outlined("ChevronLeft"),
        "chevron_right" to outlined("ChevronRight"),
        "add_circle" to outlined("AddCircleOutline"),
        "menu" to outlined("Menu"),
        "mail" to outlined("Mail"),
        "search" to outlined("Search"),
        "share" to outlined("Share"),
        "wallet" to outlined("Wallet"),
        "description" to outlined("Description"),
        "security" to outlined("Security"),
        "router" to outlined("Router"),
        "download" to outlined("Download"),
        "sync" to outlined("Sync"),
        "explore" to outlined("Explore"),
        "navigation" to outlined("Navigation"),
        "place" to outlined("Place"),
        "folder_open" to outlined("FolderOpen"),
        "music_note" to outlined("MusicNote"),
        "groups" to outlined("Groups"),
        "speed" to outlined("Speed"),
        "person_add" to outlined("PersonAdd"),
        "history" to outlined("History"),
        "play_circle" to outlined("PlayCircle"),
        "bookmark" to outlined("Bookmark"),
        "star" to outlined("Star"),
        "sms" to outlined("Sms"),
        // #1415 Cloud Dialer bottom nav: Keypad and SIMs.
        "dialpad" to outlined("Dialpad"),
        "sim_card" to outlined("SimCard"),
        // Drawable-style names the Me, C3 and Drive declarations already use (enforced by those apps' own tests), as Material glyphs.
        "ic_p_health_body" to outlined("AccessibilityNew"),
        "ic_p_health_vitals" to outlined("MonitorHeart"),
        "ic_p_health_sleep" to outlined("Bedtime"),
        "ic_p_blood" to outlined("Bloodtype"),
        "ic_p_health_nutrition" to outlined("Restaurant"),
        "ic_gym" to outlined("FitnessCenter"),
        "ic_p_health_activity" to outlined("DirectionsRun"),
        "ic_p_cv" to outlined("Badge"),
        "ic_p_roadmap" to outlined("Route"),
        "ic_nav_me" to outlined("Person"),
        "ic_p_pursuits" to outlined("EmojiEvents"),
        "ic_world" to outlined("Public"),
        "ic_nav_trips" to outlined("Flight"),
        "ic_p_identities" to outlined("AccountCircle"),
        "ic_p_cal_day" to outlined("Checklist"),
        "ic_nav_home" to outlined("Home"),
        "ic_nav_work" to outlined("Work"),
        "ic_p_c3_reports" to outlined("Assessment"),
        "ic_wallet" to outlined("AccountBalanceWallet"),
        "ic_p_folder" to outlined("Folder"),
        "ic_fin" to outlined("Payments"),
        "ic_p_accounts" to outlined("AccountBalance"),
        "ic_nav_configs" to outlined("Settings"),
        "ic_p_sol_cloud" to outlined("Cloud"),
        "ic_p_c3_vms" to outlined("Computer"),
        "ic_p_c3_stack" to outlined("Layers"),
        "ic_wg" to outlined("Lan"),
        "ic_link_tile" to outlined("Link"),
        "ic_home" to outlined("Home"),
        "ic_robot" to outlined("SmartToy"),
        "ic_p_c3_workflows" to outlined("AccountTree"),
        "ic_p_c3_health" to outlined("MonitorHeart"),
        "ic_settings" to outlined("Settings"),
        "ic_code" to outlined("Code"),
        "ic_perms" to outlined("Security"),
        "ic_info" to outlined("Info"),
        "ic_rss" to outlined("RssFeed"),
        "ic_p_logs" to outlined("Description"),
        "help_outline" to outlined("Info"),
        "commit" to outlined("Code"),
        // Semantic names (#1160): the vocabulary a nav declaration may use for an app-independent meaning.
        "profile" to outlined("AccountCircle"),
        "configs" to outlined("Settings"),
        "ai" to outlined("AutoAwesome"),
        "more" to outlined("MoreVert"),
        // #1842 the Url-Uri dropdown's Tools (every app's top bar): navigation and app actions.
        "arrow_back" to outlined("ArrowBack"),
        "arrow_upward" to outlined("ArrowUpward"),
        "minimize" to outlined("Minimize"),
        "power_settings_new" to outlined("PowerSettingsNew"),
        "restart_alt" to outlined("RestartAlt"),
        // Section and page names the apps declared before the catalog existed, each with the glyph its app drew (#1160).
        "personal" to outlined("AccountCircle"),
        "data" to outlined("Key"),
        "connect" to outlined("Share"),
        "activity" to outlined("Notifications"),
        "favourites" to outlined("Star"),
        "tabs" to outlined("Tab"),
        "browser" to outlined("Public"),
        "calculate" to outlined("Calculate"),
        "psychology" to outlined("Psychology"),
        "mic" to outlined("Mic"),
        "graphic_eq" to outlined("GraphicEq"),
        "camera" to outlined("PhotoCamera"),
        "ask" to outlined("QuestionAnswer"),
        "clock" to outlined("AccessTime"),
        "swap" to outlined("SwapHoriz"),
        "tools" to outlined("Build"),
        "chart" to outlined("ShowChart"),
        "rss" to outlined("RssFeed"),
        "tasks" to outlined("TaskAlt"),
        "video" to outlined("Videocam"),
        "ic_nav_health" to outlined("MonitorHeart"),
        "ic_nav_study" to outlined("School"),
        "ic_nav_achieves" to outlined("EmojiEvents"),
        "ic_nav_buro" to outlined("Business"),
        "routes" to outlined("Route"),
        "places" to outlined("Place"),
        "explored" to outlined("Explore"),
        "me" to outlined("AccountCircle"),
        "llc" to outlined("Business"),
        "agents" to outlined("SmartToy"),
        "reports" to outlined("Assessment"),
        "phone" to outlined("PhoneAndroid"),
        "feed" to outlined("RssFeed"),
        "access" to outlined("Security"),
        "torrent" to outlined("CloudDownload"),
        "calendar" to outlined("DateRange"),
        "costs" to outlined("Payments"),
        "documents" to outlined("Description"),
        "ids" to outlined("Badge"),
        "pay" to outlined("Payments"),
        "vcards" to outlined("Contacts"),
        "events" to outlined("ConfirmationNumber"),
        "config" to outlined("Settings"),
        "writer" to outlined("Edit"),
        // Cloud Me > Health plan pages.
        "health_bio" to outlined("MonitorWeight"),
        "health_circadian" to outlined("NightsStay"),
        "health_biomarkers" to outlined("Biotech"),
        "health_objectives" to outlined("Flag"),
        "health_matrix" to outlined("GridOn"),
        "health_culinary" to outlined("LocalDining"),
        "health_clash" to outlined("Science"),
        "health_thermal" to outlined("Thermostat"),
        "health_hemo" to outlined("WaterDrop"),
        "health_shop" to outlined("ShoppingCart"),
        "health_dossier" to outlined("Summarize"),
        "health_timeline" to outlined("Timeline"),
        // Cloud Calc > Toolkit and Measure > Sensors pages.
        "flashlight_on" to outlined("FlashlightOn"),
        "keyboard_voice" to outlined("KeyboardVoice"),
        "sensors" to outlined("Sensors"),
        // #1221 Configs > Fleet > Bluetooth and its five tabs (Find, Connect, Interact use the next three; Debug and Dev draw ic_p_logs / ic_code).
        "ic_bluetooth" to outlined("Bluetooth"),
        "bluetooth_find" to outlined("BluetoothSearching"),
        "bluetooth_connected" to outlined("BluetoothConnected"),
        // #1264 Cloud Calc > Measure: the WiFi, Bluetooth and NFC pages.
        "wifi" to outlined("Wifi"),
        "bluetooth" to outlined("Bluetooth"),
        "nfc" to outlined("Nfc"),
        // #1563 the forum/topics chat surface (Cloud SuperIntel): the thread bar's call, the composer's emoji and attach.
        "call" to outlined("Call"),
        "mood" to outlined("Mood"),
        "attach_file" to outlined("AttachFile"),
        // #1547 Cloud Account > Fleet Data sub-page icon (SubPageIconGuardTest holds every declared nav icon to this catalog).
        "dataset" to outlined("Dataset"),
        )
    }

    /** The brand entries (#1160): drawn in their own colours, never tinted. */
    private val brandTable: Map<String, ImageVector> by lazy {
        mapOf(
            "assistant" to assistantMark,
        )
    }

    public val FALLBACK: ImageVector get() = outlined("Tab")

    public fun has(name: String): Boolean = name.isNotBlank() && (tintedTable.containsKey(name) || brandTable.containsKey(name))

    /** The entry for [name]; an unknown name is the tinted [FALLBACK], never null. */
    public fun icon(name: String): UiIcon =
        brandTable[name]?.let { UiIcon(it, tinted = false) } ?: UiIcon(tintedTable[name] ?: FALLBACK, tinted = true)

    public fun vector(name: String): ImageVector = icon(name).vector

    /** False for a brand icon (draw it as is); true for everything else, including an unknown name. */
    public fun isTinted(name: String): Boolean = name !in brandTable

    public fun names(): Set<String> = tintedTable.keys + brandTable.keys

    @Composable
    public fun painter(name: String): Painter = rememberVectorPainter(vector(name))

    /**
     * #2216 a Material FILLED glyph by its Compose name (`Icons.Filled.<name>`), for the chrome that draws one directly (the first row's AI /
     * Profile / Configs, the Configs pages' section marks). The platform seam `filledGlyph(name)`: Android answers androidx.compose.material.icons.filled
     * (the same object the code named before, so the APK draws the same pixels); the wasm page answers the same glyph's path data (the extended icon
     * set is not a wasm dependency). A name the seam does not hold fails on both targets alike.
     */
    public fun filled(name: String): ImageVector = filledGlyph(name)

    /** #2216 `Icons.AutoMirrored.Filled.<name>`: mirrored in a right-to-left layout, as Material's auto-mirrored set. */
    public fun filledMirrored(name: String): ImageVector = filledMirroredGlyph(name)
}
