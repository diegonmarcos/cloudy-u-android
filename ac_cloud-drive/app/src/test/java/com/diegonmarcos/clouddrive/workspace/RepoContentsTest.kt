package com.diegonmarcos.clouddrive.workspace

import java.io.File
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** #2435 the `repo` route's pure half: a clone on disk answered in GitHub's `contents` shape, only the ticket repository's ticket folders, never `.git`. */
class RepoContentsTest {
    @get:Rule val tmp = TemporaryFolder()

    private val sha = "0123456789abcdef0123456789abcdef01234567"

    private fun clone(): File {
        val root = tmp.newFolder("cloud-me-pvt-tasks")
        fun put(rel: String, text: String) = File(root, rel).also { it.parentFile.mkdirs(); it.writeText(text) }
        put(".git/HEAD", "ref: refs/heads/main\n")
        put(".git/refs/heads/main", "$sha\n")
        put("1___BACKLOG___/dist/tickets-index.json", "{\"schema\":\"tickets-index/v1\"}")
        put("4___ASSETS___/7/a shot.png", "png")
        return root
    }

    private val web = "https://github.com/o/cloud-me-pvt-tasks"

    @Test fun aFileIsItsBytesAndAFolderItsEntries() {
        val root = clone()
        val file = JSONObject(RepoContents.answer(root, "1___BACKLOG___/dist/tickets-index.json", web)!!)
        assertEquals("base64", file.getString("encoding"))
        assertEquals("{\"schema\":\"tickets-index/v1\"}", String(java.util.Base64.getDecoder().decode(file.getString("content"))))
        val dir = JSONObject(RepoContents.answer(root, "4___ASSETS___/7", web)!!)
        val entry = dir.getJSONArray("entries").getJSONObject(0)
        assertEquals("file", entry.getString("type"))
        assertEquals("4___ASSETS___/7/a shot.png", entry.getString("path"))
        assertEquals(3, entry.getInt("size"))
        assertEquals("$web/blob/HEAD/4___ASSETS___/7/a%20shot.png", entry.getString("html_url"))
        assertNull(RepoContents.answer(root, "4___ASSETS___/8", web))
    }

    @Test fun onlyTheTicketFoldersOfTheTicketRepository() {
        assertEquals("", RepoContents.refusal("cloud-me-pvt-tasks", "1___BACKLOG___/x.json"))
        assertEquals("", RepoContents.refusal("cloud-me-pvt-tasks", "4___ASSETS___/7"))
        assertTrue(RepoContents.refusal("cloud-me-pvt-vault", "1___BACKLOG___/x.json").isNotEmpty())
        listOf(".git/config", "README.md", "1___BACKLOG___/../.git/config", "4___ASSETS___/.GIT/config", "").forEach {
            assertTrue(it, RepoContents.refusal("cloud-me-pvt-tasks", it).isNotEmpty())
        }
        val root = clone()
        File(root, "4___ASSETS___/out").let { link -> java.nio.file.Files.createSymbolicLink(link.toPath(), tmp.newFolder("elsewhere").toPath()) }
        assertNull("a link that leaves the clone is not followed", RepoContents.answer(root, "4___ASSETS___/out", web))
    }

    @Test fun theServedSetIsTheDeclaredOne() {
        val declared = JSONObject(File("../build.json").readText()).getJSONObject("ui").getJSONObject("repo_ipc").getJSONObject("served")
        val served = declared.keys().asSequence().associateWith { repo -> declared.getJSONArray(repo).let { a -> (0 until a.length()).map(a::getString) } }
        assertEquals(RepoContents.SERVED, served)
    }

    @Test fun headIsReadFromTheLooseRefThenThePackedOnes() {
        val root = clone()
        assertEquals(sha, RepoContents.head(root))
        File(root, ".git/refs/heads/main").delete()
        File(root, ".git/packed-refs").writeText("# pack-refs\n$sha refs/heads/main\n")
        assertEquals(sha, RepoContents.head(root))
        File(root, ".git/HEAD").writeText("$sha\n")
        assertEquals(sha, RepoContents.head(root))
    }
}
