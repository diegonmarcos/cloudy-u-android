package com.diegonmarcos.cloudinbox

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.diegonmarcos.fleet.platform.AppPlatform

/** The connected accounts and what they hold. Nothing here needs an account: with none, every list is empty and the app is usable. */
class Inbox(private val platform: AppPlatform, val known: List<Network>, private val bytes: Transfer = ::transfer) {
    private val store = platform.secure("accounts")

    var matrix: Matrix? = store.getString("matrix.token")?.let {
        Matrix(platform.http, MatrixSession(store.getString("matrix.server").orEmpty(), store.getString("matrix.user").orEmpty(), it))
    }
        private set
    var mattermost: Mattermost? = store.getString("mattermost.token")?.let {
        Mattermost(platform.http, MattermostSession(store.getString("mattermost.server").orEmpty(), store.getString("mattermost.user").orEmpty(), it), bytes)
    }
        private set

    var conversations by mutableStateOf(emptyList<Conversation>())
        private set
    var workspaces by mutableStateOf(emptyList<Workspace>())
        private set
    var spaces by mutableStateOf(emptyList<Workspace>())
        private set
    var problem by mutableStateOf("")

    fun linked(): Set<String> = buildSet {
        if (matrix != null) add("matrix")
        if (mattermost != null) add("mattermost")
        conversations.forEach { add(it.network) }
    }

    private fun publish() {
        conversations = matrix?.conversations(known).orEmpty() + mattermost?.conversations().orEmpty()
        spaces = matrix?.spaces(known).orEmpty()
        workspaces = mattermost?.workspaces().orEmpty() + spaces
    }

    /** Runs [block]; what fails is shown, never swallowed, and the lists are redrawn either way. */
    suspend fun run(block: suspend () -> Unit): Boolean {
        val ok = try {
            block()
            problem = ""
            true
        } catch (e: ApiError) {
            problem = e.message.orEmpty()
            false
        }
        publish()
        return ok
    }

    suspend fun refresh() {
        run { matrix?.sync() }
        val first = problem
        run { mattermost?.sync() }
        if (first.isNotEmpty()) problem = first
    }

    suspend fun connectMatrix(server: String, user: String, password: String): Boolean = run {
        val s = Matrix.login(platform.http, server, user, password)
        store.putString("matrix.server", s.server)
        store.putString("matrix.user", s.userId)
        store.putString("matrix.token", s.token)
        matrix = Matrix(platform.http, s).also { it.sync() }
    }

    suspend fun connectMattermost(server: String, user: String, secret: String): Boolean = run {
        val s = Mattermost.login(platform.http, server, user, secret)
        store.putString("mattermost.server", s.server)
        store.putString("mattermost.user", s.userId)
        store.putString("mattermost.token", s.token)
        mattermost = Mattermost(platform.http, s, bytes).also { it.sync() }
    }

    fun disconnect(account: String) {
        store.remove("$account.token")
        if (account == "matrix") matrix = null else mattermost = null
        publish()
    }

    suspend fun history(c: Conversation): List<Message> =
        if (c.account == "matrix") matrix?.history(c.id).orEmpty() else mattermost?.history(c.id).orEmpty()

    suspend fun send(c: Conversation, text: String, root: String = "") {
        if (c.account == "matrix") matrix?.send(c.id, text) else mattermost?.send(c.id, text, root)
    }

    /** Picks a file and posts it with [text]; false when nothing was picked or the server refused. */
    suspend fun attach(c: Conversation, text: String, root: String = ""): Boolean {
        val file = platform.files.pick() ?: return false
        return run { mattermost?.sendFile(c.id, file, text, root) }
    }

    /** Hands a downloaded file to the share sheet (the browser: a download). */
    suspend fun download(file: Attachment) {
        run {
            val got = mattermost?.download(file) ?: return@run
            if (!platform.files.export(got)) throw ApiError(-1, "nothing on this device could take ${file.name}")
        }
    }

    suspend fun markRead(c: Conversation, last: String) {
        if (c.account == "matrix") matrix?.markRead(c.id, last) else mattermost?.markRead(c.id)
    }

    /** The token that opens this conversation's media. */
    fun token(c: Conversation): String? = if (c.account == "matrix") matrix?.session?.token else mattermost?.session?.token

    fun archived(c: Conversation): Boolean = c.archived || platform.kv("archive").getBoolean(c.id, false)

    suspend fun archive(c: Conversation, on: Boolean) {
        run {
            if (c.account == "matrix") matrix?.archive(c.id, on) else platform.kv("archive").putBoolean(c.id, on)
        }
    }

    /** The conversations as the list draws them: a Mattermost archive is this device's, a Matrix one the room's tag. */
    fun all(): List<Conversation> = conversations.map { it.copy(archived = archived(it), draft = draft(it).isNotEmpty()) }

    fun draft(c: Conversation): String = platform.kv("drafts").getString(c.id).orEmpty()

    fun keepDraft(c: Conversation, text: String) {
        if (text.isEmpty()) platform.kv("drafts").remove(c.id) else platform.kv("drafts").putString(c.id, text)
    }
}
