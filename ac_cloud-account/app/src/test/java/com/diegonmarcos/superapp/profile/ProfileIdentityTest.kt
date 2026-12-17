package com.diegonmarcos.superapp.profile

import android.app.Application
import com.diegonmarcos.superapp.profile.ProfileIdentity.DriveProof
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

/**
 * #2153 the identity card of Cloud Me > Profile > Connect: a successful read of a drive folder PROVES the owner (the bundle's primary identity, the owner of the
 * folder's own git remote, the commit read) and the card says "proved by Cloud Drive"; an unplugged pendrive (a folder that cannot be read) proves nothing, and a proof
 * recorded earlier does not count while its drive is not connected. Only names, emails, a short commit and a time are ever recorded.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class ProfileIdentityTest {
    @get:Rule val tmp = TemporaryFolder()

    private val sha = "0123456789abcdef0123456789abcdef01234567"
    private val file = "Shared/configs/profile-secrets.json"
    private fun decl(kind: String) = VaultSource.Decl(kind, kind, "vault", "")
    private fun memLog(): Pair<AuthProviderLog, HashMap<String, String>> {
        val mem = HashMap<String, String>()
        return AuthProviderLog({ mem[it].orEmpty() }, { k, v -> mem[k] = v }) to mem
    }

    /** <root>/vault: a .git (HEAD, the branch's commit, a config with an origin remote) and the secrets file. */
    private fun repo(remote: String = "git@github.com:diegonmarcos/cloud-me-pvt-vault.git", name: String = "picked"): File {
        val root = tmp.newFolder(name)
        val v = File(root, "vault").also { it.mkdirs() }
        File(v, ".git/refs/heads").mkdirs()
        File(v, ".git/HEAD").writeText("ref: refs/heads/main\n")
        File(v, ".git/refs/heads/main").writeText("$sha\n")
        File(v, ".git/config").writeText("[core]\n\tbare = false\n[remote \"origin\"]\n\turl = $remote\n\tfetch = +refs/heads/*:refs/remotes/origin/*\n")
        File(v, "Shared/configs").mkdirs()
        File(v, file).writeText("""{"schema":1}""")
        return root
    }

    @Test fun a_drive_read_proves_the_owner() {
        val (log, mem) = memLog()
        val read = VaultSource.readFrom(VaultSource.FileTree(repo()), decl(VaultSource.DRIVE_MOUNT), file, "picked", "2026-12-16T20:10:00Z")
        assertTrue(read is VaultSource.Read.Ok)
        assertEquals("diegonmarcos", (read as VaultSource.Read.Ok).head.owner)
        assertTrue(ProfileIdentity.proveFromRead(log, VaultSource.DRIVE_MOUNT, read, "me@example.org", "2026-12-16T20:10:00Z"))
        val card = ProfileIdentity.card("me@example.org" to "Me", log.all(listOf("drive", "external-drive")), mapOf("drive" to log.at("drive")), mapOf("drive" to true))
        assertTrue(card.proved)
        assertEquals("me@example.org", card.you)
        assertEquals("Cloud Drive", card.provedBy)
        assertEquals("2026-12-16T20:10:00Z", card.provedAt)
        assertTrue(card.evidence, card.evidence.contains("repo owner diegonmarcos") && card.evidence.contains("0123456789"))
        assertEquals("me@example.org · via Cloud Drive", card.youLine())
        // names only: no token, secret or credential is ever stored
        assertTrue(mem.values.none { it.contains("token", true) || it.contains("secret", true) || it.contains("ghp_") })
    }

    @Test fun an_unplugged_pendrive_proves_nothing() {
        val (log, mem) = memLog()
        val unplugged = VaultSource.FileTree(File(tmp.root, "pendrive-gone"))
        assertFalse(unplugged.reachable())
        val read = VaultSource.readFrom(unplugged, decl(VaultSource.EXTERNAL_DRIVE), file, "pendrive", "2026-12-16T20:10:00Z")
        assertTrue(read is VaultSource.Read.Fail)
        assertFalse(ProfileIdentity.proveFromRead(log, VaultSource.EXTERNAL_DRIVE, read, "me@example.org"))
        assertTrue(mem.isEmpty())
        val card = ProfileIdentity.card("" to "", log.all(listOf("drive", "external-drive")), emptyMap(), mapOf("external-drive" to false))
        assertFalse(card.proved)
        assertEquals("not identified yet", card.youLine())
        // a proof recorded while the drive was plugged in does not count once the drive cannot be read
        log.record("external-drive", DriveProof("me@example.org", "diegonmarcos", sha).encode(), "2026-12-16T19:00:00Z")
        val ids = log.all(listOf("drive", "external-drive"))
        assertTrue(ProfileIdentity.card("me@example.org" to "", ids, mapOf("external-drive" to log.at("external-drive")), mapOf("external-drive" to true)).proved)
        assertFalse(ProfileIdentity.card("me@example.org" to "", ids, mapOf("external-drive" to log.at("external-drive")), mapOf("external-drive" to false)).proved)
        assertFalse(ProfileIdentity.card("me@example.org" to "", ids, emptyMap(), emptyMap()).proved)
    }

    @Test fun nothing_proved_says_so_and_a_blank_read_records_nothing() {
        val (log, mem) = memLog()
        val card = ProfileIdentity.card("me@example.org" to "Me", emptyMap(), emptyMap(), emptyMap())
        assertFalse(card.proved)
        assertEquals("me@example.org", card.you)            // what is merely claimed, never "identified"
        assertEquals("", card.provedBy)
        assertTrue(card.alsoKnownAs.isEmpty())
        // a read that names nobody (no bundle identity, no git remote) proves nothing
        val head = VaultSource.SourceHead(VaultSource.DRIVE_MOUNT, "picked/vault", sha, "", "now", owner = "")
        assertFalse(ProfileIdentity.recordDrive(log, VaultSource.DRIVE_MOUNT, "", head))
        assertTrue(mem.isEmpty())
    }

    @Test fun the_other_identities_proved_on_this_phone_are_listed_per_family() {
        val (log, _) = memLog()
        log.record("drive", DriveProof("me@example.org", "diegonmarcos", sha).encode(), "2026-12-16T20:10:00Z")
        log.record("github", "diegonmarcos", "2026-12-15T10:00:00Z")
        log.record("gitea", "diego", "2026-12-14T10:00:00Z")
        val fams = listOf("cloudflare", "authelia", "github", "gitea", "google", "drive", "external-drive")
        val card = ProfileIdentity.card("me@example.org" to "", log.all(fams), fams.associateWith { log.at(it) }, mapOf("drive" to true))
        assertEquals("Cloud Drive", card.provedBy)          // the most recent proof leads
        assertEquals(listOf("GitHub · diegonmarcos", "Gitea · diego"), card.alsoKnownAs)
        // a sign-in alone proves too, with its own evidence
        val only = ProfileIdentity.card("" to "", mapOf("github" to "diegonmarcos"), mapOf("github" to "2026-12-15T10:00:00Z"), emptyMap())
        assertTrue(only.proved); assertEquals("GitHub", only.provedBy); assertEquals("diegonmarcos", only.you); assertEquals("GitHub proved diegonmarcos", only.evidence)
    }

    @Test fun the_repo_owner_comes_from_the_remote_and_never_from_its_credentials() {
        val cfg = { url: String -> "[core]\n\tbare = false\n[remote \"origin\"]\n\turl = $url\n" }
        assertEquals("diegonmarcos", VaultSource.remoteOwner(cfg("https://github.com/diegonmarcos/cloud-me-pvt-vault.git")))
        assertEquals("diegonmarcos", VaultSource.remoteOwner(cfg("https://x-access-token:ghp_NOTREAL@github.com/diegonmarcos/cloud-me-pvt-vault")))
        assertEquals("diegonmarcos", VaultSource.remoteOwner(cfg("ssh://git@github.com:22/diegonmarcos/cloud-me-pvt-vault.git")))
        assertEquals("diego", VaultSource.remoteOwner(cfg("git@git.example.net:diego/vault.git")))
        assertEquals("", VaultSource.remoteOwner("[core]\n\tbare = false\n"))
        assertEquals("", VaultSource.remoteOwner(cfg("/mnt/usb/vault")))
        // origin wins over another remote
        assertEquals("a", VaultSource.remoteOwner("[remote \"other\"]\n\turl = git@h:b/x.git\n[remote \"origin\"]\n\turl = git@h:a/x.git\n"))
        assertNull(DriveProof.decode("not json"))
    }

    @Test fun repos_found_over_ipc_identify_the_owner() {
        // Cloud Drive's IPC scan found repos whose remotes belong to two owners: both are IDs of the Cloud Drive provider, nothing was picked
        val (log, _) = memLog()
        ProfileIdentity.recordOwners(log, VaultSource.DRIVE_MOUNT, listOf("diegonmarcos", "diegonmarcos", "acme"), sha, "2026-12-17T10:00:00Z")
        log.replace("github", listOf("diegonmarcos"), "GitHub listed 82 repos for diegonmarcos", "2026-12-17T10:05:00Z")
        val fams = listOf("github", "drive", "external-drive")
        val card = ProfileIdentity.card("" to "", log.allRaw(fams), fams.associateWith { log.at(it) }, mapOf("drive" to true), fams.associateWith { log.evidence(it) })
        assertTrue(card.proved)                                   // never "not identified" while repos are listed
        assertEquals("diegonmarcos", card.you); assertEquals("GitHub", card.provedBy)
        assertEquals("GitHub listed 82 repos for diegonmarcos", card.evidence)
        assertEquals(listOf("Cloud Drive · diegonmarcos", "Cloud Drive · acme"), card.alsoKnownAs)
        assertEquals("diegonmarcos · via GitHub", card.youLine())
        // the scan is authoritative: the repos of an owner that vanished are dropped, and no owner at all forgets the drive
        ProfileIdentity.recordOwners(log, VaultSource.DRIVE_MOUNT, listOf("acme"), sha, "2026-12-17T11:00:00Z")
        assertEquals(listOf(DriveProof("", "acme", sha).encode()), log.ids("drive"))
        ProfileIdentity.recordOwners(log, VaultSource.DRIVE_MOUNT, emptyList())
        assertTrue(log.ids("drive").isEmpty())
    }

    @Test fun one_provider_holds_several_ids_and_a_sign_in_adds_another() {
        val (log, _) = memLog()
        log.record("google", "a@example.org", "2026-12-17T09:00:00Z"); log.record("google", "b@example.org", "2026-12-17T09:30:00Z"); log.record("google", "a@example.org")
        assertEquals(listOf("a@example.org", "b@example.org"), log.ids("google"))
        assertEquals("a@example.org", log.get("google"))
        val card = ProfileIdentity.card("" to "", log.allRaw(listOf("google")), mapOf("google" to log.at("google")), emptyMap())
        assertEquals(listOf("Google · b@example.org"), card.alsoKnownAs)
        log.forget("google"); assertTrue(log.ids("google").isEmpty())
    }

    @Test fun forge_answers_parse_to_login_visibility_and_owner() {
        assertEquals("me", ForgeClient.parseLogin("""{"login":"me","id":1}"""))
        assertEquals("", ForgeClient.parseLogin("not json"))
        val r = ForgeClient.parseOwnRepos("""[{"name":"b","default_branch":"main","private":true,"owner":{"login":"me"}},{"name":"a","private":false,"owner":{"login":"me"}}]""")
        assertEquals(listOf("a", "b"), r.map { it.name }); assertEquals(listOf(false, true), r.map { it.isPrivate }); assertEquals("me", r[0].owner)
    }
}
