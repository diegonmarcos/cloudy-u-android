// #2490 the terminal settings of Cloud Termux and Cloud Nix-on-Droid, one declaration for both apps and the web build. It replaces the
// preference XML screens; parity/check.py holds every field to the frozen copy of that XML.
package com.diegonmarcos.fleet.terminalpages

enum class Kind { LINK, ACTION, TOGGLE, CHOICE }

/** title, summary, on, off and category are string resource names; [target] is the page a LINK opens; [hidden] is shown only when the host says so. */
data class SettingsItem(
    val kind: Kind,
    val key: String,
    val title: String,
    val summary: String? = null,
    val on: String? = null,
    val off: String? = null,
    val target: String? = null,
    val default: String? = null,
    val hidden: Boolean = false,
    val category: String? = null,
)

/** [store] names the PreferenceDataStore behind the page's toggles and choices; [xml] is the screen it replaced. */
data class SettingsPage(val id: String, val xml: String, val store: String? = null, val items: List<SettingsItem>)

private fun link(key: String, title: String, summary: String, target: String, hidden: Boolean = false) =
    SettingsItem(Kind.LINK, key, title, summary, target = target, hidden = hidden)

private fun action(key: String, title: String, summary: String? = null, hidden: Boolean = false) =
    SettingsItem(Kind.ACTION, key, title, summary, hidden = hidden)

/** [default] is what a fresh install reads (TermuxPreferenceConstants); Android reads its stores, the web starts from this. */
private fun toggle(category: String, key: String, title: String, on: String, off: String, default: Boolean) =
    SettingsItem(Kind.TOGGLE, key, title, on = on, off = off, category = category, default = default.toString())

private fun logLevel() = SettingsItem(Kind.CHOICE, "log_level", "termux_log_level_title", default = "1", category = "termux_logging_header")

private fun debuggingLink(target: String) =
    link(target, "termux_debugging_preferences_title", "termux_debugging_preferences_summary", target)

private fun keyLogging() = toggle(
    "termux_logging_header", "terminal_view_key_logging_enabled", "termux_terminal_view_key_logging_enabled_title",
    "termux_terminal_view_key_logging_enabled_on", "termux_terminal_view_key_logging_enabled_off", false,
)

private fun pluginPages(plugin: String, debugging: List<SettingsItem>) = listOf(
    SettingsPage("termux_$plugin", "termux_${plugin}_preferences", items = listOf(debuggingLink("termux_${plugin}_debugging"))),
    SettingsPage("termux_${plugin}_debugging", "termux_${plugin}_debugging_preferences", "$plugin.debugging", debugging),
)

const val ROOT_PAGE = "settings"

val SETTINGS_PAGES: List<SettingsPage> = listOf(
    SettingsPage(
        ROOT_PAGE, "root_preferences",
        items = listOf(
            link("termux", "termux_preferences_title", "termux_preferences_summary", "termux"),
            link("termux_api", "termux_api_preferences_title", "termux_api_preferences_summary", "termux_api", hidden = true),
            link("termux_float", "termux_float_preferences_title", "termux_float_preferences_summary", "termux_float", hidden = true),
            link("termux_tasker", "termux_tasker_preferences_title", "termux_tasker_preferences_summary", "termux_tasker", hidden = true),
            link("termux_widget", "termux_widget_preferences_title", "termux_widget_preferences_summary", "termux_widget", hidden = true),
            action("adb_shell", "adb_shell_preference_title", "adb_shell_preference_summary"),
            action("about", "about_preference_title"),
            action("donate", "donate_preference_title", hidden = true),
        ),
    ),
    SettingsPage(
        "termux", "termux_preferences",
        items = listOf(
            debuggingLink("debugging"),
            link("terminal_io", "termux_terminal_io_preferences_title", "termux_terminal_io_preferences_summary", "terminal_io"),
            link("terminal_view", "termux_terminal_view_preferences_title", "termux_terminal_view_preferences_summary", "terminal_view"),
        ),
    ),
    SettingsPage(
        "debugging", "termux_debugging_preferences", "debugging",
        listOf(
            logLevel(),
            keyLogging(),
            toggle(
                "termux_logging_header", "plugin_error_notifications_enabled", "termux_plugin_error_notifications_enabled_title",
                "termux_plugin_error_notifications_enabled_on", "termux_plugin_error_notifications_enabled_off", true,
            ),
            toggle(
                "termux_logging_header", "crash_report_notifications_enabled", "termux_crash_report_notifications_enabled_title",
                "termux_crash_report_notifications_enabled_on", "termux_crash_report_notifications_enabled_off", true,
            ),
        ),
    ),
    SettingsPage(
        "terminal_io", "termux_terminal_io_preferences", "terminal_io",
        listOf(
            toggle(
                "termux_keyboard_header", "soft_keyboard_enabled", "termux_soft_keyboard_enabled_title",
                "termux_soft_keyboard_enabled_on", "termux_soft_keyboard_enabled_off", true,
            ),
            toggle(
                "termux_keyboard_header", "soft_keyboard_enabled_only_if_no_hardware", "termux_soft_keyboard_enabled_only_if_no_hardware_title",
                "termux_soft_keyboard_enabled_only_if_no_hardware_on", "termux_soft_keyboard_enabled_only_if_no_hardware_off", false,
            ),
        ),
    ),
    SettingsPage(
        "terminal_view", "termux_terminal_view_preferences", "terminal_view",
        listOf(
            toggle(
                "termux_terminal_view_view_header", "terminal_margin_adjustment", "termux_terminal_view_terminal_margin_adjustment_title",
                "termux_terminal_view_terminal_margin_adjustment_on", "termux_terminal_view_terminal_margin_adjustment_off", true,
            ),
        ),
    ),
) + pluginPages("api", listOf(logLevel())) +
    pluginPages("float", listOf(logLevel(), keyLogging())) +
    pluginPages("tasker", listOf(logLevel())) +
    pluginPages("widget", listOf(logLevel()))
