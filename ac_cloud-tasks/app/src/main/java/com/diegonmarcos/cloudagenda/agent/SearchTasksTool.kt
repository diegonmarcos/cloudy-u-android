package com.diegonmarcos.cloudagenda.agent

import com.diegonmarcos.cloudagenda.data.TasksStore
import com.diegonmarcos.superapp.ai.AiTool
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

/** The AI box's read-only tool: the model may look through the tasks. It changes nothing, so it asks no consent. */
class SearchTasksTool(private val repo: TasksStore) : AiTool {
    override val name = "search_tasks"
    override val description = "Search the user's tasks and subtasks by words in the name, details, location, status, tags or dates (yyyy-MM-dd). Read only."
    override val schema = """{"type":"object","properties":{"query":{"type":"string","description":"words to look for"}},"required":["query"]}"""

    override fun run(args: JsonObject): String {
        val snapshot = repo.snapshot()
        val found = TaskSearch.search(snapshot, (args["query"] as? JsonPrimitive)?.contentOrNull.orEmpty())
        return if (found.isEmpty()) "no task matches" else found.joinToString("\n") { TaskSearch.describe(snapshot, it) }
    }
}
