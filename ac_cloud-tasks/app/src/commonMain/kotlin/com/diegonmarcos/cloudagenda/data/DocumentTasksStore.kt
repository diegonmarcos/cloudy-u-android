package com.diegonmarcos.cloudagenda.data

import com.diegonmarcos.cloudagenda.time.LocalDate
import com.diegonmarcos.cloudagenda.time.nowMillis
import kotlin.uuid.ExperimentalUuidApi
import kotlin.uuid.Uuid

/** Where [DocumentTasksStore] keeps its one JSON document. */
interface TasksDocument {
    fun read(): String?
    fun write(text: String)
}

class MemoryTasksDocument(var text: String? = null) : TasksDocument {
    override fun read(): String? = text
    override fun write(text: String) { this.text = text }
}

/**
 * [TasksStore] held in memory and written whole to [document] after every change: the store of a platform with no SQLite.
 * Ordering, cascades, uniqueness and seeding follow TasksRepository and its schema.
 */
@OptIn(ExperimentalUuidApi::class)
class DocumentTasksStore(
    private val document: TasksDocument,
    private val clock: () -> Long = { nowMillis() },
    private val newId: () -> String = { Uuid.random().toString() },
) : TasksStore {
    private val state: TasksState = document.read()?.let { TasksStateJson.decode(it) } ?: TasksState()

    private fun <T> write(body: TasksState.() -> T): T {
        val out = state.body()
        document.write(TasksStateJson.encode(state))
        return out
    }

    // ── reading ─────────────────────────────────────────────────────────────────────────────────────────

    override fun snapshot(): Snapshot {
        // each list in the ORDER BY of the matching TasksRepository query
        return Snapshot(
            projects = state.projects.values.sortedWith(compareBy<Row<Project>>({ it.position }, { it.created }, { it.value.name }))
                .map { it.value.copy(position = it.position, sample = TasksStore.SAMPLE_FLAG + it.value.id in state.meta) },
            lists = state.lists.values.sortedWith(compareBy<Row<TaskList>>({ it.position }, { it.created }, { it.value.name })).map { it.value },
            tasks = state.tasks.values.sortedWith(compareBy<Row<Task>>({ it.position }, { it.created })).map { it.value },
            tags = state.tags.values.sortedBy { it.name.lowercase() },
        )
    }

    // ── projects and lists ──────────────────────────────────────────────────────────────────────────────

    private fun next(rows: Iterable<Row<*>>): Int = (rows.maxOfOrNull { it.position } ?: -1) + 1

    override fun addProject(name: String): Project = write {
        val p = Project(newId(), name.trim(), next(projects.values))
        projects[p.id] = Row(p, p.position, clock())
        p
    }

    override fun renameProject(id: String, name: String) = write { projects[id]?.let { projects[id] = it.with(it.value.copy(name = name.trim())) }; Unit }

    override fun deleteProject(id: String) = write {
        lists.values.filter { it.value.projectId == id }.map { it.value.id }.forEach { dropList(it) }
        projects.remove(id)
        meta.remove(TasksStore.SAMPLE_FLAG + id)
        Unit
    }

    override fun addList(projectId: String, name: String): TaskList = write {
        require(projectId in projects) { "no project $projectId" }
        val l = TaskList(newId(), projectId, name.trim(), next(lists.values.filter { it.value.projectId == projectId }))
        lists[l.id] = Row(l, l.position, clock())
        l
    }

    override fun renameList(id: String, name: String) = write { lists[id]?.let { lists[id] = it.with(it.value.copy(name = name.trim())) }; Unit }

    override fun deleteList(id: String) = write { dropList(id) }

    private fun TasksState.dropList(id: String) {
        tasks.values.filter { it.value.listId == id }.map { it.value.id }.forEach { dropTask(it) }
        lists.remove(id)
    }

    private fun TasksState.dropTask(id: String) {
        if (tasks.remove(id) == null) return
        tasks.values.filter { it.value.parentId == id }.map { it.value.id }.forEach { dropTask(it) }
    }

    // ── tasks and subtasks ──────────────────────────────────────────────────────────────────────────────

    override fun addTask(listId: String, name: String, parentId: String?): Task = write {
        val siblings = tasks.values.filter { if (parentId == null) it.value.listId == listId else it.value.parentId == parentId }
        val t = Task(id = newId(), listId = listId, parentId = parentId, name = name.trim(), position = next(siblings))
        put(t)
        t
    }

    private fun TasksState.put(t: Task) {
        require(t.listId in lists) { "no list ${t.listId}" }
        require(t.parentId == null || t.parentId in tasks) { "no task ${t.parentId}" }
        require(t.tagIds.all { it in tags }) { "no such tag on ${t.id}" }
        tasks[t.id] = Row(t, t.position, tasks[t.id]?.created ?: clock())
    }

    override fun saveTask(t: Task) = write { put(t) }

    override fun setStatus(id: String, status: TaskStatus) = write { tasks[id]?.let { tasks[id] = it.with(it.value.copy(status = status)) }; Unit }

    override fun deleteTask(id: String) = write { dropTask(id) }

    // ── tags ────────────────────────────────────────────────────────────────────────────────────────────

    override fun addTag(name: String, color: Long): Tag {
        val n = name.trim()
        state.tags.values.firstOrNull { it.name.equals(n, ignoreCase = true) }?.let { return it }
        return write { Tag(newId(), n, color).also { tags[it.id] = it } }
    }

    override fun renameTag(id: String, name: String): Boolean {
        val n = name.trim()
        if (n.isEmpty() || state.tags.values.any { it.id != id && it.name.equals(n, ignoreCase = true) }) return false
        write { tags[id]?.let { tags[id] = it.copy(name = n) } }
        return true
    }

    override fun recolorTag(id: String, color: Long) = write { tags[id]?.let { tags[id] = it.copy(color = color) }; Unit }

    override fun deleteTag(id: String) = write {
        tags.remove(id)
        tasks.values.filter { id in it.value.tagIds }.forEach { tasks[it.value.id] = it.with(it.value.copy(tagIds = it.value.tagIds - id)) }
    }

    // ── calendar import ─────────────────────────────────────────────────────────────────────────────────

    override fun taskForUid(uid: String): Task? = if (uid.isBlank()) null else state.meta[TasksStore.ICAL_KEY + uid]?.let { state.tasks[it]?.value }

    override fun importEvents(events: List<ImportedEvent>, listId: String, choice: DuplicateChoice): Triple<Int, Int, Int> = write {
        var added = 0
        var updated = 0
        var skipped = 0
        for (e in events) {
            val old = taskForUid(e.uid)
            if (old != null && choice == DuplicateChoice.SKIP) {
                skipped++
                continue
            }
            val t = e.toTask(old?.id ?: newId(), old?.listId ?: listId, old)
            put(t)
            if (e.uid.isNotBlank()) meta[TasksStore.ICAL_KEY + e.uid] = t.id
            if (old != null) updated++ else added++
        }
        Triple(added, updated, skipped)
    }

    override fun inboxListId(): String {
        val s = snapshot()
        val project = s.projects.firstOrNull { it.name.equals("Inbox", ignoreCase = true) } ?: addProject("Inbox")
        return s.listsOf(project.id).firstOrNull()?.id ?: addList(project.id, "Inbox").id
    }

    override fun firstListOf(projectId: String): String = snapshot().listsOf(projectId).firstOrNull()?.id ?: addList(projectId, "Events").id

    // ── first-run seed ──────────────────────────────────────────────────────────────────────────────────

    override fun seedIfEmpty(): Boolean {
        val marked = TasksStore.SEED_KEY in state.meta
        if (state.projects.isNotEmpty() || marked) {
            if (!marked) write { meta[TasksStore.SEED_KEY] = "existing" }
            return false
        }
        val project = addProject("Project Zero")
        for (step in 0..1) {
            val list = addList(project.id, "Step $step")
            for (n in 1..3) {
                val task = addTask(list.id, "Step $step - Task $n")
                for (s in 1..2) addTask(list.id, "Step $step - Task $n - Subtask $s", parentId = task.id)
            }
        }
        write { meta[TasksStore.SEED_KEY] = "seeded" }
        return true
    }

    override fun seedSamples(samples: List<SampleProject>, today: LocalDate): List<String> {
        val seeded = ArrayList<String>()
        for (s in samples) {
            val marker = TasksStore.SAMPLE_SEED + s.id
            if (marker in state.meta) continue
            val project = addProject(s.name)
            val first = SampleProjects.firstDay(s, today)
            for (l in s.lists) {
                val list = addList(project.id, l.name)
                l.tasks.forEachIndexed { i, t ->
                    val start = first.plusDays(t.start.toLong())
                    saveTask(
                        Task(
                            id = newId(), listId = list.id, name = t.name, details = t.details, dateTarget = start.toString(),
                            dateDeadline = start.plusDays((t.days.coerceAtLeast(1) - 1).toLong()).toString(), location = t.location, status = t.status, position = i,
                        ),
                    )
                }
            }
            write { meta[marker] = "1"; meta[TasksStore.SAMPLE_FLAG + project.id] = "1" }
            seeded += s.name
        }
        return seeded
    }

    // ── the mail agent ──────────────────────────────────────────────────────────────────────────────────

    override fun agentConfig(): AgentConfig = state.agent

    /** Saves the declaration, trimmed as SQLite's writer trims it; the last-run fields are the worker's and are left alone. */
    override fun saveAgentConfig(a: AgentConfig) = write {
        agent = a.copy(
            account = a.account.trim(), jmapUrl = a.jmapUrl.trim(), mailboxes = a.mailboxes.trim(), model = a.model.trim(),
            lastRunAt = agent.lastRunAt, lastStatus = agent.lastStatus, lastDetail = agent.lastDetail,
        )
    }

    override fun recordAgentRun(at: Long, status: String, detail: String) = write { agent = agent.copy(lastRunAt = at, lastStatus = status, lastDetail = detail) }

    override fun addProposals(drafts: List<ProposalDraft>): Int = write {
        var added = 0
        for (d in drafts) {
            if (proposals.values.any { it.sourceRef == d.sourceRef && it.title == d.title }) continue
            val id = newId()
            proposals[id] = Proposal(
                id, d.kind, d.title, d.details, d.dateTarget, d.dateDeadline, d.location, d.sourceRef, d.sourceSubject, d.confidence,
                ProposalStatus.PENDING, clock(), "",
            )
            added++
        }
        added
    }

    override fun proposals(status: ProposalStatus): List<Proposal> =
        state.proposals.values.filter { it.status == status }.sortedWith(compareByDescending<Proposal> { it.createdAt }.thenBy { it.title })

    override fun decideProposal(id: String, approve: Boolean, listId: String?): Task? {
        val p = state.proposals[id]?.takeIf { it.status == ProposalStatus.PENDING } ?: return null
        var created: Task? = null
        if (approve) {
            val list = listId ?: return null
            val base = addTask(list, p.title)
            val attachments = if (p.sourceRef.startsWith("mail:")) listOf(Attachment(newId(), AttachmentKind.MAIL, p.sourceRef, p.sourceSubject)) else emptyList()
            created = base.copy(details = p.details, dateTarget = p.dateTarget, dateDeadline = p.dateDeadline, location = p.location, attachments = attachments)
            saveTask(created)
        }
        write { proposals[id] = p.copy(status = if (approve) ProposalStatus.APPROVED else ProposalStatus.REJECTED, taskId = created?.id ?: "") }
        return created
    }
}
