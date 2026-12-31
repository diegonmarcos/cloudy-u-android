package com.diegonmarcos.cloudinbox

/** One conversation of the unified inbox, whatever account and network it comes from. */
data class Conversation(
    val account: String,
    val id: String,
    val name: String,
    val network: String,
    val preview: String = "",
    val sender: String = "",
    val time: Long = 0,
    val unread: Int = 0,
    val direct: Boolean = false,
    val answered: Boolean = false,
    val archived: Boolean = false,
    /** Text typed and not sent yet. */
    val draft: Boolean = false,
    /** The workspace it belongs to: a Mattermost team id or a Matrix space id; empty = none. */
    val workspace: String = "",
)

data class Message(
    val id: String,
    val sender: String,
    val text: String,
    val time: Long,
    val mine: Boolean,
    val replyTo: String = "",
    /** An authenticated download address of an image; empty = not an image. */
    val image: String = "",
    val file: String = "",
    val reactions: Map<String, Int> = emptyMap(),
    /** The files that can be downloaded, images included. */
    val files: List<Attachment> = emptyList(),
    /** The reactions this account added: tapping one again takes it back. */
    val myReactions: Set<String> = emptySet(),
    /** What opens an encrypted attachment (Matrix's `file` object); empty = it lies in clear. */
    val sealed: String = "",
)

data class Attachment(val id: String, val name: String, val mime: String)

/** The reactions the message menu offers (Mattermost emoji names). */
val REACTIONS = listOf("+1", "-1", "heart", "smile", "tada", "eyes")

/** A workspace or space: a Mattermost team, a Matrix space (a bridged Discord server or Slack workspace is one too). */
data class Workspace(val account: String, val id: String, val name: String, val network: String, val rooms: Int)

/** The entries of the Filters card, in its order; one is selected, [ALL] by default. */
enum class Filter(val label: String) { GROUPS("Groups"), DM("DMs"), UNANSWERED("Unanswered"), DRAFTS("Drafts"), UNREAD("Unread"), ALL("All") }

fun Conversation.matches(f: Filter): Boolean = when (f) {
    Filter.GROUPS -> !direct
    Filter.DM -> direct
    Filter.UNANSWERED -> !answered && preview.isNotEmpty()
    Filter.DRAFTS -> draft
    Filter.UNREAD -> unread > 0
    Filter.ALL -> true
}

/** An entry of the Actions card. [workspace] is the space or folder a "Go to" entry opens. */
data class Action(val tag: String, val label: String, val workspace: String = "", val archive: Boolean = false)

/** Search, Go to each folder and space, Settings. */
fun actions(spaces: List<Workspace>): List<Action> =
    listOf(Action("search", "Search"), Action("goto_inbox", "Go to Inbox"), Action("goto_archive", "Go to Archive", archive = true)) +
        spaces.map { Action("goto_${it.id}", "Go to ${it.name}", it.id) } + Action("settings", "Settings")

/** The list one screen draws: the tab (Inbox or Archive), the chosen filter, the search words, newest first. */
fun inbox(all: List<Conversation>, archive: Boolean, filter: Filter = Filter.ALL, query: String = "", workspace: String = ""): List<Conversation> =
    all.filter { c ->
        c.archived == archive && c.matches(filter) &&
            (query.isBlank() || c.name.contains(query, true) || c.preview.contains(query, true)) &&
            (workspace.isEmpty() || c.workspace == workspace)
    }.sortedByDescending { it.time }
