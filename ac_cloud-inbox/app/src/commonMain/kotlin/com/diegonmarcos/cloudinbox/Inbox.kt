package com.diegonmarcos.cloudinbox

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.diegonmarcos.fleet.platform.AppPlatform
import com.diegonmarcos.fleet.platform.PickedFile
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.launch

private const val NAME_LENGTH = 120

/** [name] as a plain file name: what follows the last separator, without control characters; "attachment" when nothing is left. */
internal fun baseName(name: String): String {
    val last = name.substringAfterLast('/').substringAfterLast('\\').filterNot { it.isISOControl() }.trim()
    if (last.isEmpty() || last.all { it == '.' }) return "attachment"
    // The end is kept: the extension says what opens it.
    return last.takeLast(NAME_LENGTH)
}

/** The connected accounts and what they hold. Nothing here needs an account: with none, every list is empty and the app is usable. */
class Inbox(
    private val platform: AppPlatform,
    val known: List<Network>,
    private val bytes: Transfer = ::transfer,
    private val push: PushDoor? = null,
    val signIn: SignInDoor? = null,
    private val keys: CryptoDoor? = null,
    val calls: Calls? = null,
    /** For work that must finish whatever happens to the screen that asked for it. */
    private val lasting: CoroutineScope = MainScope(),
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

    private fun account(s: MatrixSession) = Matrix(platform.http, s, keys, platform.kv("matrix.sync"), ::keep).also { it.bytes = bytes }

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
    /** The comparison with another device or person that is going on. */
    var verification by mutableStateOf<Verification?>(null)
        private set
    var signing by mutableStateOf(Signing.UNKNOWN)
        private set
    /** True when the account has secret storage: its recovery key then is not the backup's. */
    var secretStored by mutableStateOf(false)
        private set
    /** How the last setup of cross-signing ended; "" while none has. */
    var setUpSaid by mutableStateOf("")
        private set
    var settingUp by mutableStateOf(false)
        private set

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
        lookForVerification()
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

    /** Not through [run]: a success here must not clear what the sync before it had to say. */
    private suspend fun lookForVerification() {
        try {
            verification = matrix?.trust()?.verification()
        } catch (e: ApiError) {
            problem = e.message.orEmpty()
        }
    }

    /** One turn of a running comparison: what the other side sent, and what it moved on. */
    suspend fun verificationStep() {
        run { matrix?.sync() }
        lookForVerification()
    }

    private suspend fun trusting(block: suspend (MatrixTrust) -> Unit): Boolean = run {
        block(matrix?.trust() ?: throw ApiError(-1, "verification needs the Android app"))
    }

    suspend fun lookAtSigning() {
        trusting {
            secretStored = it.stored()
            signing = it.signing()
        }
    }

    /** A new recovery key to be written down; nothing is on the server until [setUpSigning] is given it. */
    suspend fun newRecoveryKey(): String? {
        var key: String? = null
        trusting { key = it.newKey() }
        return key
    }

    /**
     * Sets up cross-signing, or finishes a setup, under [recoveryKey] (see [MatrixTrust.setUp]). It runs to its end whatever
     * becomes of the screen that asked. The job's value of [setUpSaid] tells how it went; [problem] is "" when it worked.
     */
    fun setUpSigning(recoveryKey: String, replace: Boolean = false): Job {
        settingUp = true
        setUpSaid = ""
        return lasting.launch {
            val ok = try {
                trusting {
                    val left = it.setUp(recoveryKey, matrix?.backupKey(), replace)
                    setUpSaid = "Cross-signing is set up. $left".trim()
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                problem = "Cross-signing was not set up (" + e::class.simpleName + ")."
                false
            }
            if (!ok) setUpSaid = problem
            settingUp = false
            lookAtSigning()
        }
    }

    /** Opens the account with its recovery key: secret storage when it has one, else the key backup alone. What happened, null when refused. */
    suspend fun unlock(key: String): String? {
        var said: String? = null
        trusting {
            said = if (it.stored()) it.unlock(key) else (matrix?.restoreKeys(key) ?: 0).toString() + " room keys restored."
            signing = it.signing()
        }
        return said
    }

    suspend fun verifyOwnDevices() {
        trusting { it.verifyOwnDevices() }
        lookForVerification()
    }

    /** Asks the other person of a direct room to compare emoji. */
    suspend fun verifyPerson(c: Conversation) {
        trusting {
            val user = matrix?.partner(c.id).orEmpty()
            if (user.isEmpty()) throw ApiError(-1, "this room has no single other person to verify")
            it.verifyUser(user, c.id)
        }
        lookForVerification()
    }

    suspend fun verified(c: Conversation): Boolean {
        var yes = false
        trusting { trust -> matrix?.partner(c.id)?.takeIf { it.isNotEmpty() }?.let { yes = trust.verified(it) } }
        return yes
    }

    suspend fun answerVerification(yes: Boolean) {
        val v = verification ?: return
        trusting {
            when {
                !yes -> it.cancel(v)
                v.phase == VerifyPhase.ASKED -> it.accept(v)
                v.phase == VerifyPhase.COMPARE -> it.confirm(v)
            }
        }
        lookForVerification()
    }

    suspend fun dismissVerification() {
        trusting { it.dismiss() }
        verification = null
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

    /** The key of the Matrix key backup: it restores room keys, and is not the account's recovery key once there is secret storage. */
    suspend fun backupKey(): String? {
        var key: String? = null
        run { key = matrix?.backupKey() }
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
        return run {
            if (c.account == "matrix") {
                matrix?.sendFile(c.id, file)
                // Matrix names the file in its event; words typed with it follow as their own message.
                if (text.isNotEmpty()) matrix?.send(c.id, text)
            } else {
                mattermost?.sendFile(c.id, file, text, root)
            }
        }
    }

    /** Hands a downloaded file to the share sheet (the browser: a download). */
    suspend fun download(file: Attachment) {
        run { hand(mattermost?.download(file) ?: return@run) }
    }

    /** [download] for a Matrix attachment, opened first when it was sealed. */
    suspend fun download(file: Attachment, sealed: String) {
        run { hand(matrix?.attachment(file, sealed) ?: return@run) }
    }

    /** The sender chose the name: only its base name reaches this device's files, and a file it cannot write is said. */
    private suspend fun hand(got: PickedFile) {
        val file = PickedFile(baseName(got.name), got.mime, got.bytes)
        val taken = try {
            platform.files.export(file)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            throw ApiError(-1, "${file.name} could not be saved (" + e::class.simpleName + ")")
        }
        if (!taken) throw ApiError(-1, "nothing on this device could take ${file.name}")
    }

    /** The clear bytes of an encrypted picture; null when it cannot be fetched or opened. */
    suspend fun picture(m: Message): ByteArray? = try {
        m.files.firstOrNull()?.let { matrix?.attachment(it, m.sealed)?.bytes }
    } catch (e: ApiError) {
        problem = e.message.orEmpty()
        null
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
