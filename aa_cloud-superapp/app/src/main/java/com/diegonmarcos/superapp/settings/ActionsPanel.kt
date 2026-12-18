package com.diegonmarcos.superapp.settings

import com.diegonmarcos.superapp.configs.DeviceControls

/*
 * #2169 THE model of the Actions pages: every action the phone offers from Actions, once, with the page it lives on and the
 * component that draws it. Actions > All draws all of it as the quick-settings panel; each topic page (Battery, Security, UI,
 * Network, Others) draws its own items with the same components (ActionsPanelUi.kt). Pure: no Android type is touched here, so the
 * parity, mapping and nav tests run on the declarations alone (ActionsPanelTest).
 *
 * Where each item comes from, and nothing here invents a second declaration of any of them:
 *   - the device controls of build.json::ui.control_panel (DeviceControls.groups), one item per id; the home group's tab names the page
 *   - the launcher switches of ui.launcher_settings.toggles, their group's tab names the page; a switch that is ALSO a control (all_anim,
 *     haptics, edge_menus read the very same store) is the control, so it is drawn once
 *   - the sliders, the icons-per-row steppers, the screensavers, the battery master, the default-launcher action, the two sections that
 *     keep their own rows (Battery Hunger, the Display controls; the animated Background is dropdown rows)
 *   - the volume slider, its mute button and the three Android settings buttons: new on this page (read live through AudioManager)
 *   - three status columns (SIM / network, battery / power, VPN / mesh): read-only, on All only, not actions
 */

/** The five topic pages of the Actions row, in order. [tab] is the build.json tab / toggle-group tab that lands on the page. */
enum class PanelTopic(val id: String, val label: String, val tab: String) {
    BATTERY("battery", "Battery", "battery"),
    SECURITY("security", "Security", "security"),
    UI("ui", "UI", "ui"),
    NETWORK("network", "Network", "network"),
    OTHERS("others", "Others", "tools");

    companion object {
        fun byTab(tab: String): PanelTopic = entries.firstOrNull { it.tab == tab } ?: OTHERS
        fun byId(id: String): PanelTopic? = entries.firstOrNull { it.id == id }
    }
}

/** The component an item is drawn with. */
enum class PanelKind {
    /** wide pill tile, about two per row: round icon disc, title, live status; tap toggles, long-press opens the detail */
    PILL,
    /** one round icon toggle of the rounded container, a tiny label under it */
    ROUND,
    /** slider pill: the level fill and an icon, a round toggle on the right when [PanelItem.pair] names one */
    SLIDER,
    /** one column of the split status card (icon, title, two status lines); read-only */
    INFO,
    /** two-line pill tile of a launcher action: title and what it does or its state */
    LAUNCH,
    /** round icon button of the bottom row */
    BUTTON,
    /** a section that keeps its own rows, inside the rounded container */
    SECTION,
}

/** What backs an item: how the live source reads and writes it. */
enum class PanelOrigin {
    CONTROL, TOGGLE, MASTER, BRIGHTNESS, VOLUME, MUTE, SCALE, SAVER_TIMEOUT, STEPPER, SAVER, PRESET, DEFAULT_LAUNCHER, OPEN, SECTION, INFO,
    /** #2177 a round toggle the One UI panel has and no control declares: Cast and Screen lock, read live from the platform */
    QUICK,
    /** #2177 follow-up: one setting of the animated Background (switch, cadence, shape pick, cycle member); [PanelItem.id] says which */
    BACKGROUND,
}

/**
 * One action. [id] is unique across the whole panel (the proof of "every action appears once"); [arg] is what the origin needs (the control
 * id, the toggle id, the group id, the preset value). [pair] on a slider names the round item drawn at its right end.
 */
data class PanelItem(
    val id: String,
    val kind: PanelKind,
    val topic: PanelTopic?,
    val origin: PanelOrigin,
    val label: String,
    val subtitle: String = "",
    val icon: String = "",
    val arg: String = id,
    val pair: String = "",
    /** the item needs the ADB shell channel: the status card shows on a page that draws one */
    val needsShell: Boolean = false,
    val min: Int = 0,
    val max: Int = 100,
)

object ActionsPanel {

    /** The declarations the model is built from; [live] reads the real ones, a test passes its own. */
    class Inputs(
        val groups: List<DeviceControls.Group>,
        val homeTab: Map<String, String>,
        val toggles: List<LauncherSettingsPrefs.Item>,
        val toggleGroups: List<LauncherSettingsPrefs.Group>,
        val screensavers: List<LauncherSettingsPrefs.Item>,
        val scale: LauncherSettingsPrefs.Slider,
        val brightness: LauncherSettingsPrefs.Slider,
        val saverTimeout: LauncherSettingsPrefs.Slider,
        /** the animated Background declaration: its settings are dropdown rows (null in a test that declares none) */
        val background: LauncherSettingsPrefs.Background? = null,
        /** does this control need the ADB shell channel (a broker round trip, a shell write) */
        val shellDependent: (String) -> Boolean,
    ) {
        companion object {
            fun live() = Inputs(
                DeviceControls.groups, DeviceControls.homeTab,
                LauncherSettingsPrefs.Config.toggles, LauncherSettingsPrefs.Config.groups, LauncherSettingsPrefs.Config.screensavers,
                LauncherSettingsPrefs.Config.scale, LauncherSettingsPrefs.Config.brightness, LauncherSettingsPrefs.Config.screensaverTimeout,
                background = LauncherSettingsPrefs.Config.background,
            ) { id -> id in SHELL_CONTROLS || DeviceControls.homeTab[id] == "security" }
        }
    }

    /** Controls whose write or read goes through the ADB shell channel; every Security control writes through it too (SecurityControls.canWrite). */
    val SHELL_CONTROLS = setOf("adb_shell", "usb_debugging", "wireless_debugging", "wireless_debugging_keepalive", "unverified_developers")

    const val BRIGHTNESS = "brightness"
    const val VOLUME = "volume"
    const val MUTE = "mute"
    const val DARK_MODE = "dark_mode"
    const val SCALE = "scale"
    const val SAVER_TIMEOUT = "screensaver_timeout"
    const val ICONS_CLOUD = "icons_cloud"
    const val ICONS_PHONE = "icons_phone"
    const val DEFAULT_LAUNCHER = "launcher:default"
    const val SEC_BATTERY_HUNGER = "battery_hunger"
    const val SEC_DISPLAY = "display_controls"
    /** #2177 follow-up: the animated Background settings, one dropdown row each (the section that drew them as a table is gone) */
    const val BG_ENABLED = "bg:enabled"
    const val BG_AUTO_ROTATE = "bg:auto_rotate"
    const val BG_CYCLE = "bg:cycle"
    const val BG_MINUTES = "bg:minutes"
    fun bgPickId(shape: String) = "bg:shape:$shape"
    fun bgMemberId(shape: String) = "bg:member:$shape"
    const val INFO_SIM = "info:sim"
    const val INFO_POWER = "info:power"
    const val INFO_VPN = "info:vpn"
    /** #2177 the SIM row of the One UI panel: the default SIM for Calls, Messages and Mobile data */
    const val INFO_CALLS = "info:calls"
    const val INFO_SMS = "info:sms"
    const val INFO_DATA = "info:data"
    /** #2177 the two round toggles One UI has that no control declares */
    const val QUICK_CAST = "quick:cast"
    const val QUICK_LOCK = "quick:lock"
    /** #2177 the wide tiles: Smart View (cast the screen), Modes, Nearby devices, Device control */
    const val OPEN_SMARTVIEW = "open:smartview"
    const val OPEN_MODES = "open:modes"
    const val OPEN_NEARBY = "open:nearby"
    const val OPEN_DEVICES = "open:devices"

    /** The pills a control draws as: the declared `qs_pill` flag. */
    const val FLAG_PILL = "qs_pill"

    fun masterId(groupId: String) = "master:$groupId"
    fun saverId(id: String) = "screensaver:$id"
    fun presetId(label: String) = "scale:preset:$label"

    /** Every item, in the order the panel draws them within each kind. */
    fun items(i: Inputs = Inputs.live()): List<PanelItem> {
        val out = LinkedHashMap<String, PanelItem>()
        fun add(item: PanelItem) { out.putIfAbsent(item.id, item) }

        // ── the device controls: one item per id, on the page of its HOME group (derived views such as Battery Hungers repeat rows) ──
        for (g in i.groups) for (r in g.rows) {
            val topic = PanelTopic.byTab(i.homeTab[r.id] ?: g.tab)
            add(PanelItem(r.id, if (r.flags[FLAG_PILL] == true) PanelKind.PILL else PanelKind.ROUND, topic, PanelOrigin.CONTROL,
                r.label, r.subtitle, r.icon, needsShell = i.shellDependent(r.id)))
        }

        // ── the launcher switches: a switch that is also a control is that control; dark mode rides the brightness slider ──
        val controlIds = out.keys.toSet()
        for (t in i.toggles) {
            if (t.id in controlIds) continue
            val topic = PanelTopic.byTab(i.toggleGroups.firstOrNull { it.id == t.group }?.tab ?: "tools")
            add(PanelItem(t.id, PanelKind.ROUND, topic, PanelOrigin.TOGGLE, t.label, t.subtitle, t.icon,
                needsShell = t.store == LauncherSettingsPrefs.Config.STORE_NIGHTMODE))
        }
        // the battery master: one pill over the toggles of its group
        for (g in i.toggleGroups.filter { it.master }) {
            add(PanelItem(masterId(g.id), PanelKind.PILL, PanelTopic.byTab(g.tab), PanelOrigin.MASTER,
                g.masterLabel.ifBlank { g.label }, g.masterSubtitle, "ic_nav_powersave", arg = g.id))
        }

        // ── sliders: brightness (+ dark mode), volume (+ mute), the declared Scale and the screensaver timer ──
        val darkMode = out[DARK_MODE]?.let { DARK_MODE } ?: ""
        add(PanelItem(BRIGHTNESS, PanelKind.SLIDER, PanelTopic.UI, PanelOrigin.BRIGHTNESS, i.brightness.label, i.brightness.subtitle,
            "ic_ctl_brightness", pair = darkMode, min = i.brightness.min, max = i.brightness.max))
        add(PanelItem(VOLUME, PanelKind.SLIDER, PanelTopic.UI, PanelOrigin.VOLUME, "Media volume", "Music, video and games.",
            "ic_ctl_vibration", pair = MUTE, min = 0, max = 100))
        add(PanelItem(MUTE, PanelKind.ROUND, PanelTopic.UI, PanelOrigin.MUTE, "Mute", "Silence the media volume.", "ic_ctl_vibration"))
        add(PanelItem(SCALE, PanelKind.SLIDER, PanelTopic.UI, PanelOrigin.SCALE, i.scale.label, i.scale.subtitle, "ic_ctl_brightness",
            min = i.scale.min, max = i.scale.max))
        add(PanelItem(SAVER_TIMEOUT, PanelKind.SLIDER, PanelTopic.UI, PanelOrigin.SAVER_TIMEOUT, i.saverTimeout.label, i.saverTimeout.subtitle,
            "ic_nav_screensaver", min = i.saverTimeout.min, max = i.saverTimeout.max))

        // ── icons per row: two steppers, each a pill with a round minus and plus ──
        add(PanelItem(ICONS_CLOUD, PanelKind.PILL, PanelTopic.UI, PanelOrigin.STEPPER, "Cloud apps", "Cloud grids", "ic_apps",
            min = GridColumns.MIN, max = GridColumns.MAX))
        add(PanelItem(ICONS_PHONE, PanelKind.PILL, PanelTopic.UI, PanelOrigin.STEPPER, "Phone apps", "Phone grids", "ic_p_folder",
            min = GridColumns.MIN, max = GridColumns.MAX))

        // ── launcher actions: two-line tiles ──
        for (s in i.screensavers) add(PanelItem(saverId(s.id), PanelKind.LAUNCH, PanelTopic.UI, PanelOrigin.SAVER, s.label, s.subtitle,
            "ic_nav_screensaver", arg = s.id))
        add(PanelItem(DEFAULT_LAUNCHER, PanelKind.LAUNCH, PanelTopic.OTHERS, PanelOrigin.DEFAULT_LAUNCHER, "Set as default launcher",
            "Choose SuperApp as the Home app.", "ic_home"))

        // ── the bottom row: the Scale sizes, then the Android settings screens ──
        for (p in i.scale.presets) add(PanelItem(presetId(p.label), PanelKind.BUTTON, PanelTopic.UI, PanelOrigin.PRESET, p.label,
            "${i.scale.label} ${p.value}", "", arg = p.value.toString(), min = p.value, max = p.value))
        add(PanelItem("open:settings", PanelKind.BUTTON, PanelTopic.OTHERS, PanelOrigin.OPEN, "Settings", "Android settings", "ic_settings"))
        add(PanelItem("open:display", PanelKind.BUTTON, PanelTopic.OTHERS, PanelOrigin.OPEN, "Display", "Android display settings", "ic_ctl_brightness"))
        add(PanelItem("open:sound", PanelKind.BUTTON, PanelTopic.OTHERS, PanelOrigin.OPEN, "Sound", "Android sound settings", "ic_ctl_vibration"))

        // ── #2177 the One UI panel's own items: Cast and Screen lock (round toggles), the four wide tiles ──
        add(PanelItem(QUICK_CAST, PanelKind.ROUND, PanelTopic.NETWORK, PanelOrigin.QUICK, "Cast", "Screen casting to a display or TV.", "ic_qs_cast"))
        add(PanelItem(QUICK_LOCK, PanelKind.ROUND, PanelTopic.SECURITY, PanelOrigin.QUICK, "Screen lock", "A PIN, pattern or password guards the phone.",
            "ic_nav_lock"))
        add(PanelItem(OPEN_SMARTVIEW, PanelKind.LAUNCH, PanelTopic.OTHERS, PanelOrigin.OPEN, "Smart View", "Mirror the screen to a TV or display.",
            "ic_qs_cast"))
        add(PanelItem(OPEN_MODES, PanelKind.LAUNCH, PanelTopic.OTHERS, PanelOrigin.OPEN, "Modes", "Sandbox, theme and mode presets.", "ic_nav_powersave"))
        add(PanelItem(OPEN_NEARBY, PanelKind.LAUNCH, PanelTopic.OTHERS, PanelOrigin.OPEN, "Nearby devices", "Share and connect with devices close by.",
            "ic_qs_nearby"))
        add(PanelItem(OPEN_DEVICES, PanelKind.LAUNCH, PanelTopic.OTHERS, PanelOrigin.OPEN, "Device control", "Smart-home controls (Home).", "ic_devices"))

        // ── the sections that keep their own rows ──
        add(PanelItem(SEC_BATTERY_HUNGER, PanelKind.SECTION, PanelTopic.BATTERY, PanelOrigin.SECTION, "Battery Hunger",
            "Drainers since the last charge and the background policy.", "ic_battery", needsShell = true))
        add(PanelItem(SEC_DISPLAY, PanelKind.SECTION, PanelTopic.UI, PanelOrigin.SECTION, "Display controls", "Scale, font size and zoom size.",
            "ic_ctl_brightness", needsShell = true))
        // ── the animated Background: every switch, the cadence and each shape as a row (the dropdown), not a section ──
        i.background?.let { b ->
            add(PanelItem(BG_ENABLED, PanelKind.ROUND, PanelTopic.UI, PanelOrigin.BACKGROUND, b.enableLabel, b.enableSubtitle, "ic_home"))
            add(PanelItem(BG_AUTO_ROTATE, PanelKind.ROUND, PanelTopic.UI, PanelOrigin.BACKGROUND, b.autoRotateLabel, b.autoRotateSubtitle, "ic_home"))
            add(PanelItem(BG_CYCLE, PanelKind.ROUND, PanelTopic.UI, PanelOrigin.BACKGROUND, b.cycleEnableLabel, b.cycleEnableSubtitle, "ic_home"))
            add(PanelItem(BG_MINUTES, PanelKind.ROUND, PanelTopic.UI, PanelOrigin.BACKGROUND, b.cycleMinutes.label, b.cycleMinutes.subtitle, "ic_home",
                min = b.cycleMinutes.min, max = b.cycleMinutes.max))
            for (sh in b.shapes) add(PanelItem(bgPickId(sh.id), PanelKind.ROUND, PanelTopic.UI, PanelOrigin.BACKGROUND, "Background shape: ${sh.label}",
                (if (sh.dim == 4) "4D" else "3D") + (if (sh.composition.isNotBlank()) " · ${sh.composition}" else ""), "ic_home"))
            for (sh in b.shapes) add(PanelItem(bgMemberId(sh.id), PanelKind.ROUND, PanelTopic.UI, PanelOrigin.BACKGROUND, "In the auto-cycle: ${sh.label}",
                "Ticked shapes take part in the auto-cycle rotation.", "ic_home"))
        }

        // ── the status card: not actions, on All only ──
        add(PanelItem(INFO_SIM, PanelKind.INFO, null, PanelOrigin.INFO, "SIM and network", "", "ic_ctl_mobile_data"))
        add(PanelItem(INFO_POWER, PanelKind.INFO, null, PanelOrigin.INFO, "Battery and power", "", "ic_battery"))
        add(PanelItem(INFO_VPN, PanelKind.INFO, null, PanelOrigin.INFO, "VPN and mesh", "", "ic_wg"))
        add(PanelItem(INFO_CALLS, PanelKind.INFO, null, PanelOrigin.INFO, "Calls", "", "ic_p_dialer"))
        add(PanelItem(INFO_SMS, PanelKind.INFO, null, PanelOrigin.INFO, "Messages", "", "ic_chat"))
        add(PanelItem(INFO_DATA, PanelKind.INFO, null, PanelOrigin.INFO, "Mobile data", "", "ic_ctl_mobile_data"))
        return out.values.toList()
    }

    /** The items of the topic page [topic], in panel order. */
    fun onPage(all: List<PanelItem>, topic: PanelTopic): List<PanelItem> = all.filter { it.topic == topic }

    /** The actions: everything but the read-only status columns. */
    fun actions(all: List<PanelItem>): List<PanelItem> = all.filter { it.kind != PanelKind.INFO }

    /** The page [id] of the Actions row opens: its topic, or null for All. */
    fun topicOfPage(pageId: String): PanelTopic? = PanelTopic.byId(pageId.removePrefix("act-"))

    /** The page of an item: the topic id, or "" for a status column. */
    fun pageOf(item: PanelItem): String = item.topic?.let { "act-${it.id}" }.orEmpty()

    /** Does a page showing [items] need the ADB shell status card (a shell-dependent item is drawn there). */
    fun showsAdbCard(items: List<PanelItem>): Boolean = items.any { it.needsShell }

    /** Round toggles per row of the container: 5 on wide screens, 4 on narrow ones. */
    fun columnsFor(widthDp: Int): Int = if (widthDp >= WIDE_DP) 5 else 4
    const val WIDE_DP = 480

    /**
     * The panel's blocks, each item exactly once: the items a slider pairs (dark mode, mute) ride the slider and leave the round container.
     * [pills] first, then [rounds], [sliders], the [infos] card, [launch] tiles, [sections], and the [buttons] row.
     */
    class Layout(
        val pills: List<PanelItem>, val rounds: List<PanelItem>, val sliders: List<PanelItem>, val infos: List<PanelItem>,
        val launch: List<PanelItem>, val sections: List<PanelItem>, val buttons: List<PanelItem>,
    ) {
        /** every item the layout draws, paired ones included (they sit on their slider) */
        fun drawnIds(items: List<PanelItem>): List<String> {
            val paired = sliders.mapNotNull { s -> s.pair.takeIf { it.isNotBlank() && items.any { i -> i.id == it } } }
            return (pills + rounds + sliders + infos + launch + sections + buttons).map { it.id } + paired
        }
    }

    fun layout(items: List<PanelItem>): Layout {
        val paired = items.filter { it.kind == PanelKind.SLIDER }.map { it.pair }.filter { it.isNotBlank() }.toSet()
        fun of(k: PanelKind) = items.filter { it.kind == k }
        return Layout(of(PanelKind.PILL), of(PanelKind.ROUND).filter { it.id !in paired }, of(PanelKind.SLIDER), of(PanelKind.INFO),
            of(PanelKind.LAUNCH), of(PanelKind.SECTION), of(PanelKind.BUTTON))
    }
}
