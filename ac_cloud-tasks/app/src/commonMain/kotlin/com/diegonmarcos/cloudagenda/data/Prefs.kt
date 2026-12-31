package com.diegonmarcos.cloudagenda.data

/** The Settings ▸ Appearance choice. */
enum class ThemeMode(val id: String, val label: String) {
    LIGHT("light", "Light"),
    DARK("dark", "Dark"),
    SYSTEM("system", "System");

    /** Whether the app draws dark, given what the system is in. */
    fun isDark(systemDark: Boolean): Boolean = when (this) {
        LIGHT -> false
        DARK -> true
        SYSTEM -> systemDark
    }

    companion object {
        fun of(id: String?): ThemeMode = entries.firstOrNull { it.id == id } ?: SYSTEM
    }
}

/** What the controller keeps across restarts: tasks_prefs on the phone, the browser's kv on the web. */
interface TasksPrefsStore {
    var filter: TaskFilter
    var selectedListId: String
}
