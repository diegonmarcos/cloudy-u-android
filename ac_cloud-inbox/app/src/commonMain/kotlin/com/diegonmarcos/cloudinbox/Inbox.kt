package com.diegonmarcos.cloudinbox

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.diegonmarcos.fleet.platform.AppPlatform

/** The connected accounts and what they hold. Nothing here needs an account: with none, every list is empty and the app is usable. */
class Inbox(
    private val platform: AppPlatform,
    val known: List<Network>,
    private val bytes: Transfer = ::transfer,
    private val push: PushDoor? = null,
    val signIn: SignInDoor? = null,
    private val keys: CryptoDoor? = null,
    val calls: Calls? = null,
) {
    private val store = platform.secure("accounts")

    var matrix: Matrix? = store.getString("matrix.token")?.let {
        fun kept(key: String) = store.getString("matrix.$key").orEmpty()
        account(MatrixSession(kept("server"), kept("user"), it, kept("refresh"), kept("client"), kept("endpoint"), kept("revoke"), kept("device")))
    }
        private set

    init {
        calls?.line = { matrix }
    }

    private fun account(s: MatrixSession) = Matrix(platform.http, s, keys, platform.kv("matrix.sync"), ::keep)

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
        takeSignIn()
        run { matrix?.sync() }
        calls?.take()
        val first = problem
        run { mattermost?.sync() }
        if (first.isNotEmpty()) problem = first
        if (waited.isNotEmpty()) problem = waited
        registerPush()
    }

    private var looked = false
    private var waited = ""

    /** Takes the session Cloud Me signed in: once when the app starts, and on every refresh after a sign-in was asked for. */
    suspend fun takeSignIn() {
        val door = signIn ?: return
        val asked = store.getString("matrix.asked") != null
        if (matrix != null && !asked) return
        if (looked && !asked) return
        looked = true
        waited = ""
        try {
            val session = door.take() ?: return
            store.remove("matrix.asked")
            adopt(session)
        } catch (e: ApiError) {
            // A look nobody asked for stays quiet: there may be no Cloud Me on this phone at all.
            if (asked) waited = e.message.orEmpty()
        }
    }

    /** Opens Cloud Me to sign the fleet account in; no password passes through this app. */
    fun signInMatrix(): Boolean {
        val door = signIn ?: return false
        val why = door.open()
        if (why != null) {
            problem = why
            return false
        }
        store.putString("matrix.asked", "1")
        problem = ""
        return true
    }

    private val pushed = mutableSetOf<String>()

    /** Tells each fleet server where this install listens, once per session; an account elsewhere cannot reach the fleet ntfy. */
    suspend fun registerPush() {
        val door = push ?: return
        fleetMatrix()?.let { m -> once("matrix " + m.session.userId) { m.pusher(door.pushKey, door.gateway, true) } }
        fleetMattermost()?.let { m -> once("mattermost " + m.session.token) { m.registerDevice("$PUSH_PLATFORM:${door.topic}") } }
        // A registration that failed offline keeps the listener: only having no fleet account stops it.
        door.listen(fleetMatrix() != null || fleetMattermost() != null)
    }

    private fun fleetMatrix() = matrix?.takeIf { isFleetServer(it.session.server, MATRIX_SERVER) }
    private fun fleetMattermost() = mattermost?.takeIf { isFleetServer(it.session.server, MATTERMOST_SERVER) }

    private suspend fun once(key: String, register: suspend () -> Unit) {
        if (key in pushed) return
        try {
            register()
            pushed += key
        } catch (e: ApiError) {
            problem = "Push is not registered: ${e.message.orEmpty()}"
        }
    }

    suspend fun connectMatrix(server: String, user: String, password: String): Boolean = run {
        adopt(Matrix.login(platform.http, server, user, password))
    }

    private fun keep(s: MatrixSession) {
        listOf(
            "server" to s.server, "user" to s.userId, "token" to s.token, "refresh" to s.refresh, "client" to s.client,
            "endpoint" to s.tokenEndpoint, "revoke" to s.revokeEndpoint, "device" to s.device,
        ).forEach { store.putString("matrix.${it.first}", it.second) }
    }

    private suspend fun adopt(s: MatrixSession) {
        keep(s)
        // Held before the first sync: a session is handed over once, so a sync that fails must not lose it.
        matrix?.forgetKeys()
        val signed = account(s)
        matrix = signed
        signed.sync()
    }

    suspend fun connectMattermost(server: String, user: String, secret: String): Boolean = run {
        val s = Mattermost.login(platform.http, server, user, secret)
        store.putString("mattermost.server", s.server)
        store.putString("mattermost.user", s.userId)
        store.putString("mattermost.token", s.token)
        mattermost = Mattermost(platform.http, s, bytes).also { it.sync() }
    }

    /** Forgets the account here, after taking its push registration off the server. */
    suspend fun disconnect(account: String) {
        val key = if (account == "matrix") matrix?.session?.userId else mattermost?.session?.token
        if (pushed.remove("$account $key")) {
            run {
                if (account == "matrix") push?.let { matrix?.pusher(it.pushKey, it.gateway, false) } else mattermost?.registerDevice("$PUSH_PLATFORM:")
            }
        }
        if (account == "matrix") {
            matrix?.let { m -> run { matrixRevoke(platform.http, m.session) } }
            matrix?.let { m -> run { m.forgetKeys() } }
            listOf("refresh", "client", "endpoint", "revoke", "device").forEach { store.remove("matrix.$it") }
        }
        store.remove("$account.token")
        if (account == "matrix") matrix = null else mattermost = null
        push?.listen(fleetMatrix() != null || fleetMattermost() != null)
        publish()
    }

    /** The recovery key of the Matrix key backup, to be written down. */
    suspend fun recoveryKey(): String? {
        var key: String? = null
        run { key = matrix?.recoveryKey() }
        return key
    }

    /** Takes the backed-up room keys with their recovery key; null when refused. */
    suspend fun restoreKeys(key: String): Long? {
        var taken: Long? = null
        run { taken = matrix?.restoreKeys(key) }
        return taken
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
