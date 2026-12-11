package com.diegonmarcos.clouddrive.workspace

import android.content.Context
import com.diegonmarcos.clouddrive.Declarations
import com.diegonmarcos.cloudlib.gitsync.GitCredentialStore
import com.diegonmarcos.superapp.repoworkspace.RepoWorkspace
import com.diegonmarcos.superapp.repoworkspace.RepoWorkspace.DoorReply
import com.diegonmarcos.superapp.repoworkspace.RepoWorkspace.KeysHandOver
import java.io.File

/**
 * #2091 P3 THE KEYS Cloud Me hands to Cloud Drive over the door (libs:repo-workspace v4 handKeys). Cloud Me signs the owner in and fetches the
 * private-repo keys; Drive keeps them in libs:git-sync's keystore-backed [GitCredentialStore] under the four ids below and clones every held repository
 * with them. A key is never returned by any verb, never logged and never put in a sentence: every message here names a KIND, never a value.
 * Rules are pure and JVM-tested ([DoorKeysTest]); [Store] is the only part that touches Android.
 */
object DoorKeys {
    /** The repository family Drive holds for the door (ac_cloud-drive/build.json::ui.repo_door.hold; test-drive-repo-door-2091.sh D5 pins them). */
    const val NAME_PREFIX = "cloud-me-"
    const val SKIP_ARCHIVED_PREFIX = "z-archived"

    const val ID_TOKEN = "door:token"
    const val ID_USER = "door:user"
    const val ID_DEPLOY = "door:deploy"
    const val ID_SSH = "door:ssh"

    /** The registry entries Drive holds: the family prefix, not archived, not pending creation. */
    fun held(entries: List<Declarations.RepoSotEntry>, prefix: String = NAME_PREFIX, skipArchived: String = SKIP_ARCHIVED_PREFIX): List<String> =
        entries.filter { it.name.startsWith(prefix) && !it.name.startsWith(skipArchived) && !it.github.startsWith(skipArchived) && !it.pending }.map { it.name }.distinct().sorted()

    /** "" = [name] may be cloned now, else the reason (never a value). */
    fun cloneRefusal(name: String?, held: Collection<String>, cloned: Set<String>, kinds: List<String>): String = when {
        !RepoWorkspace.validName(name) -> "not a repository name"
        name!!.trim() !in held -> "not a repository Cloud Drive holds for the door"
        name.trim() in cloned -> "already cloned"
        kinds.isEmpty() -> "no keys yet: open Cloud Me > Configs > Profile > Connect > Repo keys and hand them over"
        else -> ""
    }

    /** How a clone authenticates, given the kinds held: a forge token over https first, else a key over ssh (the per-repo deploy key before the owner's). */
    enum class Way { HTTPS_TOKEN, SSH_DEPLOY, SSH_OWNER, NONE }
    fun wayOf(kinds: List<String>): Way = when {
        RepoWorkspace.KEY_TOKEN in kinds -> Way.HTTPS_TOKEN
        RepoWorkspace.KEY_DEPLOY in kinds -> Way.SSH_DEPLOY
        RepoWorkspace.KEY_SSH in kinds -> Way.SSH_OWNER
        else -> Way.NONE
    }

    /** The reply of a hand-over: the kinds stored, never a value. */
    fun handReply(kinds: List<String>): DoorReply = DoorReply.ok("stored: " + kinds.joinToString(", "))

    /** Where the keys live: the keystore-backed git credential store; the ssh key is materialised into an app-private file only for the clone. */
    class Store(private val ctx: Context) {
        private val creds = GitCredentialStore(ctx)

        fun kinds(): List<String> = listOfNotNull(
            RepoWorkspace.KEY_TOKEN.takeIf { creds.hasSecret(ID_TOKEN) }, RepoWorkspace.KEY_DEPLOY.takeIf { creds.hasSecret(ID_DEPLOY) }, RepoWorkspace.KEY_SSH.takeIf { creds.hasSecret(ID_SSH) },
        )

        fun put(k: KeysHandOver) {
            // a kind not in this hand-over is left as it was; a kind present replaces the held one
            if (k.token.isNotBlank()) { creds.setSecret(ID_TOKEN, k.token); creds.setSecret(ID_USER, k.user.ifBlank { "x-access-token" }) }
            if (k.deploy.isNotBlank()) creds.setSecret(ID_DEPLOY, k.deploy)
            if (k.ssh.isNotBlank()) creds.setSecret(ID_SSH, k.ssh)
        }

        fun token(): String = creds.secret(ID_TOKEN).orEmpty()
        fun user(): String = creds.secret(ID_USER).orEmpty()

        /** The private-key file for [way] (app-private, owner-only), or null. */
        fun keyFile(way: Way): File? {
            val pem = when (way) { Way.SSH_DEPLOY -> creds.secret(ID_DEPLOY); Way.SSH_OWNER -> creds.secret(ID_SSH); else -> null } ?: return null
            val f = File(File(ctx.filesDir, "door-keys").also { it.mkdirs() }, way.name.lowercase())
            f.writeText(if (pem.endsWith("\n")) pem else pem + "\n")
            f.setReadable(false, false); f.setReadable(true, true); f.setWritable(false, false); f.setWritable(true, true)
            return f
        }
    }
}
