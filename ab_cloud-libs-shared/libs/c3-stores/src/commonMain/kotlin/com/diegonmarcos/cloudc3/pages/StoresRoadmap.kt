package com.diegonmarcos.cloudc3.pages

import com.diegonmarcos.cloudc3.pages.StoresBoard.Board
import com.diegonmarcos.cloudc3.pages.StoresBoard.Fact
import com.diegonmarcos.cloudc3.pages.StoresBoard.Line
import com.diegonmarcos.cloudc3.pages.StoresBoard.Read
import com.diegonmarcos.cloudc3.pages.StoresBoard.Row
import com.diegonmarcos.cloudc3.pages.StoresBoard.Section
import com.diegonmarcos.cloudc3.pages.StoresBoard.Tone

/**
 * #2509 Stores > RoadMaps over the ticket index: each roadmap item (declared in the manifest) with the tickets whose metadata.roadmap names it, and the same tickets cut by
 * project, repo, category (registry area), family, scope, priority, status group, batch, effort and model. Progress is added up from the tickets' stages. A card opens its
 * tickets; a ticket opens as on the Tickets pages. A completed ticket with no roadmap item is history, not plan: it is on no card.
 */
object StoresRoadmap {
    const val NONE = "No roadmap"
    val PAGES = listOf("items", "project", "repo", "category", "family", "scope", "priority", "timeline").map { "roadmap_$it" }

    private class One(val t: StoresTickets.Ticket, val d: StoresTickets.Derived, val row: Row) {
        val kind get() = when { !t.open -> "done"; t.state == "on_hold" -> "hold"; d.stage == 0 -> "idle"; else -> "doing" }
    }

    private val WORDS = mapOf("done" to "completed", "doing" to "doing", "idle" to "idle", "hold" to "on hold")

    /** The values of [t] under one grouping; a ticket of several repos is in each. */
    private fun values(view: String, o: One): List<String> = when (view) {
        "repo" -> o.t.repos.ifEmpty { listOf("no repo") }
        "category" -> listOf(o.t.areaName.ifBlank { "no category" })
        "family" -> listOf(o.t.familyName.ifBlank { "no family" })
        "group" -> listOf(o.d.section)
        else -> listOf(o.row.meta[view].orEmpty())
    }

    private fun card(view: String, key: String, title: String, tickets: List<One>, note: String, group: String = "", depends: List<String> = emptyList()): Row {
        val counts = StoresBoard.BAR_KINDS.map { k -> k to tickets.count { it.kind == k } }.filter { it.second > 0 }
        val summary = counts.joinToString(" \u00B7 ") { "${it.second} ${WORDS.getValue(it.first)}" }.ifBlank { "no ticket" }
        val lines = tickets.sortedWith(compareBy<One>({ !it.t.open }, { it.d.stage }, { it.t.id.toIntOrNull() ?: 0 })).map {
            Line(it.row.tone, "${it.t.subject.ifBlank { "#${it.t.id}" }} (${it.t.status}, ${it.d.section.substringAfter(' ')})", act = "row:ticket:${it.t.id}")
        }
        return Row(
            id = "roadmap:$view:$key", group = group, state = "info", tone = Tone.NONE, title = title,
            reason = listOf(summary, note).filter { it.isNotBlank() }.joinToString("\n"), metric = "${tickets.size} tickets", bar = counts,
            facts = counts.map { Fact(WORDS.getValue(it.first), it.second.toString()) },
            sections = listOf(Section("Depends on", depends.map { Line(Tone.NONE, it) }), Section("Tickets", lines)),
            meta = mapOf("v" to view, "search" to (listOf(title, note) + tickets.map { it.row.meta["search"].orEmpty() }).joinToString(" ").lowercase()),
        )
    }

    fun board(page: String, reads: Map<String, Read>, now: Long): Board {
        // the ticket page says what is read, from where and what failed; its rows are the ones a card opens
        val all = StoresTickets.board("all", reads, now)
        val decl = StoresTickets.declared(reads[StoresTickets.MANIFEST]?.body)
        val rows = all.linked.associateBy { it.id }
        val ci = StoresTickets.runs(reads)
        val hand = StoresTickets.switches(reads[StoresTickets.SWITCHED]?.body)
        val planned = StoresTickets.shards(reads[StoresTickets.MANIFEST]?.body).flatMap { StoresTickets.parseShard(reads[StoresTickets.shardKey(it.file)]?.body) }
            .filter { it.open || decl.title(it.roadmap) != null }
            .map { One(it, StoresTickets.derive(it, ci, now / 1000, hand[it.id], decl.statusStage), rows.getValue("ticket:${it.id}")) }
        val byItem = planned.groupBy { if (decl.title(it.t.roadmap) == null) "" else it.t.roadmap }
        val items = decl.items.map { it to byItem[it.id].orEmpty() }
        fun depends(i: StoresTickets.Item) = i.depends.map { decl.title(it) ?: it }
        val cards = if (planned.isEmpty()) emptyList() else if (page == "timeline") {
            items.sortedWith(compareBy({ it.first.target.ifBlank { "9999" } }, { it.first.order })).map { (i, ts) ->
                card("timeline", i.id, i.title, ts, depends(i).takeIf { it.isNotEmpty() }?.let { "after " + it.joinToString(", ") }.orEmpty(), i.target.ifBlank { "No target month" }, depends(i))
            }
        } else {
            decl.views.flatMap { (view, _) ->
                if (view == "items") items.map { (i, ts) -> card(view, i.id, i.title, ts, if (i.target.isBlank()) "" else "target ${i.target}", depends = depends(i)) } +
                    listOfNotNull(byItem[""]?.let { card(view, "none", NONE, it, "") })
                else planned.flatMap { o -> values(view, o).map { it to o } }.groupBy({ it.first }, { it.second }).entries.sortedByDescending { it.value.size }.map { (value, ts) ->
                    card(view, value, value, ts, ts.mapNotNull { decl.title(it.t.roadmap) }.distinct().ifEmpty { listOf(NONE) }.joinToString(" \u00B7 "))
                }
            }
        }
        val mapped = planned.count { decl.title(it.t.roadmap) != null }
        return Board(
            page = "roadmap_$page",
            headline = if (all.rows.isEmpty()) "RoadMaps (not read)" else (if (page == "timeline") "Timeline" else "RoadMaps") + ": ${decl.items.size} items \u00B7 $mapped of ${planned.size} tickets mapped",
            states = emptyList(), rows = cards, linked = all.linked, stamp = all.stamp, sources = all.sources, note = all.note, button = all.button,
            empty = all.empty, searchable = true, split = true, view = page,
            views = if (page == "timeline") emptyList() else decl.views,
        )
    }
}
