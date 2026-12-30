package com.diegonmarcos.cloudagenda.data

import com.diegonmarcos.cloudagenda.time.LocalDate
import kotlinx.serialization.json.jsonObject

/** One task of a sample project: [start] is a day offset from the trip's first day, [days] its length. */
data class SampleTask(val name: String, val start: Int, val days: Int, val location: String, val status: TaskStatus, val details: String)

data class SampleList(val name: String, val tasks: List<SampleTask>)

/** A project seeded once as sample data (assets/projects.json): the user can delete it, and it is never given back. */
data class SampleProject(val id: String, val name: String, val startOffset: Int, val lists: List<SampleList>)

/** The project data file: the sample projects and the per-project calendar configs. Pure parsing. */
object SampleProjects {
    const val ASSET = "projects.json"

    fun parse(json: String): List<SampleProject> = dataObject(json).optArray("samples").objects().map { o ->
        SampleProject(
            o.getString("id"), o.getString("name"), o.optInt("startOffset", 0),
            o.optArray("lists").objects().map { l ->
                SampleList(l.getString("name"), l.optArray("tasks").objects().map { t ->
                    SampleTask(t.getString("name"), t.optInt("start"), t.optInt("days", 1), t.optString("location"), TaskStatus.of(t.optString("status")), t.optString("details"))
                })
            },
        )
    }

    fun parseConfigs(json: String): ProjectConfigs {
        val o = dataObject(json).optObject("configs") ?: return ProjectConfigs.EMPTY
        return ProjectConfigs(o.keys.associateWith { name ->
            val c = o.getValue(name).jsonObject
            ProjectConfig(c.optString("calendar_mode").ifBlank { null }, c.optArray("lane_order").strings())
        })
    }

    /** The first day of a sample's schedule when it is seeded on [today]. */
    fun firstDay(s: SampleProject, today: LocalDate): LocalDate = today.plusDays(s.startOffset.toLong())
}
