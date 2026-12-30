package com.diegonmarcos.cloudcontacts

import com.diegonmarcos.cloudcontacts.facets.ContactFacets
import com.diegonmarcos.cloudcontacts.facets.ContactOrigin
import com.diegonmarcos.cloudcontacts.facets.Facet
import com.diegonmarcos.cloudcontacts.facets.OriginCategory
import com.diegonmarcos.superapp.contacts.ChannelConfig
import com.diegonmarcos.superapp.contacts.Channels
import com.diegonmarcos.superapp.contacts.Person
import com.diegonmarcos.superapp.contacts.PersonChannel

/** One merged person with what every list and the switchboard draw of it. */
data class Row(
    val person: Person,
    val initials: String,
    val business: Boolean,
    val origins: List<ContactOrigin>,
    val categories: List<OriginCategory>,
    val groups: List<String>,
    val channels: List<PersonChannel>,
    /** The lazy list key: unique over the list even if two people ever share an id. */
    val key: String = person.id,
)

data class GroupRow(val name: String, val default: Boolean, val count: Int)

/** Everything the screens show, derived from the merged people and the group assignment. */
class ContactsData(
    people: List<Person>,
    val registry: List<ChannelConfig>,
    val assigned: Map<String, Set<String>>,
    /** Contacts per source key, unmerged. */
    val sources: Map<String, Int>,
) {
    val rows: List<Row> = unique(people.sortedBy { it.name.lowercase() }.map { p ->
        val facet = Facet(p.id, p.name, p.org, p.sources)
        val origins = ContactFacets.origins(facet)
        Row(
            p, initials(p.name), ContactFacets.isBusiness(facet), origins, origins.map { it.category }.distinct(),
            assigned[p.id].orEmpty().sorted(), Channels.forPerson(p, registry),
        )
    })

    val groupNames: List<String> = ContactFacets.groupNames(assigned)
    val groups: List<GroupRow> = rows.map { it.person.id }.toSet().let { ids ->
        groupNames.map { g -> GroupRow(g, g in ContactFacets.DEFAULT_GROUPS, assigned.count { (id, gs) -> id in ids && g in gs }) }
    }

    /** The All page's chips: sources grouped by their readable label, with contact counts. */
    val sourceLabels: Map<String, List<String>> = sources.keys.groupBy { classifySource(it) }

    fun all(query: String, label: String?): List<Row> = rows.filter { r ->
        (label == null || r.person.sources.any { it in sourceLabels[label].orEmpty() }) &&
            matches(query, listOf(r.person.name, r.person.org, r.person.title) + r.person.sources)
    }

    fun business(query: String): List<Row> = rows.filter { it.business && matchesRow(it, query) }

    fun persons(query: String, category: OriginCategory?, origin: ContactOrigin?): List<Row> = rows.filter { r ->
        !r.business && (category == null || category in r.categories) && (origin == null || origin in r.origins) && matchesRow(r, query)
    }

    fun members(group: String): List<Row> = rows.filter { group in it.groups }

    private fun matchesRow(r: Row, query: String) =
        matches(query, listOf(r.person.name, r.person.org, r.person.title) + r.person.sources + r.origins.map { it.label })

    private fun matches(query: String, fields: List<String>): Boolean {
        val q = query.trim().lowercase()
        return q.isEmpty() || fields.joinToString(" ").lowercase().contains(q)
    }

    companion object {
        /** A repeated id gets its repeat number: a lazy list refuses two equal keys. */
        fun unique(rows: List<Row>): List<Row> {
            val seen = HashMap<String, Int>()
            return rows.map { r ->
                val n = seen.getOrElse(r.person.id) { 0 }
                seen[r.person.id] = n + 1
                if (n == 0) r else r.copy(key = "${r.person.id}#$n")
            }
        }

        /** A source key ("local", "gmail:me@x", "linkedin", ...) as the chip and provenance label. */
        fun classifySource(key: String): String = when {
            key == "local" -> "Phone"
            key.startsWith("gmail", ignoreCase = true) || key.contains("google", ignoreCase = true) -> "Gmail"
            key == "linkedin" -> "LinkedIn"
            key == "instagram" -> "Instagram"
            else -> key.replaceFirstChar { it.uppercaseChar() }
        }

        fun initials(name: String): String =
            name.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }.take(2).map { it.first().uppercaseChar() }.joinToString("")

        /** The avatar hue: the same name always gets the same colour. */
        fun hue(name: String): Int = (name.fold(0u) { h, c -> h * 31u + c.code.toUInt() } % 360u).toInt()
    }
}
