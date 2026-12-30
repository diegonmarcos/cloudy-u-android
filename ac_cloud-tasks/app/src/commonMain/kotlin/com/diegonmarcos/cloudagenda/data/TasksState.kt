package com.diegonmarcos.cloudagenda.data

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.add
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject

/** A table row: the record and the two columns it is ordered by. */
internal class Row<T>(val value: T, val position: Int, val created: Long) {
    fun with(next: T) = Row(next, position, created)
}

/** The tables of [DocumentTasksStore]. */
internal class TasksState {
    val projects = LinkedHashMap<String, Row<Project>>()
    val lists = LinkedHashMap<String, Row<TaskList>>()
    val tasks = LinkedHashMap<String, Row<Task>>()
    val tags = LinkedHashMap<String, Tag>()
    val meta = LinkedHashMap<String, String>()
    val proposals = LinkedHashMap<String, Proposal>()
    var agent = AgentConfig()
}

/** The document a [DocumentTasksStore] writes: every column of the SQLite schema that the app reads. */
internal object TasksStateJson {
    fun encode(s: TasksState): String = buildJsonObject {
        putJsonArray("projects") {
            s.projects.values.forEach { r -> addJsonObject { put("id", r.value.id); put("name", r.value.name); put("position", r.position); put("created_at", r.created) } }
        }
        putJsonArray("lists") {
            s.lists.values.forEach { r ->
                addJsonObject { put("id", r.value.id); put("project_id", r.value.projectId); put("name", r.value.name); put("position", r.position); put("created_at", r.created) }
            }
        }
        putJsonArray("tasks") {
            s.tasks.values.forEach { r ->
                val t = r.value
                addJsonObject {
                    put("id", t.id); put("list_id", t.listId); put("parent_id", t.parentId); put("name", t.name); put("details", t.details)
                    put("date_target", t.dateTarget); put("date_deadline", t.dateDeadline); put("location", t.location); put("status", t.status.id)
                    put("position", r.position); put("created_at", r.created)
                    putJsonArray("tags") { t.tagIds.forEach { add(it) } }
                    putJsonArray("attachments") {
                        t.attachments.forEach { a -> addJsonObject { put("id", a.id); put("kind", a.kind.id); put("uri", a.uri); put("label", a.label) } }
                    }
                }
            }
        }
        putJsonArray("tags") { s.tags.values.forEach { addJsonObject { put("id", it.id); put("name", it.name); put("color", it.color) } } }
        putJsonObject("meta") { s.meta.forEach { (k, v) -> put(k, v) } }
        putJsonArray("proposals") {
            s.proposals.values.forEach { p ->
                addJsonObject {
                    put("id", p.id); put("kind", p.kind.id); put("title", p.title); put("details", p.details); put("date_target", p.dateTarget)
                    put("date_deadline", p.dateDeadline); put("location", p.location); put("source_ref", p.sourceRef); put("source_subject", p.sourceSubject)
                    put("confidence", p.confidence); put("status", p.status.id); put("created_at", p.createdAt); put("task_id", p.taskId)
                }
            }
        }
        val a = s.agent
        putJsonObject("agent") {
            put("enabled", a.enabled); put("source", a.source.id); put("account", a.account); put("jmap_url", a.jmapUrl); put("jmap_auth", a.jmapAuth.id)
            put("mailboxes", a.mailboxes); put("frequency_minutes", a.frequencyMinutes); put("agent", a.agent); put("model", a.model)
            put("extract_events", a.extractEvents); put("extract_bookings", a.extractBookings); put("extract_invoices", a.extractInvoices)
            put("extract_deadlines", a.extractDeadlines); put("target_list_id", a.targetListId); put("last_run_at", a.lastRunAt)
            put("last_status", a.lastStatus); put("last_detail", a.lastDetail)
        }
    }.toString()

    private fun JsonObject.textOrNull(name: String): String? = if (isNull(name)) null else optString(name)

    fun decode(text: String): TasksState {
        val j = dataObject(text)
        val s = TasksState()
        for (o in j.optArray("projects").objects()) {
            val p = Project(o.getString("id"), o.optString("name"), o.optInt("position"))
            s.projects[p.id] = Row(p, p.position, o.optLong("created_at"))
        }
        for (o in j.optArray("lists").objects()) {
            val l = TaskList(o.getString("id"), o.optString("project_id"), o.optString("name"), o.optInt("position"))
            s.lists[l.id] = Row(l, l.position, o.optLong("created_at"))
        }
        for (o in j.optArray("tasks").objects()) {
            val t = Task(
                id = o.getString("id"), listId = o.optString("list_id"), parentId = o.textOrNull("parent_id"), name = o.optString("name"),
                details = o.optString("details"), dateTarget = o.textOrNull("date_target"), dateDeadline = o.textOrNull("date_deadline"),
                location = o.optString("location"), status = TaskStatus.of(o.optString("status")), position = o.optInt("position"),
                tagIds = o.optArray("tags").strings().toSet(),
                attachments = o.optArray("attachments").objects().map {
                    Attachment(it.getString("id"), AttachmentKind.of(it.optString("kind")), it.optString("uri"), it.optString("label"))
                },
            )
            s.tasks[t.id] = Row(t, t.position, o.optLong("created_at"))
        }
        for (o in j.optArray("tags").objects()) s.tags[o.getString("id")] = Tag(o.getString("id"), o.optString("name"), o.optLong("color"))
        j.optObject("meta")?.let { m -> m.keys.forEach { s.meta[it] = m.optString(it) } }
        for (o in j.optArray("proposals").objects()) {
            val p = Proposal(
                o.getString("id"), ProposalKind.of(o.optString("kind")) ?: ProposalKind.EVENT, o.optString("title"), o.optString("details"),
                o.textOrNull("date_target"), o.textOrNull("date_deadline"), o.optString("location"), o.optString("source_ref"),
                o.optString("source_subject"), o.optDouble("confidence", 0.0), ProposalStatus.of(o.optString("status")), o.optLong("created_at"),
                o.optString("task_id"),
            )
            s.proposals[p.id] = p
        }
        j.optObject("agent")?.let { a ->
            s.agent = AgentConfig(
                enabled = a.optBoolean("enabled"), source = MailSourceKind.of(a.optString("source")), account = a.optString("account"),
                jmapUrl = a.optString("jmap_url"), jmapAuth = JmapAuth.of(a.optString("jmap_auth")), mailboxes = a.optString("mailboxes"),
                frequencyMinutes = a.optInt("frequency_minutes"), agent = a.optString("agent"), model = a.optString("model"),
                extractEvents = a.optBoolean("extract_events"), extractBookings = a.optBoolean("extract_bookings"),
                extractInvoices = a.optBoolean("extract_invoices"), extractDeadlines = a.optBoolean("extract_deadlines"),
                targetListId = a.optString("target_list_id"), lastRunAt = a.optLong("last_run_at"), lastStatus = a.optString("last_status"),
                lastDetail = a.optString("last_detail"),
            )
        }
        return s
    }
}
