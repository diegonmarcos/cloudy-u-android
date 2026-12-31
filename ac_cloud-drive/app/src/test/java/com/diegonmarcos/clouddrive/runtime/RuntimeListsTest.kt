package com.diegonmarcos.clouddrive.runtime

import com.diegonmarcos.clouddrive.Declarations
import com.diegonmarcos.clouddrive.sync.GitHubRepos
import com.diegonmarcos.fleet.platform.FleetHttpEngine
import com.diegonmarcos.fleet.platform.FleetReply
import com.diegonmarcos.fleet.platform.FleetRequest
import com.diegonmarcos.fleet.platform.FleetRoute
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** #2490 the runtime lists of the web page: signed out nothing is asked, every state says why, and each row carries every declared field. */
class RuntimeListsTest {

    private class Fake(private val reply: FleetReply) : FleetHttpEngine {
        val asked = mutableListOf<FleetRequest>()
        override suspend fun send(request: FleetRequest): FleetReply { asked += request; return reply }
    }

    private val route = FleetRoute(emptyList(), "https://lists.example")

    private fun read(http: FleetHttpEngine, bearer: String) = runBlocking { RuntimeLists.read(route, http, bearer, "/me/config/{dataset}", "drive-remotes", RuntimeLists::remotes) }

    @Test fun `signed out asks nothing`() {
        val http = Fake(FleetReply(200, "[]"))
        assertEquals(Listed.SignedOut, read(http, ""))
        assertTrue(http.asked.isEmpty())
    }

    @Test fun `signed in asks the declared route with the bearer`() {
        val http = Fake(FleetReply(200, """[{"name":"r1","type":"s3"}]"""))
        val state = read(http, "token") as Listed.Rows
        assertEquals("r1", state.rows.single().name)
        assertEquals("https://lists.example/me/config/drive-remotes", http.asked.single().url)
        assertEquals("token", http.asked.single().bearer)
    }

    @Test fun `a refusal and an empty answer are not rows`() {
        assertTrue((read(Fake(FleetReply(404, "")), "t") as Listed.Failed).why.contains("HTTP 404"))
        assertTrue(read(Fake(FleetReply(200, "{}")), "t") is Listed.Failed)
    }

    @Test fun `connections split by side`() {
        val text = """[{"name":"a"},{"name":"b","machine":"host"}]"""
        assertEquals(listOf("a"), RuntimeLists.connections(text, container = true).map { it.name })
        assertEquals(listOf("b"), RuntimeLists.connections(text, container = false).map { it.name })
    }

    private fun assertCarries(row: RowText, vararg fields: String) {
        val all = (listOf(row.title) + row.lines).joinToString("\n")
        fields.forEach { assertTrue("row lacks $it in $all", all.contains(it)) }
    }

    @Test fun `a remote row carries every field`() {
        val r = Declarations.RemoteDecl("f-name", "f-type", "f-purpose", "f-endpoint", "f-host", "f-auth", "f-status", "f-reason", "f-notes", true)
        assertCarries(RuntimeRows.remote(r), "f-name", "f-type", "f-purpose", "f-endpoint", "f-host", "f-auth", "f-status", "f-reason", "f-notes", "rclone settings declared")
    }

    @Test fun `a registry row carries every field`() {
        val r = Declarations.RepoSotEntry("f-name", "z-archived_f-github", private = true, pending = true, renamedFrom = listOf("f-old"), lfs = true, hub = true)
        assertCarries(RuntimeRows.repo(r), "f-name", "z-archived_f-github", "private", "pending", "f-old", "LFS", "hub", "archived")
    }

    @Test fun `a hosted row carries every field`() {
        val r = GitHubRepos.Repo("f-name", "f-owner", private = false, fork = true, defaultBranch = "f-branch", description = "f-desc", sizeKb = 4321, updatedAt = "f-updated",
            pushedAt = "f-pushed", cloneUrl = "f-clone", sshUrl = "f-ssh", webUrl = "f-web", stars = 77, language = "f-lang")
        assertCarries(RuntimeRows.hosted(r), "f-name", "f-owner", "public", "fork", "f-branch", "f-desc", "4321", "f-updated", "f-pushed", "f-clone", "f-ssh", "f-web", "77", "f-lang")
    }
}
