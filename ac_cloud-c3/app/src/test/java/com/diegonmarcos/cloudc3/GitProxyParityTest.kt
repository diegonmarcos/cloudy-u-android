package com.diegonmarcos.cloudc3

import com.diegonmarcos.cloudc3.pages.FleetEndpoints
import com.diegonmarcos.cloudc3.pages.GitProxy
import com.diegonmarcos.cloudc3.pages.StoresBoard
import com.diegonmarcos.cloudc3.pages.StoresPipeline
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** #2201 the Stores reads through git-proxy-api: each projection maps back to the GitHub shape the board parsers read, with every field they use. */
class GitProxyParityTest {
    @Test
    fun `each GitHub path the Stores read has its git-proxy route and the others have none`() {
        assertEquals("/git/repos/o/r/commits?depth=30", GitProxy.route("/repos/o/r/commits?per_page=30")!!.path)
        assertEquals("/git/repos/o/r/commits?depth=60", GitProxy.route("/repos/o/r/commits?per_page=30&page=2")!!.path)
        assertEquals("/git/repos/o/r/releases", GitProxy.route("/repos/o/r/releases?per_page=100&page=3")!!.path)
        assertEquals("/git/repos/o/r/runs?per_page=50", GitProxy.route("/repos/o/r/actions/runs?per_page=50")!!.path)
        assertNull(GitProxy.route("/repos/o/r/commits/abc123"))
        assertNull(GitProxy.route("/repos/o/r/actions/workflows?per_page=100"))
        assertNull(GitProxy.route("/repos/o/r/actions/workflows/ship.yml/runs?per_page=100"))
    }

    @Test
    fun `a direct mesh dial drops the public edge's git prefix`() {
        assertEquals("/repos/o/r/commits?depth=30", GitProxy.direct(GitProxy.route("/repos/o/r/commits?per_page=30")!!.path))
        assertEquals("/ci/queues", GitProxy.direct("/git/ci/queues"))
    }

    @Test
    fun `the declared mesh URL of git-proxy-api is the base`() {
        val d = FleetEndpoints.parse("""{"fleet_endpoints":{"services":[{"id":"git-proxy-api","mesh_url":"http://git-proxy-api.mesh.diegonmarcos.com:8123/"}]}}""")
        assertEquals("http://git-proxy-api.mesh.diegonmarcos.com:8123", GitProxy.meshBase(d))
        assertNull(GitProxy.meshBase(FleetEndpoints.Decl()))
    }

    @Test
    fun `commits keep sha title author time and link, and a page is cut from the depth`() {
        val body = """{"repo":"o/r","commits":[
          {"sha":"aaaaaaa1","message":"one\n\nbody","author":"Ann","date":"2026-12-19T10:11:12Z","html_url":"https://x/1"},
          {"sha":"bbbbbbb2","message":"two","author":"Bob","date":"2026-12-19T10:00:00Z","html_url":"https://x/2"},
          {"sha":"ccccccc3","message":"three","author":"","author_login":"cyrus","date":"2026-12-18T10:00:00Z","html_url":"https://x/3"}],"depth":3,"count":3}"""
        val p1 = StoresPipeline.parseCommits("r", GitProxy.asGithub(GitProxy.route("/repos/o/r/commits?per_page=2")!!, body)!!)!!
        assertEquals(listOf("aaaaaaa1", "bbbbbbb2"), p1.map { it.sha })
        assertEquals(StoresPipeline.Commit("r", "aaaaaaa1", "one", "Ann", java.time.Instant.parse("2026-12-19T10:11:12Z").epochSecond, "https://x/1"), p1[0])
        val p2 = StoresPipeline.parseCommits("r", GitProxy.asGithub(GitProxy.route("/repos/o/r/commits?per_page=2&page=2")!!, body)!!)!!
        assertEquals(listOf("ccccccc3"), p2.map { it.sha })
        assertEquals("cyrus", p2[0].author)   // no author name: the login (author_login) is the author, as on GitHub
    }

    private val releases = """{"repo":"o/r","releases":[
      {"id":1,"tag_name":"v1","name":"One","draft":false,"prerelease":true,"target_commitish":"main","created_at":"2026-12-18T00:00:00Z","published_at":"2026-12-19T00:00:00Z","html_url":"https://x/rel/1","body":"notes",
       "assets":[{"id":9,"name":"app-x86_64.apk","size":123,"content_type":"a","state":"uploaded","download_count":4,"created_at":"2026-12-18T00:00:00Z","updated_at":"2026-12-19T01:00:00Z","browser_download_url":"https://x/a.apk","digest":"sha256:abc"},
                {"id":10,"name":"app.wasm","size":7,"digest":"sha256:def","browser_download_url":"https://x/a.wasm"}]}]}"""

    @Test
    fun `releases keep tag name flags notes and every asset with its digest, size, downloads, time and link`() {
        val gh = GitProxy.asGithub(GitProxy.route("/repos/o/r/releases?per_page=100")!!, releases)!!
        val rel = StoresBoard.parseReleases("r", gh)!!.single()
        assertEquals("v1", rel.tag); assertEquals("One", rel.name); assertEquals("notes", rel.body)
        assertTrue(rel.prerelease); assertEquals("main", rel.commitish); assertEquals("https://x/rel/1", rel.url)
        assertEquals(listOf("app-x86_64.apk", "app.wasm"), rel.assets.map { it.name })
        val a = rel.assets[0]
        assertEquals(123L, a.size); assertEquals("sha256:abc", a.digest); assertEquals(4L, a.downloads); assertEquals("https://x/a.apk", a.url)
        val rows = StoresPipeline.parseAssets("r", gh)!!
        assertEquals(listOf("sha256:abc", "sha256:def"), rows.map { it.digest })
        // and the trimmed form the cache keeps
        assertNotNull(StoresBoard.trimRelease((kotlinx.serialization.json.Json.parseToJsonElement(gh) as kotlinx.serialization.json.JsonArray).first()))
    }

    @Test
    fun `runs keep name title status conclusion event sha time and file`() {
        val body = """{"repo":"o/r","runs":[{"name":"Ship","display_title":"t","status":"completed","conclusion":"success","created_at":"2026-12-19T10:00:00Z","html_url":"https://x/run/5","path":".github/workflows/ship.yml","id":5,"run_number":12,"run_attempt":1,"workflow_id":3,"head_sha":"abc","head_branch":"main","event":"push","started_at":"2026-12-19T10:01:00Z","updated_at":"2026-12-19T10:09:00Z","completed_at":"2026-12-19T10:09:00Z"}]}"""
        val r = StoresBoard.parseGhRuns(GitProxy.asGithub(GitProxy.route("/repos/o/r/actions/runs?per_page=50")!!, body))!!.single()
        assertEquals(5L, r.id); assertEquals(12L, r.number); assertEquals("Ship", r.name); assertEquals("t", r.title); assertEquals("completed", r.status)
        assertEquals("success", r.conclusion); assertEquals("push", r.event); assertEquals("abc", r.sha); assertEquals("https://x/run/5", r.url); assertEquals("ship.yml", r.file)
        assertEquals(java.time.Instant.parse("2026-12-19T10:01:00Z").epochSecond, r.startS)
        assertEquals(java.time.Instant.parse("2026-12-19T10:09:00Z").epochSecond, r.updatedS)
    }

    @Test
    fun `the CI queues answer lists each runner pool and keeps every field`() {
        val body = """{"generated_at":1,"read_error":"","queues":[
          {"id":"gh:o/r","kind":"github","label":"GitHub-hosted o/r","repo":"o/r","runner":null,"running":1,"queued":2,"oldest_wait_s":30,"lanes":[{"group":"ship","running":1,"queued":2}],
           "runs":[{"id":7,"number":3,"name":"Ship","title":"t","status":"queued","created_at":10,"started_at":0,"wait_s":30,"lane":"ship","labels":["ubuntu-latest"],"jobs":[{"name":"build","status":"queued","runner_name":"","labels":["ubuntu-latest"]}],"url":"https://x/7"}]},
          {"id":"sh:oci-apps","kind":"self-hosted","label":"oci-apps runner","repo":"o/r","runner":{"name":"oci-apps","status":"online","busy":true,"labels":["self-hosted"]},"running":1,"queued":0,"oldest_wait_s":0,"lanes":[],"runs":[]}]}"""
        val q = StoresBoard.parseCiQueues(body)!!
        assertEquals(listOf("github", "self-hosted"), q.queues.map { it.kind })
        assertEquals(StoresBoard.CiRunner("oci-apps", "online", true, listOf("self-hosted")), q.queues[1].runner)
        val run = q.queues[0].runs.single()
        assertEquals(7L, run.id); assertEquals("ship", run.lane); assertEquals(listOf("ubuntu-latest"), run.labels); assertEquals("https://x/7", run.url)
        assertEquals("gp:/git/ci/queues", StoresBoard.CI_QUEUES)
    }
}
