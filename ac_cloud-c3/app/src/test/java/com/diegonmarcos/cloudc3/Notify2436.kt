package com.diegonmarcos.cloudc3

/** #2436 the ntfy service as the ticket moves it: from Capital > FinTerm under Cloudy-C3 > Obsv, named Notify; the frozen baselines are read through this, never regenerated. */
object Notify2436 {
    const val ID = "prj-capital-finterm_svc_infra-obs-ntfy"
    private const val MAP = "topo_psvc_"
    private fun moved(id: String) = id == ID || id.startsWith(ID + "_")

    /** The label [id] has now. The Topology maps of the two renamed Unix projects were regenerated with their #2276 names, which the committed copy still lacked. */
    fun label(id: String, old: String) = when {
        id == ID -> "Notify"
        id == ID + "_docs" -> "Docs"   // it keeps its Docs inside itself, as Obsv > Notify
        id == MAP + ID + "_containers_graphic" -> "Unix_Cloudy-C3 Notify"
        id.startsWith(MAP + "prj-unix-") -> old.replace("Unix_SuperApp ", "Unix_Cloudy-Android ").replace("Unix_Cloud-me ", "Unix_Cloud Me ")
        else -> old
    }

    fun icon(id: String, old: String) = if (id == ID + "_docs") "info" else old

    fun project(id: String, old: String) = if (moved(id)) "pj-unix-cloudy" else old

    /** [ids] with Notify's Topology map where the generator puts it now: after the Android project's, in the project order. */
    fun arrange(ids: List<String>): List<String> {
        val map = MAP + ID + "_containers_graphic"
        val next = ids.indexOfFirst { it.startsWith(MAP + "prj-unix-cloudme") }
        if (map !in ids || next < 0) return ids
        return ids.filter { it != map }.toMutableList().apply { add(indexOf(ids[next]), map) }
    }
}
