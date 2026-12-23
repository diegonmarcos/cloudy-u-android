package com.diegonmarcos.cloudc3.pages

/**
 * #2155 The Health report: ONE Markdown document of all five Obsv > Health pages (Summary, Infra, Services, Containers, Engines), built through the shared
 * [ReportMd]. It is built from the very boards the pages draw ([HealthBoard.build] over the same reads), so it shows exactly what the pages show and follows
 * every change of what they read, the mesh SoT included. Title, as-of, verdict, the sources with their real error or "Not read", then one section per page
 * with every row and every field of the row's detail sheet. A source with no answer is "Not read": never up, never down.
 */
object HealthReport {
    const val KIND = "health"
    const val TITLE = "Cloud C3 Health report"

    /** [reads] with a "Not read: not loaded" entry for every path of [paths] that has no read at all (a source nobody asked yet). */
    fun filled(reads: Map<String, HealthBoard.Read>, paths: Collection<String>): Map<String, HealthBoard.Read> =
        reads + paths.filter { it !in reads }.associateWith { HealthBoard.Read(null, 0L, "not loaded") }

    /** The state of one source in words: read (as of), a kept copy whose refresh failed (as of, the error), or Not read (the error). */
    fun sourceState(r: HealthBoard.Read?): String = when {
        r == null -> "${ReportMd.NOT_READ}: not loaded"
        r.body == null -> "${ReportMd.NOT_READ}: ${r.error ?: "no answer"}"
        r.error != null -> "Kept copy as of ${ReportMd.stamp(r.at)}, refresh failed: ${r.error}"
        else -> "Read as of ${ReportMd.stamp(r.at)}"
    }

    fun build(i: HealthBoard.In): String {
        val vmIds = i.vms.map { it.id }
        val all = HealthBoard.sources(HealthBoard.SUMMARY, vmIds)
        val input = i.copy(reads = filled(i.reads, all.map { it.second }))
        val boards = HealthBoard.PAGES.associateWith { HealthBoard.build(it, input) }
        val summary = boards.getValue(HealthBoard.SUMMARY)
        val doc = ReportMd.Doc(TITLE)
        doc.meta("As of", "${ReportMd.stamp(i.now)} (generated); answers ${HealthBoard.stampText(summary.stamp, i.now)}")
        doc.meta("Verdict", "${summary.headline} (${HealthBoard.countsText(summary.counts)})")
        doc.meta("Pages", HealthBoard.PAGES.joinToString(", ") { HealthBoard.label(it) })
        doc.meta("Reading", "\"${ReportMd.NOT_READ}\" means the source gave no answer: it is never Up and never Down. A kept copy is marked with the time it was taken.")

        doc.h2("Sources")
        val users = HealthBoard.PAGES.filter { it != HealthBoard.SUMMARY }.associateWith { p -> HealthBoard.sources(p, vmIds).map { it.second }.toSet() }
        doc.table(listOf("Source", "Path", "Used by", "State"), all.map { (label, path) ->
            listOf(label, path, users.filterValues { path in it }.keys.joinToString(", ") { HealthBoard.label(it) }, sourceState(input.reads[path]))
        })

        HealthBoard.PAGES.forEach { page ->
            val b = boards.getValue(page)
            doc.h2(HealthBoard.label(page))
            doc.fact("Headline", b.headline)
            doc.fact("As of", HealthBoard.stampText(b.stamp, i.now))
            doc.fact("Counts", HealthBoard.countsText(b.counts))
            if (b.probe.isNotBlank()) doc.fact("Probe", b.probe)
            if (b.stamp.errors.isEmpty()) doc.fact("Refresh errors", "none") else b.stamp.errors.forEach { doc.fact("Refresh failed", it) }
            doc.gap()
            if (b.rows.isEmpty()) doc.para("Nothing is declared for this page.")
            HealthBoard.grouped(b.rows).forEach { (group, rows) ->
                if (group.isNotBlank()) doc.h3("$group (${HealthBoard.countsText(HealthBoard.counts(rows))})")
                rows.forEach { r -> row(doc, r, i.now) }
                doc.gap()
            }
        }
        return doc.render()
    }

    /** One row and every field of its detail sheet: the state, the whole reason, the metric, the group and area, since when, the link, the action, every fact. */
    private fun row(doc: ReportMd.Doc, r: HealthBoard.Row, now: Long) {
        doc.bullet("**${ReportMd.one(r.title)}**: ${r.stateWord}")
        doc.fact("State", r.stateWord, 1)
        doc.fact("Reason", r.reason, 1)
        if (r.metric.isNotBlank()) doc.fact("Metric", r.metric, 1)
        doc.fact("Area", HealthBoard.label(r.page), 1)
        if (r.group.isNotBlank()) doc.fact("Group", r.group, 1)
        if (r.since > 0) doc.fact("Since", "${ReportMd.stamp(r.since)} (${HealthBoard.ago(now, r.since)})", 1)
        if (r.url.isNotBlank()) doc.fact("Link", r.url, 1)
        if (r.action.isNotBlank()) doc.fact("Action", r.action, 1)
        r.facts.forEach { doc.fact(it.key, it.value, 1) }
    }
}
