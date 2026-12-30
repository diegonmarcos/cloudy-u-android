package com.diegonmarcos.cloudagenda

import com.diegonmarcos.cloudagenda.data.AgentConfig
import com.diegonmarcos.cloudagenda.data.Attachment
import com.diegonmarcos.cloudagenda.data.AttachmentKind
import com.diegonmarcos.cloudagenda.data.DocumentTasksStore
import com.diegonmarcos.cloudagenda.data.DuplicateChoice
import com.diegonmarcos.cloudagenda.data.Ics
import com.diegonmarcos.cloudagenda.data.JmapAuth
import com.diegonmarcos.cloudagenda.data.MailSourceKind
import com.diegonmarcos.cloudagenda.data.MemoryTasksDocument
import com.diegonmarcos.cloudagenda.data.ProposalDraft
import com.diegonmarcos.cloudagenda.data.ProposalKind
import com.diegonmarcos.cloudagenda.data.ProposalStatus
import com.diegonmarcos.cloudagenda.data.SampleProjects
import com.diegonmarcos.cloudagenda.data.TaskStatus
import com.diegonmarcos.cloudagenda.data.TasksDb
import com.diegonmarcos.cloudagenda.data.TasksRepository
import com.diegonmarcos.cloudagenda.data.TasksStore
import com.diegonmarcos.cloudagenda.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import java.io.File

/** #2490 the SQLite store and the document store, driven by one script, hold the same data after every step. */
@RunWith(RobolectricTestRunner::class)
class TasksStoreParityTest {
    private var sqlTick = 0L
    private var docTick = 0L
    private var docId = 0
    private val sql: TasksStore = TasksRepository(TasksDb(RuntimeEnvironment.getApplication(), null)) { ++sqlTick }
    private val document = MemoryTasksDocument()
    private fun open() = DocumentTasksStore(document, { ++docTick }, { "id${++docId}" })
    private val doc: TasksStore = open()

    /**
     * Everything a store holds, with each store's own ids replaced by the order they are first seen in. Creation times are compared
     * as the order of the rows, not as numbers: the two stores read their clock a different number of times.
     */
    private fun dump(s: TasksStore): String {
        val snap = s.snapshot()
        val names = HashMap<String, String>()
        fun n(id: String?) = if (id.isNullOrEmpty()) "-" else names.getOrPut(id) { "#${names.size}" }
        return buildString {
            snap.projects.forEach { appendLine("P ${n(it.id)} ${it.name} ${it.position} ${it.sample}") }
            snap.lists.forEach { appendLine("L ${n(it.id)} ${n(it.projectId)} ${it.name} ${it.position}") }
            snap.tags.forEach { appendLine("G ${n(it.id)} ${it.name} ${it.color}") }
            snap.tasks.forEach { t ->
                appendLine(
                    "T ${n(t.id)} ${n(t.listId)} ${n(t.parentId)} ${t.name}|${t.details}|${t.dateTarget}|${t.dateDeadline}|${t.location}|${t.status}|${t.position}|" +
                        t.tagIds.map { n(it) }.sorted() + "|" + t.attachments.map { "${it.kind} ${it.uri} ${it.label}" },
                )
            }
            ProposalStatus.entries.forEach { st -> s.proposals(st).forEach { p -> appendLine("R ${p.copy(id = n(p.id), taskId = n(p.taskId), createdAt = 0)}") } }
            appendLine(s.agentConfig())
        }
    }

    private fun step(what: String, action: (TasksStore) -> Any?) {
        val a = action(sql)
        val b = action(doc)
        if (a is Boolean || a is Int || a is List<*>) assertEquals(what, a, b)
        assertEquals(what, dump(sql), dump(doc))
    }

    private fun TasksStore.project(name: String) = snapshot().projects.first { it.name == name }.id

    private fun TasksStore.list(name: String) = snapshot().lists.first { it.name == name }.id

    private fun TasksStore.task(name: String) = snapshot().tasks.first { it.name == name }

    private fun TasksStore.tag(name: String) = snapshot().tags.first { it.name == name }.id

    @Test fun `both stores hold the same data through every operation`() {
        val samples = SampleProjects.parse(File("src/main/assets/projects.json").readText())
        val today = LocalDate.of(2026, 11, 4)
        step("seed") { it.seedIfEmpty() }
        step("seed twice") { it.seedIfEmpty() }
        step("samples") { it.seedSamples(samples, today) }
        step("samples twice") { it.seedSamples(samples, today) }
        step("add project") { it.addProject("  Work  ") }
        step("rename project") { it.renameProject(it.project("Work"), " Job ") }
        step("add list") { it.addList(it.project("Job"), "Todo") }
        step("rename list") { it.renameList(it.list("Todo"), "Next") }
        step("add task") { it.addTask(it.list("Next"), "Report") }
        step("add subtask") { it.addTask(it.list("Next"), "Draft", it.task("Report").id) }
        step("after a subtask") { it.addTask(it.list("Next"), "Send") }
        step("tag") { it.addTag("Urgent", 0xFFFF0000L) }
        step("same tag, other case") { it.addTag("urgent", 1L) }
        step("second tag") { it.addTag("Home", 2L) }
        step("rename onto another") { it.renameTag(it.tag("Home"), "URGENT") }
        step("rename blank") { it.renameTag(it.tag("Home"), " ") }
        step("rename") { it.renameTag(it.tag("Home"), "house") }
        step("recolor") { it.recolorTag(it.tag("house"), 3L) }
        step("save every field") {
            it.saveTask(
                it.task("Report").copy(
                    details = "long\ntext", dateTarget = "2026-11-05", dateDeadline = "2026-11-09", location = "Desk", status = TaskStatus.WAITING,
                    tagIds = setOf(it.tag("Urgent"), it.tag("house")),
                    attachments = listOf(Attachment("a1", AttachmentKind.MAIL, "mail:a/1", "Mail"), Attachment("a2", AttachmentKind.FILE, "content://x", "")),
                ),
            )
        }
        step("status") { it.setStatus(it.task("Draft").id, TaskStatus.COMPLETED) }
        step("delete tag") { it.deleteTag(it.tag("Urgent")) }
        step("agent config") {
            it.saveAgentConfig(
                AgentConfig(
                    enabled = true, source = MailSourceKind.JMAP, account = " me ", jmapUrl = " u ", jmapAuth = JmapAuth.BEARER, mailboxes = "a,b",
                    frequencyMinutes = 60, agent = "hermes", model = " m ", extractEvents = false, targetListId = "t", lastStatus = "ignored",
                ),
            )
        }
        step("agent run") { it.recordAgentRun(77L, "ok", "two") }
        val draft = ProposalDraft(ProposalKind.INVOICE, "Pay", "d", null, "2026-11-10", "x", "mail:a/2", "Bill", 0.5)
        step("proposals") { it.addProposals(listOf(draft, draft, draft.copy(title = "Book", kind = ProposalKind.BOOKING))) }
        step("known proposal") { it.addProposals(listOf(draft)) }
        step("reject") { s -> s.decideProposal(s.proposals().first { it.title == "Book" }.id, false, null) }
        step("approve") { s -> s.decideProposal(s.proposals().first { it.title == "Pay" }.id, true, s.list("Next")) }
        step("inbox") { it.inboxListId(); 0 }
        val events = Ics.parse(
            "BEGIN:VEVENT\nUID:u1\nSUMMARY:Trip\nDTSTART;VALUE=DATE:20261224\nDTEND;VALUE=DATE:20261227\nEND:VEVENT\n" +
                "BEGIN:VEVENT\nSUMMARY:Call\nDTSTART:20261201T090000\nDURATION:PT30M\nLOCATION:Desk\nEND:VEVENT",
        )
        step("import") { it.importEvents(events, it.inboxListId(), DuplicateChoice.UPDATE).toList() }
        step("import again, update") { it.importEvents(events.map { e -> e.copy(title = e.title + " 2") }, it.inboxListId(), DuplicateChoice.UPDATE).toList() }
        step("import again, skip") { it.importEvents(events, it.inboxListId(), DuplicateChoice.SKIP).toList() }
        step("first list of an empty project") { it.addProject("Empty"); it.firstListOf(it.project("Empty")); 0 }
        step("delete task with subtasks") { it.deleteTask(it.task("Report").id) }
        step("delete list") { it.deleteList(it.list("Next")) }
        step("delete a sample project") { s -> s.deleteProject(s.snapshot().projects.first { it.sample }.id) }
        step("a deleted sample stays deleted") { it.seedSamples(samples, today) }

        // what was written reads back the same
        assertEquals(dump(doc), dump(open()))
        assertTrue(doc.snapshot().tasks.isNotEmpty())
    }
}
