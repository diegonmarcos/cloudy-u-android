package com.diegonmarcos.cloudagenda.data

import com.diegonmarcos.cloudagenda.agent.AgentStore
import com.diegonmarcos.cloudagenda.time.LocalDate

/**
 * #2490 THE seam between the app and where its data lives: SQLite on the phone (TasksRepository), one JSON document elsewhere
 * ([DocumentTasksStore], kept by the browser in IndexedDB). Both behave the same, held by TasksStoreParityTest. Synchronous:
 * the caller decides the thread.
 */
interface TasksStore : AgentStore {
    fun snapshot(): Snapshot

    fun addProject(name: String): Project
    fun renameProject(id: String, name: String)
    fun deleteProject(id: String)
    fun addList(projectId: String, name: String): TaskList
    fun renameList(id: String, name: String)
    fun deleteList(id: String)

    /** A new task (or, with [parentId], a subtask) with just a name. */
    fun addTask(listId: String, name: String, parentId: String? = null): Task

    /** Writes every field of [t], its attachments and its tag links; inserts it when it is new. */
    fun saveTask(t: Task)
    fun setStatus(id: String, status: TaskStatus)
    fun deleteTask(id: String)

    /** Creates the tag, or returns the existing one of that name (unique, case-insensitively). */
    fun addTag(name: String, color: Long): Tag

    /** False when the name is blank or another tag has it. */
    fun renameTag(id: String, name: String): Boolean
    fun recolorTag(id: String, color: Long)
    fun deleteTag(id: String)

    /** The task an earlier calendar import of [uid] made, or null. */
    fun taskForUid(uid: String): Task?
    /**
     * Saves [events] as dated tasks of [listId]. An event whose UID was imported before is changed in place (its list, status and
     * tags kept) with [DuplicateChoice.UPDATE] and left alone with SKIP. One write; returns (added, updated, skipped).
     */
    fun importEvents(events: List<ImportedEvent>, listId: String, choice: DuplicateChoice): Triple<Int, Int, Int>
    fun inboxListId(): String
    fun firstListOf(projectId: String): String

    fun seedIfEmpty(): Boolean
    fun seedSamples(samples: List<SampleProject>, today: LocalDate): List<String>

    fun saveAgentConfig(a: AgentConfig)
    fun proposals(status: ProposalStatus = ProposalStatus.PENDING): List<Proposal>
    fun decideProposal(id: String, approve: Boolean, listId: String?): Task?

    /** The keys of the small flags every store keeps beside the tables. */
    companion object {
        const val SEED_KEY = "seed_project_zero"
        const val SAMPLE_SEED = "seed_sample_"
        const val SAMPLE_FLAG = "sample_project:"
        const val ICAL_KEY = "ical:"
    }
}
