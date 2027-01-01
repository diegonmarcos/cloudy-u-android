package com.diegonmarcos.superapp.profile

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import com.diegonmarcos.superapp.settings.AccountVault
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.time.Instant

/**
 * #2080 WHERE the vault is read from, as one explicit choice: [GIT_CLONE] (a forge's contents API with a token, or a shallow SSH
 * clone, both unchanged) or [DRIVE_MOUNT] (a folder that holds the repos, picked once with the system folder picker, so it works for
 * a Cloud Drive folder and for an external drive mounted through Cloud Drive; a tree grant covers exactly that folder and Cloud
 * Account asks for no storage permission). The declaration is build.json::ui.account.vault.sources; nothing here names a path.
 *
 * Every read records WHAT it read from ([SourceHead]: kind, remote or path, commit, commit time, read time) under Connections
 * `fetch.last`, so the Active source card shows the source that really returned the bytes, never the one merely selected.
 * A secret never appears in a [SourceHead]: a remote is `forge:owner/repo@branch`, a path is a folder name.
 */
object VaultSource {
    const val GIT_CLONE = "git_clone"
    const val DRIVE_MOUNT = "drive_mount"
    /** #2153 an external drive (a USB pendrive on OTG, an SD card) holding the repos: the same folder-read path as [DRIVE_MOUNT], its own pick and its own state. */
    const val EXTERNAL_DRIVE = "external_drive"
    const val K_TREE_EXT = "vault.ext.tree"
    const val K_PATH_EXT = "vault.ext.path"
    private fun treeKey(kind: String) = if (kind == EXTERNAL_DRIVE) K_TREE_EXT else K_TREE
    private fun pathKey(kind: String) = if (kind == EXTERNAL_DRIVE) K_PATH_EXT else K_PATH
    /** True for the sources that read a picked folder instead of a forge. */
    fun isFolder(kind: String) = kind == DRIVE_MOUNT || kind == EXTERNAL_DRIVE
    const val K_KIND = "vault.source"
    const val K_TREE = "vault.drive.tree"
    const val K_PATH = "vault.drive.path"

    /** One declared source (ui.account.vault.sources[]). */
    data class Decl(val kind: String, val label: String, val repoDir: String, val hint: String)

    fun declared(account: JSONObject): List<Decl> {
        val a = account.optJSONObject("vault")?.optJSONArray("sources") ?: JSONArray()
        return (0 until a.length()).mapNotNull { a.optJSONObject(it) }.map {
            Decl(it.optString("kind"), it.optString("label").ifBlank { it.optString("kind") }, it.optString("repo_dir"), it.optString("hint"))
        }
    }

    /** What a read came from. [commit] and [commitTime] are "" when the source cannot say. */
    data class SourceHead(val kind: String, val where: String, val commit: String, val commitTime: String, val readAt: String, val owner: String = "") {
        fun json(): JSONObject = JSONObject().put("source", kind).put("where", where).put("commit", commit).put("commit_time", commitTime)
            .also { if (owner.isNotBlank()) it.put("owner", owner) }
    }

    sealed class Read {
        data class Ok(val bytes: ByteArray, val head: SourceHead) : Read()
        data class Fail(val why: String) : Read()
    }

    // ── a folder tree: a java.io.File one (tests, a mountpoint path) or a SAF one (the picked folder) ───────────

    interface Tree {
        val name: String
        fun child(name: String): Tree?
        fun isDir(): Boolean
        fun read(): ByteArray?
        fun modified(): Long
        /** #2153 false when the folder cannot be listed any more (a drive that was unplugged, a revoked grant); a stale grant is not a readable folder. */
        fun reachable(): Boolean = true
        /** #2153 the folders directly inside this one (a repo scan lists them); empty when the tree cannot list. */
        fun children(): List<Tree> = emptyList()
    }

    class FileTree(private val f: File) : Tree {
        override val name: String get() = f.name
        override fun child(name: String): Tree? = File(f, name).takeIf { it.exists() }?.let { FileTree(it) }
        override fun isDir() = f.isDirectory
        override fun read(): ByteArray? = runCatching { f.takeIf { it.isFile }?.readBytes() }.getOrNull()
        override fun modified() = f.lastModified()
        override fun reachable(): Boolean = runCatching { f.isDirectory && f.canRead() && f.listFiles() != null }.getOrDefault(false)
        override fun children(): List<Tree> = runCatching { f.listFiles()?.filter { it.isDirectory }?.sortedBy { it.name }?.map { FileTree(it) } }.getOrNull().orEmpty()
    }

    /** A document under a persisted tree grant. Reads go through the content resolver; nothing is copied. */
    class SafTree(private val ctx: Context, private val tree: Uri, private val docId: String, override val name: String,
                  private val dir: Boolean, private val mtime: Long) : Tree {
        override fun child(name: String): Tree? = runCatching {
            val kids = DocumentsContract.buildChildDocumentsUriUsingTree(tree, docId)
            ctx.contentResolver.query(kids, arrayOf(DocumentsContract.Document.COLUMN_DOCUMENT_ID, DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                DocumentsContract.Document.COLUMN_MIME_TYPE, DocumentsContract.Document.COLUMN_LAST_MODIFIED), null, null, null)?.use { c ->
                while (c.moveToNext()) if (c.getString(1) == name)
                    return@runCatching SafTree(ctx, tree, c.getString(0), name, c.getString(2) == DocumentsContract.Document.MIME_TYPE_DIR, c.getLong(3))
            }
            null
        }.getOrNull()
        override fun isDir() = dir
        override fun reachable(): Boolean = runCatching {
            val kids = DocumentsContract.buildChildDocumentsUriUsingTree(tree, docId)
            ctx.contentResolver.query(kids, arrayOf(DocumentsContract.Document.COLUMN_DOCUMENT_ID), null, null, null)?.use { true } ?: false
        }.getOrDefault(false)
        override fun children(): List<Tree> = runCatching {
            val out = ArrayList<Tree>()
            val kids = DocumentsContract.buildChildDocumentsUriUsingTree(tree, docId)
            ctx.contentResolver.query(kids, arrayOf(DocumentsContract.Document.COLUMN_DOCUMENT_ID, DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                DocumentsContract.Document.COLUMN_MIME_TYPE, DocumentsContract.Document.COLUMN_LAST_MODIFIED), null, null, null)?.use { c ->
                while (c.moveToNext()) if (c.getString(2) == DocumentsContract.Document.MIME_TYPE_DIR)
                    out += SafTree(ctx, tree, c.getString(0), c.getString(1), true, c.getLong(3))
            }
            out.sortedBy { it.name }
        }.getOrDefault(emptyList())
        override fun read(): ByteArray? = runCatching {
            ctx.contentResolver.openInputStream(DocumentsContract.buildDocumentUriUsingTree(tree, docId))?.use { it.readBytes() }
        }.getOrNull()
        override fun modified() = mtime

        companion object {
            fun root(ctx: Context, tree: Uri): SafTree {
                val id = DocumentsContract.getTreeDocumentId(tree)
                return SafTree(ctx, tree, id, id.substringAfterLast(':').substringAfterLast('/').ifBlank { id }, true, 0L)
            }
        }
    }

    private fun walk(root: Tree, path: String): Tree? = path.split('/').filter { it.isNotEmpty() }.fold(root as Tree?) { t, seg -> t?.child(seg) }

    /** The repo folder inside what was picked: `<picked>/<repoDir>`, or the picked folder itself when it IS the repo. */
    fun repoRoot(picked: Tree, repoDir: String): Tree? =
        picked.child(repoDir)?.takeIf { it.isDir() } ?: picked.takeIf { it.name == repoDir || (it.child(".git") != null && (it.child("Secrets") ?: it.child("Shared")) != null) }

    /** The commit a repo folder is at, from its own `.git` (no git binary): HEAD, then the loose ref, then packed-refs. */
    fun commitOf(repo: Tree): String {
        val git = repo.child(".git") ?: return ""
        val head = git.child("HEAD")?.read()?.let { String(it).trim() } ?: return ""
        if (!head.startsWith("ref:")) return head.take(40)
        val ref = head.removePrefix("ref:").trim()
        walk(git, ref)?.read()?.let { String(it).trim() }?.takeIf { it.length >= 40 }?.let { return it.take(40) }
        val packed = git.child("packed-refs")?.read()?.let { String(it) } ?: return ""
        return packed.lineSequence().map { it.trim() }.firstOrNull { it.endsWith(" $ref") }?.substringBefore(' ').orEmpty()
    }

    /** The newest time the folder says it was synced: FETCH_HEAD, else HEAD (a clone or a pull wrote it). ISO-8601, "" when unknown. */
    fun syncedAt(repo: Tree): String {
        val git = repo.child(".git") ?: return ""
        val ms = maxOf(git.child("FETCH_HEAD")?.modified() ?: 0L, git.child("HEAD")?.modified() ?: 0L)
        return if (ms > 0) Instant.ofEpochMilli(ms).toString() else ""
    }

    /** #2153 the owner of a repo folder's `origin` remote (else its first remote), read from its own `.git/config`: a name only, never the credentials a URL may carry. "" when unknown. */
    fun ownerOf(repo: Tree): String = remoteOwner(repo.child(".git")?.child("config")?.read()?.let { String(it) }.orEmpty())

    /** Pure: the owner part of the remote URL a git config names (`origin` first). Handles https (with or without user info), ssh:// and scp-style `git@host:owner/repo.git`. */
    fun remoteOwner(config: String): String {
        var remote = ""
        val urls = LinkedHashMap<String, String>()
        for (raw in config.lineSequence()) {
            val l = raw.trim()
            if (l.startsWith("[")) { remote = Regex("""\[remote\s+"([^"]+)"\]""").matchEntire(l)?.groupValues?.get(1).orEmpty(); continue }
            if (remote.isNotEmpty() && l.startsWith("url") && '=' in l) urls.putIfAbsent(remote, l.substringAfter('=').trim())
        }
        return ownerFromUrl(urls["origin"] ?: urls.values.firstOrNull().orEmpty())
    }

    fun ownerFromUrl(url: String): String {
        if (url.isBlank()) return ""
        val path = if ("://" in url) url.substringAfter("://").substringAfter('/', "") else url.substringAfter(':', "")
        val parts = path.removeSuffix("/").removeSuffix(".git").split('/').filter { it.isNotBlank() }
        return if (parts.size >= 2) parts[parts.size - 2] else ""
    }

    /** #2153 one repo the scan of the picked folder found: its folder name, the commit its own .git is at and when it was last synced (both "" when unknown). */
    data class RepoFound(val name: String, val commit: String, val syncedAt: String)

    /** #2153 the repos in the picked folder: its sub-folders that hold a `.git`, or the picked folder itself when it IS a repo. Reads folder entries only, no file content but `.git/HEAD`. */
    fun scan(picked: Tree): List<RepoFound> {
        val inside = picked.children().filter { it.child(".git") != null }
        val repos = if (inside.isEmpty() && picked.child(".git") != null) listOf(picked) else inside
        return repos.map { RepoFound(it.name, commitOf(it), syncedAt(it)) }.sortedBy { it.name }
    }

    /** Read [path] from the picked folder. [label] names the folder in the SourceHead (a name, never a secret). */
    fun readFrom(picked: Tree, decl: Decl, path: String, label: String, now: String): Read {
        val repo = repoRoot(picked, decl.repoDir) ?: return Read.Fail("the picked folder has no ${decl.repoDir} folder in it (pick the folder that holds the repos, or the repo itself)")
        val bytes = (walk(repo, path) ?: ForgeClient.renamed(path)?.let { walk(repo, it) })?.read() ?: return Read.Fail("${decl.repoDir} has no readable file at $path")
        return Read.Ok(bytes, SourceHead(decl.kind, "$label/${decl.repoDir}", commitOf(repo), syncedAt(repo), now, ownerOf(repo)))
    }

    /** The source the owner chose; git_clone until one is picked. */
    fun selected(ctx: Context): String =
        (AccountVault(ctx).connection(K_KIND) as? String)?.takeIf { it == GIT_CLONE || isFolder(it) } ?: GIT_CLONE

    fun select(ctx: Context, kind: String) { AccountVault(ctx).putConnection(K_KIND, kind) }

    /** The picked folder as a tree, or null: a SAF tree grant, else a mountpoint path. */
    fun picked(ctx: Context, kind: String = DRIVE_MOUNT): Pair<Tree, String>? {
        val v = AccountVault(ctx)
        (v.connection(treeKey(kind)) as? String)?.takeIf { it.isNotBlank() }?.let { s ->
            val uri = Uri.parse(s)
            if (ctx.contentResolver.persistedUriPermissions.any { it.uri == uri && it.isReadPermission }) {
                val root = SafTree.root(ctx, uri)
                return root to root.name
            }
        }
        (v.connection(pathKey(kind)) as? String)?.takeIf { it.isNotBlank() }?.let { p -> return FileTree(File(p)) to File(p).name }
        return null
    }

    fun pickTree(ctx: Context, uri: Uri, kind: String = DRIVE_MOUNT) {
        runCatching { ctx.contentResolver.takePersistableUriPermission(uri, android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION) }
        val v = AccountVault(ctx)
        v.putConnection(treeKey(kind), uri.toString())
        v.putConnection(pathKey(kind), "")
    }

    fun pickPath(ctx: Context, path: String, kind: String = DRIVE_MOUNT) {
        val v = AccountVault(ctx)
        v.putConnection(pathKey(kind), path)
        v.putConnection(treeKey(kind), "")
    }

    /** Read [path] through the picked folder; Fail names the missing step. */
    fun read(ctx: Context, decl: Decl, path: String, now: String): Read {
        val (tree, label) = picked(ctx, decl.kind) ?: return Read.Fail("no folder picked yet (Vault source > Pick folder)")
        if (!tree.reachable()) return Read.Fail("the drive is not connected: the picked folder cannot be read (plug the drive in, or pick the folder again)")
        return readFrom(tree, decl, path, label, now)
    }

    // ── the selector: every declared option is always listed; an unavailable one says why ───────────

    enum class DriveState { NO_FOLDER, NOT_CONNECTED, NO_REPO, READABLE }

    data class Option(val kind: String, val label: String, val available: Boolean, val note: String, val selected: Boolean)

    /** Pure: the selector's rows from the declaration and the facts. */
    fun options(decls: List<Decl>, selected: String, forgeDeclared: Boolean, tokenFiled: Boolean, drive: DriveState, externalState: DriveState = DriveState.NO_FOLDER): List<Option> =
        decls.map { d ->
            when (d.kind) {
                GIT_CLONE -> Option(d.kind, d.label, forgeDeclared,
                    when { !forgeDeclared -> "unavailable: no forge with a vault repo is declared (ui.account.forges)"
                           tokenFiled -> "a token is filed; reads the vault repo through the forge"
                           else -> "no token filed yet: use a way below (gh WebAuth, PAT, SSH key)" }, selected == d.kind)
                DRIVE_MOUNT, EXTERNAL_DRIVE -> Option(d.kind, d.label, (if (d.kind == EXTERNAL_DRIVE) externalState else drive) == DriveState.READABLE,
                    when (if (d.kind == EXTERNAL_DRIVE) externalState else drive) { DriveState.NO_FOLDER -> "unavailable: no folder picked yet; ${d.hint}"
                                   DriveState.NOT_CONNECTED -> "unavailable: drive not connected (the picked folder cannot be read)"
                                   DriveState.NO_REPO -> "unavailable: the picked folder has no ${d.repoDir} folder in it, or its grant is gone"
                                   DriveState.READABLE -> "the picked folder holds ${d.repoDir}" }, selected == d.kind)
                else -> Option(d.kind, d.label, false, "unavailable: this build has no reader for '${d.kind}'", selected == d.kind)
            }
        }

    fun driveState(ctx: Context, decl: Decl?): DriveState {
        val kind = decl?.kind ?: DRIVE_MOUNT
        val (tree, _) = picked(ctx, kind) ?: return DriveState.NO_FOLDER
        if (!tree.reachable()) return DriveState.NOT_CONNECTED
        return if (decl != null && repoRoot(tree, decl.repoDir) != null) DriveState.READABLE else DriveState.NO_REPO
    }

    /** Mountpoints Cloud Account already holds (rclone / sshfs mounts) that resolve to a readable folder: offered as named choices. */
    fun mountChoices(ctx: Context): List<Pair<String, String>> = runCatching {
        DriveCredentialStore(AccountVault(ctx)).mounts().filter { it.mountpoint.isNotBlank() && File(it.mountpoint).isDirectory && File(it.mountpoint).canRead() }
            .map { it.name to it.mountpoint }
    }.getOrDefault(emptyList())

    // ── the Active source card ───────────────────────────────────────────────

    data class Active(val kindLabel: String, val where: String, val commit: String, val commitTime: String, val readAt: String, val ok: Boolean)

    /** Pure: the card from `fetch.last` (null = nothing read yet). The kind is the recorded one: the source that returned the bytes. */
    fun active(last: JSONObject?, decls: List<Decl>): Active? {
        last ?: return null
        val kind = last.optString("source")
        val label = decls.firstOrNull { it.kind == kind }?.label
            ?: if (kind == ConnectWays.FILE_SOURCE) "Imported file" else kind.ifBlank { "unknown (read before this build recorded it)" }
        return Active(label, last.optString("where").ifBlank { "—" }, last.optString("commit").take(10).ifBlank { "—" },
            last.optString("commit_time").ifBlank { "—" }, last.optString("at").ifBlank { "—" }, last.optBoolean("ok", false))
    }
}
