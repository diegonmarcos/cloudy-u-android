package com.diegonmarcos.clocktools

/**
 * #1964 the Clock's subpages, declared ONCE, in order. The lib's FullClock draws exactly these (Cloud Tasks' Clock), Cloud Calc's
 * Tools > Clock modes (build.json ui.modes with tab "clock") are held equal to it by Calc's DeclarationsTest, and Cloud Tasks'
 * own test pins its Clock to Cloud Calc's, so the two apps cannot drift apart.
 */
object ClockSubpages {
    val IDS: List<String> = listOf("world", "alarms", "timers", "stopwatch", "interval", "bedtime", "pomodoro")

    /**
     * #1987 Cloud Calc's Tools > Clock keeps only the World clock (an owner-named removal); Cloud Tasks and the SuperApp keep
     * every page of [IDS]. Calc's build.json clock modes are held equal to this, and Calc hands a link to any other page to
     * Cloud Tasks ([MOVED_TO_TASKS], [TASKS_PACKAGE]), or opens the World clock when Cloud Tasks is not installed.
     */
    val CALC: List<String> = listOf("world")
    val MOVED_TO_TASKS: List<String> = IDS.filter { it !in CALC }
    const val TASKS_PACKAGE = "com.diegonmarcos.cloudagenda"

    /**
     * #2054 the order the Clock's top subpage bar (libs:ui-nav-bars' NavBarTopSecondRow, declared in the host's
     * build.json::ui.sections like every app's subpages) shows them: World clock, Alarms, then the others in the order the
     * Clock's bottom island showed them (ClockLook.ISLAND_ORDER: stopwatch, timers, then interval, bedtime, Pomodoro). The
     * same seven pages as [IDS]; only the order differs (rule 16, ClockSubpagesTest).
     */
    val BAR: List<String> = listOf("world", "alarms") + ClockLook.islandOrder(IDS).filter { it != "world" && it != "alarms" }

    /** #2054 the page the Clock opens on when nothing names one. */
    const val FIRST = "world"

    /**
     * #2054 every id a Clock page was ever reached by, to the page it is now: a page id, a notification's mode kind
     * (worldclock), the Clock's old single page in Cloud Tasks ("clock", the route tasks/clock), and an island index from
     * before the bar moved to the top (FullClock's initialTab: the position in [IDS]). Null for an id that never named one.
     */
    fun resolve(old: String?): String? = when {
        old == null -> null
        old == "clock" -> FIRST
        old.toIntOrNull() != null -> IDS.getOrNull(old.toInt())
        else -> idOf(old)
    }

    /** The subpage a notification's mode kind or a link names: the World clock's kind is worldclock, the rest are their id. */
    fun idOf(kindOrId: String?): String? = when (kindOrId) {
        null -> null
        "worldclock" -> "world"
        else -> kindOrId.takeIf { it in IDS }
    }
}
