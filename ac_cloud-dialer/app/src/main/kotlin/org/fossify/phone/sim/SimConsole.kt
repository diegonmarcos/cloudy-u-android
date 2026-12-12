package org.fossify.phone.sim

import com.diegonmarcos.superapp.bottomnav.NavPage

/** One card of the SIM console: [fieldIds] are the declared (sim-fields) field ids it draws; [kind] says what else it holds. */
data class SimSection(val id: String, val title: String, val subtitle: String = "", val fieldIds: List<String> = emptyList(), val kind: String = "fields")

/**
 * #2102 the SIM console's structure. Reorganising adds structure only: every Detected row ([SimFields.detected]), every declared
 * field of every sim-fields group, the usage card and every action stay. SimConsoleParityTest proves it against the previous list.
 */
object SimConsole {
    const val DETECTED = "detected"
    const val RADIO = "radio"
    const val DATA = "data"
    const val USAGE = "usage"
    const val QR = "qr"

    /** The card title for a sim-fields group (the schema label stays as the subtitle when it says more). */
    fun title(g: SimGroup): String = when (g.id) { "secrets" -> "PIN & PUK"; else -> g.label }

    /** Card order: QR, Detected, Radio / Network, Data / IP, then each declared group (Line, Plan, Line owner, Provider, PIN & PUK, Notes), then Usage. */
    fun sections(schema: SimSchema?, active: Boolean): List<SimSection> =
        listOf(
            SimSection(QR, "Share this SIM", kind = QR),
            SimSection(DETECTED, "Detected", kind = DETECTED),
        ) + (if (active) listOf(SimSection(RADIO, "Radio / Network", kind = RADIO), SimSection(DATA, "Data / IP", kind = DATA)) else emptyList()) +
            schema?.let { sc -> sc.groups.map { g -> SimSection(g.id, title(g), if (title(g) != g.label) g.label else "", sc.inGroup(g.id).map { it.id }) } }.orEmpty() +
            (if (active) listOf(SimSection(USAGE, "Usage", kind = USAGE)) else emptyList())

    /** What a row of the console can do (the previous detail page's gestures, kept, plus the grant request). */
    val ACTIONS: Set<String> = setOf("copy", "edit", "save", "cancel", "clear", "reveal", "copy-secret", "edit-secret", "request-grant", "grant-perms")

    /** Chips of a SIM's header: status, type, RAT, roaming, defaults, metered. */
    fun chips(c: SimCard, l: SimLive?): List<Pair<String, String>> = buildList {
        add((if (!c.active && c.subscriptionId == null) "Empty slot" else if (c.active) "Active" else "Inactive") to if (c.active) "ok" else "dim")
        add((if (c.embedded) "eSIM" else "Physical") to "info")
        l?.rat?.let { add(it to "info") }
        l?.nrMode?.let { add(it to "info") }
        (l?.roaming ?: c.roaming)?.let { add((if (it) "Roaming" else "Home") to if (it) "warn" else "ok") }
        if (c.defaultData) add("Data SIM" to "info")
        if (c.defaultVoice) add("Voice SIM" to "info")
        if (c.defaultSms) add("SMS SIM" to "info")
        l?.metered?.let { add((if (it) "Metered" else "Unmetered") to "dim") }
        SimLiveRows.quality(l?.rsrp)?.let { add(it to "dim") }
    }
}

/** #2102 the SIMs page's top-nav pages: the declared All page, then one page per SIM / eSIM profile (active first in slot order). */
object SimTabs {
    const val PAGE_PREFIX = "sim:"
    const val ICON = "sim_card"

    fun pageId(c: SimCard): String = PAGE_PREFIX + SimFields.key(c)

    /** [allId] / [allLabel] come from build.json::ui (the sims section's declared page). */
    fun pages(allId: String, allLabel: String, cards: List<SimCard>): List<NavPage> =
        listOf(NavPage(allId, allLabel, ICON)) +
            cards.sortedWith(compareByDescending<SimCard> { it.active }.thenBy { if (it.slot < 0) Int.MAX_VALUE else it.slot })
                .map { NavPage(pageId(it), SimFields.title(it).ifBlank { "SIM" }, ICON) }

    /** The SIM key a selected page id stands for; null = the All page. */
    fun keyOf(pageId: String?): String? = pageId?.takeIf { it.startsWith(PAGE_PREFIX) }?.removePrefix(PAGE_PREFIX)
}
