package com.diegonmarcos.cloudc3

import com.diegonmarcos.cloudc3.cloud.DaguRunsFeed
import com.diegonmarcos.cloudc3.cloud.GitHubFeed
import org.junit.Assert.assertEquals
import org.junit.Test

/** #2207 stage B: the GitHub and Dagu parsers moved from org.json to kotlinx (wasm-pure); every field of every model is still read, with the values org.json gave. */
class FeedParityTest {
    private val t = java.time.Instant.parse("2026-12-19T10:11:12Z").toEpochMilli()

    @Test
    fun `a GitHub run keeps every field and an unfinished run has no conclusion`() {
        val body = """{"workflow_runs":[
          {"name":"Ship","display_title":"first line\nsecond","status":"completed","conclusion":"failure","html_url":"https://x/r/1","created_at":"2026-12-19T10:11:12Z","path":".github/workflows/ship.yml","extra":1},
          {"name":"Test","display_title":"t","status":"in_progress","conclusion":null,"html_url":"https://x/r/2","created_at":"bad"}]}"""
        val r = GitHubFeed.parseRuns(body)
        assertEquals(GitHubFeed.Run("Ship", "first line", "completed", "failure", "https://x/r/1", t, "ship.yml"), r[0])
        assertEquals(GitHubFeed.Run("Test", "t", "in_progress", "", "https://x/r/2", 0L, ""), r[1])
        assertEquals(emptyList<GitHubFeed.Run>(), GitHubFeed.parseRuns("""{"message":"rate limited"}"""))
    }

    @Test
    fun `a red push run on a commit main has moved past reads superseded`() {
        fun run(id: Int, sha: String, event: String) =
            """{"id":$id,"status":"completed","conclusion":"failure","event":"$event","head_sha":"$sha","head_branch":"main","html_url":"u$id"}"""
        val r = GitHubFeed.parseRuns("""{"workflow_runs":[${run(3, "new", "push")},${run(2, "old", "push")},${run(1, "old", "schedule")}]}""")
        assertEquals(listOf("failure", "superseded", "failure"), r.map { it.conclusion })
    }

    @Test
    fun `a GitHub commit keeps sha message author link and time`() {
        val body = """[{"sha":"0123456789abcdef","html_url":"https://x/c/1","commit":{"message":"subject\n\nbody","author":{"name":"Ann","date":"2026-12-19T10:11:12Z"}}},
          {"sha":"ab","html_url":"","commit":{"message":"m"}}]"""
        val c = GitHubFeed.parseCommits(body)
        assertEquals(GitHubFeed.Commit("0123456", "subject", "Ann", "https://x/c/1", t), c[0])
        assertEquals(GitHubFeed.Commit("ab", "m", "", "", 0L), c[1])
    }

    @Test
    fun `a GitHub release keeps tag assets sizes and times`() {
        val body = """[{"tag_name":"v1","html_url":"https://x/rel","published_at":"2026-12-19T10:11:12Z","assets":[{"name":"a.apk","size":123456789012,"updated_at":"2026-12-19T10:11:12Z"},{"name":"b"}]},
          {"tag_name":"v0","created_at":"2026-12-19T10:11:12Z"}]"""
        val r = GitHubFeed.parseReleases(body)
        assertEquals(GitHubFeed.Release("v1", listOf(GitHubFeed.Release.Asset("a.apk", 123456789012L, t), GitHubFeed.Release.Asset("b", 0L, 0L)), t, "https://x/rel"), r[0])
        assertEquals(GitHubFeed.Release("v0", emptyList(), t, ""), r[1])
    }

    @Test
    fun `a Dagu run keeps name status and both times`() {
        val body = """{"dagRuns":[{"name":"backup","status":2,"startedAt":"2026-12-19T10:11:12Z","finishedAt":""},{"name":"x"}]}"""
        val r = DaguRunsFeed.parseRuns(body)
        assertEquals(DaguRunsFeed.Run("backup", 2, t, 0L), r[0])
        assertEquals(DaguRunsFeed.Run("x", 0, 0L, 0L), r[1])
        assertEquals(emptyList<DaguRunsFeed.Run>(), DaguRunsFeed.parseRuns("{}"))
    }
}
