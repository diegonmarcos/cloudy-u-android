package com.diegonmarcos.clouddrive.workspace

import com.diegonmarcos.superapp.repoworkspace.RepoWorkspace
import com.diegonmarcos.superapp.repoworkspace.RepoWorkspace.DoorReply
import com.diegonmarcos.superapp.repoworkspace.RepoWorkspace.RepoInfo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/** #2091 P2 the IPC door's pure rules: path confinement, .git refusal, text and size bounds, listed/registered checks, reply encoding. */
class RepoDoorTest {
    @get:Rule val tmp = TemporaryFolder()

    private fun repo(): Pair<File, List<RepoInfo>> {
        val dir = tmp.newFolder("cloud-me-pvt-vault")
        return dir to listOf(RepoInfo("cloud-me-pvt-vault", dir.path, "store"))
    }

    @Test fun `confine keeps a path inside the repository and refuses dotdot and git`() {
        val (dir, _) = repo()
        assertNotNull(RepoDoor.confine(dir, "Shared/configs/a.json"))
        assertNull(RepoDoor.confine(dir, "../x"))
        assertNull(RepoDoor.confine(dir, "a/../../x"))
        assertNull(RepoDoor.confine(dir, "/etc/passwd"))
        assertNull(RepoDoor.confine(dir, ".git/config"))
        assertNull(RepoDoor.confine(dir, "sub/.GIT/hooks/x"))
    }

    @Test fun `a write then a read round trips and a write outside the listed repositories is refused`() {
        val (dir, rows) = repo()
        assertEquals(DoorReply.ok(), RepoDoor.write(rows, dir.path, "Shared/a.json", "{\"a\":1}"))
        assertEquals(DoorReply.ok("{\"a\":1}"), RepoDoor.read(rows, dir.path, "Shared/a.json", 1000))
        assertFalse(RepoDoor.write(rows, "/data/other", "a.json", "x").ok)
        assertFalse(RepoDoor.read(rows, "/data/other", "a.json", 10).ok)
    }

    @Test fun `a file larger than asked, a missing file and a binary file are refused`() {
        val (dir, rows) = repo()
        File(dir, "big.txt").writeText("x".repeat(50))
        assertFalse(RepoDoor.read(rows, dir.path, "big.txt", 10).ok)
        assertFalse(RepoDoor.read(rows, dir.path, "none.txt", 10).ok)
        assertFalse(RepoDoor.write(rows, dir.path, "b.bin", "a\u0000b").ok)
        assertFalse(RepoDoor.write(rows, dir.path, "huge.txt", "y".repeat(RepoWorkspace.FILE_MAX_BYTES + 1)).ok)
    }

    @Test fun `commit needs a listed registered clone and a message`() {
        val (dir, rows) = repo()
        assertTrue(RepoDoor.commitRefusal(rows, emptySet(), dir.path, "m").isNotEmpty())
        assertEquals("", RepoDoor.commitRefusal(rows, setOf(dir.path), dir.path, "m"))
        assertTrue(RepoDoor.commitRefusal(rows, setOf(dir.path), dir.path, "  ").isNotEmpty())
        assertTrue(RepoWorkspace.commitRefusal("z".repeat(RepoWorkspace.COMMIT_MESSAGE_MAX + 1)).isNotEmpty())
    }

    @Test fun `a reply survives the binder and an unreadable one is a refusal`() {
        assertEquals(DoorReply.ok("t\ttext"), DoorReply.decode(DoorReply.ok("t\ttext").encode()))
        assertEquals(DoorReply.no("why"), DoorReply.decode(DoorReply.no("why").encode()))
        assertFalse(DoorReply.decode(null).ok)
        assertFalse(DoorReply.decode("maybe\tx").ok)
    }

    @Test fun `remote reads the origin from the repository's own git config and never a credential (v5)`() {
        val (dir, rows) = repo()
        assertFalse(RepoDoor.remote(rows, dir.path).ok)   // no .git yet
        File(dir, ".git").mkdirs()
        File(dir, ".git/config").writeText("[core]\n\tbare = false\n[remote \"origin\"]\n\turl = https://x-access-token:ghp_NOTREAL@github.com/diegonmarcos/cloud-me-pvt-vault.git\n")
        val r = RepoDoor.remote(rows, dir.path)
        assertTrue(r.ok)
        assertEquals("github.com\tdiegonmarcos\tcloud-me-pvt-vault", r.text)
        assertFalse(r.text.contains("ghp_") || r.text.contains("token"))
        assertEquals(RepoWorkspace.Remote("github.com", "diegonmarcos", "cloud-me-pvt-vault"), RepoWorkspace.Remote.decode(r.text))
        assertFalse(RepoDoor.remote(rows, "/data/other").ok)   // not a listed repository
        File(dir, ".git/config").writeText("[core]\n\tbare = false\n")
        assertFalse(RepoDoor.remote(rows, dir.path).ok)        // no remote
    }

    @Test fun `parseRemote handles https ssh and scp urls and prefers origin`() {
        val cfg = { u: String -> "[remote \"origin\"]\n\turl = $u\n" }
        assertEquals(RepoWorkspace.Remote("github.com", "a", "b"), RepoDoor.parseRemote(cfg("git@github.com:a/b.git")))
        assertEquals(RepoWorkspace.Remote("github.com", "a", "b"), RepoDoor.parseRemote(cfg("ssh://git@github.com:22/a/b.git")))
        assertEquals(RepoWorkspace.Remote("git.example.net", "diego", "vault"), RepoDoor.parseRemote(cfg("https://u:p@git.example.net:3000/diego/vault")))
        assertEquals("o", RepoDoor.parseRemote("[remote \"x\"]\n\turl = git@h:z/y.git\n[remote \"origin\"]\n\turl = git@h:o/y.git\n")?.owner)
        assertNull(RepoDoor.parseRemote(cfg("/mnt/usb/vault")))
        assertNull(RepoDoor.parseRemote(""))
    }

    @Test fun `a blank or trailing-slash path lists a folder, folders first, never the git folder, and stays inside the repository`() {
        val (dir, rows) = repo()
        File(dir, ".git").mkdirs(); File(dir, "Identity/IDs").mkdirs(); File(dir, "Shared").mkdirs(); File(dir, "README.md").writeText("hi")
        File(dir, "Identity/a.txt").writeText("abc")
        assertEquals(DoorReply.ok("d\tIdentity\nd\tShared\nf\tREADME.md\t2"), RepoDoor.read(rows, dir.path, "", 1000))
        assertEquals(DoorReply.ok("d\tIDs\nf\ta.txt\t3"), RepoDoor.read(rows, dir.path, "Identity/", 1000))
        assertFalse(RepoDoor.read(rows, dir.path, "../", 1000).ok)
        assertFalse(RepoDoor.read(rows, dir.path, ".git/", 1000).ok)
        assertFalse(RepoDoor.read(rows, "/data/other", "", 1000).ok)
        assertFalse(RepoDoor.read(rows, dir.path, "README.md/", 1000).ok)
    }
}
