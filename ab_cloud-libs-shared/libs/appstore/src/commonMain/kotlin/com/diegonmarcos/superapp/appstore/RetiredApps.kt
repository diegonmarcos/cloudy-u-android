package com.diegonmarcos.superapp.appstore

/**
 * #1707 RETIRED APPS. An app removed from the fleet (its APK is no longer published) that is still installed on a phone is shown in the
 * Store as retired, with an Uninstall action and a pointer to where its function lives now, instead of silently vanishing.
 * The declaration is assets/appstore-retired-apps.json; the parser is pure so it is unit-tested on the JVM.
 */
object RetiredApps {
    const val ASSET = "appstore-retired-apps.json"

    class Entry(
        val pkg: String, val label: String, val retired: String,
        val replacementLabel: String, val replacementPackage: String, val reason: String,
        /** #2495 the launcher id the app had (`extapp:<externalId>`) and where that id opens now; both blank when it has no redirect. */
        val externalId: String = "", val replacementTarget: String = "",
    )

    /** Every well-formed entry of [json]; an unreadable document or a malformed entry yields nothing for it, never a crash. */
    fun parse(json: String?): List<Entry> {
        val root = jsonDocument(json ?: return emptyList()) ?: return emptyList()
        return root.objects("apps").mapNotNull { o ->
            val pkg = o.str("package").trim()
            if (pkg.isEmpty()) return@mapNotNull null
            Entry(
                pkg, o.str("label").ifBlank { pkg }, o.str("retired"),
                o.str("replacement_label"), o.str("replacement_package"), o.str("reason"),
                o.str("external_id"), o.str("replacement_target"),
            )
        }
    }

    /** #2495 where a saved `extapp:<externalId>` of a retired app opens now, or null. */
    fun redirect(entries: List<Entry>, externalId: String): String? =
        entries.firstOrNull { externalId.isNotBlank() && it.externalId == externalId }?.replacementTarget?.takeIf { it.isNotBlank() }

    /** The one meta line of a retired row. */
    fun meta(e: Entry): String = "retired" + if (e.retired.isNotBlank()) " ${e.retired}" else ""

    /** The explanation under it: where the function lives now, then the reason. */
    fun explain(e: Entry): String =
        listOf(
            if (e.replacementLabel.isNotBlank()) "Now in ${e.replacementLabel}." else "",
            e.reason,
        ).filter { it.isNotBlank() }.joinToString(" ")
}
