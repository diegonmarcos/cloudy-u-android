package com.diegonmarcos.superapp.profile

import android.app.Application
import com.diegonmarcos.superapp.profile.ForgeClient.Auth
import com.diegonmarcos.superapp.profile.ForgeClient.Forge
import com.diegonmarcos.superapp.profile.ForgeClient.Result
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * #2080 R1b: the vault source selector and the Active source card. The declaration is ui.account.vault.sources; the selector lists
 * EVERY declared option and says why one is unavailable; a read from a picked folder records the commit read from the folder's own
 * `.git`; the card shows the recorded source (the one that returned the bytes), never the selected one.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class VaultSourceTest {
    @get:Rule val tmp = TemporaryFolder()

    private val account = JSONObject("""{"vault":{"sources":[
        {"kind":"git_clone","label":"Git clone (forge)","repo_dir":"vault","hint":"through the forge"},
        {"kind":"drive_mount","label":"Mounted drive folder","repo_dir":"vault","hint":"pick the folder that holds the repos"}]}}""")
    private val decls = VaultSource.declared(account)
    private val sha = "0123456789abcdef0123456789abcdef01234567"

    /** <root>/vault with a .git (HEAD -> refs/heads/main -> sha) and Shared/configs/profile-secrets.json. */
    private fun repo(packed: Boolean = false, name: String = "picked"): java.io.File {
        val root = tmp.newFolder(name)
        val v = java.io.File(root, "vault").also { it.mkdirs() }
        java.io.File(v, ".git/refs/heads").mkdirs()
        java.io.File(v, ".git/HEAD").writeText("ref: refs/heads/main\n")
        if (packed) java.io.File(v, ".git/packed-refs").writeText("# pack-refs\n$sha refs/heads/main\n")
        else java.io.File(v, ".git/refs/heads/main").writeText("$sha\n")
        java.io.File(v, ".git/FETCH_HEAD").writeText("x")
        java.io.File(v, "Shared/configs").mkdirs()
        java.io.File(v, "Shared/configs/profile-secrets.json").writeText("""{"schema":1}""")
        return root
    }

    @Test fun declaration_lists_both_sources_in_order() {
        assertEquals(listOf("git_clone", "drive_mount"), decls.map { it.kind })
        assertEquals("vault", decls[1].repoDir)
        assertTrue(VaultSource.declared(JSONObject()).isEmpty())
    }

    @Test fun options_always_list_every_declared_source_and_say_why_one_is_unavailable() {
        val o = VaultSource.options(decls, VaultSource.GIT_CLONE, true, true, VaultSource.DriveState.NO_FOLDER)
        assertEquals(2, o.size)
        assertTrue(o[0].available && o[0].selected)
        assertFalse(o[1].available || o[1].selected)
        assertTrue(o[1].note.startsWith("unavailable: no folder picked yet"))
        val g = VaultSource.options(decls, VaultSource.DRIVE_MOUNT, false, false, VaultSource.DriveState.READABLE)
        assertFalse(g[0].available); assertTrue(g[0].note.contains("no forge"))
        assertTrue(g[1].available && g[1].selected)
        assertTrue(VaultSource.options(decls, VaultSource.GIT_CLONE, true, false, VaultSource.DriveState.NO_REPO)[0].note.contains("no token filed"))
        assertTrue(VaultSource.options(decls, VaultSource.GIT_CLONE, true, false, VaultSource.DriveState.NO_REPO)[1].note.contains("no vault folder in it"))
        // a declared kind with no reader is listed, unavailable and named
        val u = VaultSource.options(listOf(VaultSource.Decl("sftp", "SFTP", "", "")), VaultSource.GIT_CLONE, true, true, VaultSource.DriveState.READABLE)
        assertFalse(u[0].available); assertTrue(u[0].note.contains("'sftp'"))
    }

    @Test fun picked_folder_or_the_repo_itself_resolves_the_repo_root() {
        val root = repo()
        assertNotNull(VaultSource.repoRoot(VaultSource.FileTree(root), "vault"))
        assertNotNull(VaultSource.repoRoot(VaultSource.FileTree(java.io.File(root, "vault")), "vault"))
        assertNull(VaultSource.repoRoot(VaultSource.FileTree(tmp.newFolder("empty")), "vault"))
    }

    @Test fun read_from_a_folder_records_the_commit_of_its_own_git_dir() {
        for (packed in listOf(false, true)) {
            val root = repo(packed, "picked$packed").also { if (packed) java.io.File(it, "vault/.git/refs/heads/main").delete() }
            val r = VaultSource.readFrom(VaultSource.FileTree(root), decls[1], "Shared/configs/profile-secrets.json", "picked", "NOW")
            assertTrue(r is VaultSource.Read.Ok)
            r as VaultSource.Read.Ok
            assertEquals("""{"schema":1}""", String(r.bytes))
            assertEquals(VaultSource.DRIVE_MOUNT, r.head.kind)
            assertEquals("picked/vault", r.head.where)
            assertEquals(sha, r.head.commit)
            assertTrue(r.head.commitTime.isNotBlank())
            assertEquals("NOW", r.head.readAt)
        }
    }

    /** #2517 the same folder after the vault's Shared/ became Secrets/, with the declared path unchanged. */
    @Test fun read_from_a_folder_follows_the_rename() {
        val root = repo(false, "moved")
        assertTrue(java.io.File(root, "vault/Shared").renameTo(java.io.File(root, "vault/Secrets")))
        val r = VaultSource.readFrom(VaultSource.FileTree(java.io.File(root, "vault")), decls[1], "Shared/configs/profile-secrets.json", "picked", "NOW")
        assertEquals("""{"schema":1}""", String((r as VaultSource.Read.Ok).bytes))
    }

    @Test fun a_missing_repo_or_file_fails_with_the_missing_step_named() {
        val miss = VaultSource.readFrom(VaultSource.FileTree(tmp.newFolder("none")), decls[1], "Shared/x.json", "none", "NOW")
        assertTrue(miss is VaultSource.Read.Fail && miss.why.contains("no vault folder"))
        val root = repo()
        val nofile = VaultSource.readFrom(VaultSource.FileTree(root), decls[1], "Shared/absent.json", "picked", "NOW")
        assertTrue(nofile is VaultSource.Read.Fail && nofile.why.contains("no readable file"))
    }

    @Test fun the_card_shows_the_recorded_source_not_the_selected_one() {
        assertNull(VaultSource.active(null, decls))
        val head = VaultSource.SourceHead(VaultSource.DRIVE_MOUNT, "picked/vault", sha, "2026-12-01T10:00:00Z", "2026-12-12T09:00:00Z")
        val last = JSONObject().put("at", "2026-12-12T09:00:00Z").put("ok", true).put("line", "ok")
        head.json().let { h -> h.keys().forEach { k -> last.put(k, h.opt(k)) } }
        val a = VaultSource.active(last, decls)!!
        assertEquals("Mounted drive folder", a.kindLabel)
        assertEquals("picked/vault", a.where)
        assertEquals(sha.take(10), a.commit)
        assertEquals("2026-12-01T10:00:00Z", a.commitTime)
        assertTrue(a.ok)
        // an imported file and a record from before this build are named, not mislabelled as a source
        assertEquals("Imported file", VaultSource.active(JSONObject().put("source", ConnectWays.FILE_SOURCE).put("ok", true), decls)!!.kindLabel)
        assertTrue(VaultSource.active(JSONObject().put("ok", true), decls)!!.kindLabel.startsWith("unknown"))
        assertEquals("—", VaultSource.active(JSONObject().put("ok", false), decls)!!.commit)
    }

    @Test fun a_forge_head_reads_the_commit_and_its_time_for_both_forges() {
        val gh = Forge("github", "https://gh.test", "o/vault", Auth.BEARER)
        val gt = Forge("gitea", "https://gitea.test/api/v1", "o/vault", Auth.TOKEN)
        val http = object : ForgeClient.Http {
            override fun call(method: String, url: String, headers: Map<String, String>, body: String?): Pair<Int, String> = when {
                url.endsWith("/repos/o/vault/commits/main") -> 200 to """{"sha":"$sha","commit":{"committer":{"date":"2026-12-01T10:00:00Z"}}}"""
                url.endsWith("/repos/o/vault/branches/main") -> 200 to """{"commit":{"id":"$sha","timestamp":"2026-12-02T10:00:00Z"}}"""
                else -> 404 to """{"message":"Not Found"}"""
            }
        }
        val a = ForgeClient(gh, "t", http).head("main"); val b = ForgeClient(gt, "t", http).head("main")
        assertEquals(ForgeClient.CommitHead(sha, "2026-12-01T10:00:00Z"), (a as Result.Ok).value)
        assertEquals(ForgeClient.CommitHead(sha, "2026-12-02T10:00:00Z"), (b as Result.Ok).value)
        assertTrue(ForgeClient(gh, "t", http).head("nope") is Result.Failed)
        assertTrue(ForgeClient(gh, "", http).head("main") is Result.Failed)
    }
}
