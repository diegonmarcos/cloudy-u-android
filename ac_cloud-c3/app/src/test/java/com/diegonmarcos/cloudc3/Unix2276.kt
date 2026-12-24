package com.diegonmarcos.cloudc3

/** #2276 the Unix projects as the ticket renames, adds and orders them; the frozen nav baselines are read through this, never regenerated. */
object Unix2276 {
    private val renamed = mapOf("superapp" to "📱 Cloudy-Android", "cloudy" to "☁️ Cloudy-C3", "cloudme" to "🙋 Cloud Me")
    private val order = listOf("webapps", "superapp", "linux", "cloudy", "cloudme")
    private val added = setOf("webapps", "linux")

    /** The label [id] has now: the Projects chip (prj-unix-*) keeps its emoji, the Apps page (pj-unix-*) is the plain name; any other id keeps [old]. */
    fun label(id: String, old: String): String {
        val now = renamed[id.substringAfter("-unix-", "")] ?: return old
        return when {
            id.startsWith("prj-unix-") -> now
            id.startsWith("pj-unix-") -> now.substringAfter(' ')
            else -> old
        }
    }

    /** [ids] without the two added projects. */
    fun withoutAdded(ids: List<String>): List<String> = ids.filterNot { "-unix-" in it && it.substringAfter("-unix-") in added }

    /** [ids] with the Unix projects in the new order (other ids keep their place). */
    fun arrange(ids: List<String>): List<String> {
        val unix = ids.filter { it.startsWith("prj-unix-") }.sortedBy { order.indexOf(it.removePrefix("prj-unix-")) }.iterator()
        return ids.map { if (it.startsWith("prj-unix-")) unix.next() else it }
    }
}
