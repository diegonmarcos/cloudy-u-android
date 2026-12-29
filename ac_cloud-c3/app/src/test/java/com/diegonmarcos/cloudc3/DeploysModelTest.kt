package com.diegonmarcos.cloudc3

import com.diegonmarcos.cloudc3.cloud.FleetDown
import com.diegonmarcos.cloudc3.pages.ContainersModel
import com.diegonmarcos.cloudc3.pages.DeployMapModel
import com.diegonmarcos.cloudc3.pages.DeploysModel
import com.diegonmarcos.cloudc3.pages.DeploysModel.Page
import com.diegonmarcos.cloudc3.pages.FleetModel
import com.diegonmarcos.cloudc3.pages.RoutesExport
import com.diegonmarcos.cloudc3.pages.ShipProgress
import com.diegonmarcos.cloudc3.pages.StoresBoard
import com.diegonmarcos.cloudc3.pages.StoresBoard.Read
import com.diegonmarcos.cloudc3.pages.StoresHostApi
import com.diegonmarcos.cloudc3.pages.StoresPipeline
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** #2459 Declared and Deployed: nothing the Deploys and Drift pages showed is lost, and each drift, deployed and up-to-date word follows its source (each with the input that turns it). */
class DeploysModelTest {
    private val now = 1_797_507_000_000L
    private val nowS = now / 1000
    private val vm = StoresPipeline.Host("oci-apps", "oci-apps", StoresPipeline.HostKind.VM)

    private fun entry(name: String, vararg extra: Pair<String, String>, category: String = "Ops-Observability", image: String = "ghcr.io/diegonmarcos/$name:latest") =
        ContainersModel.Entry(name, name, "app", "Infra Apps", category, "", image, "oci-apps", "$name.mesh", 80, false, "http", "", "", "dir_$name", "", "", "", extra.toList())

    private val catalog = ContainersModel.Catalog(emptyList(), listOf(
        entry("alpha", "run_class" to "always", "mem_limit" to "512M", "volumes" to "alpha_data", "depends_on" to "beta"),
        entry("beta", "run_class" to "idle_disk", "idle_after_min" to "30"),
        entry("zap", "run_class" to "idle_pull"),
        entry("gone", "run_class" to "always"),
        entry("held-one"),
    ), "abc1234")

    private fun box(name: String, state: String, status: String, extra: String = "") =
        """{"name":"$name","service":"$name","declared":true,"state":"$state","status":"$status","image":"ghcr.io/diegonmarcos/$name:latest"$extra}"""

    private fun installed(alpha: String = box("alpha", "running", "Up 3 hours (healthy)", ""","running_digest":"sha256:a","latest_digest":"sha256:a","mem_bytes":1000000,"volume_bytes":7000,"image_bytes":1050000000""")) =
        """{"host":"oci-apps","read":true,"host_disk_used_bytes":10000000000,"host_disk_total_bytes":23200000000,"host_mem_used_bytes":1,"host_mem_total_bytes":2,
        "os":{"os_release":"Ubuntu 24.04","uname":"Linux 6.8 aarch64","hm_generation":42,"hm_activated_at":${nowS - 7200}},"host_uptime_s":90000,
        "hm":{"flake":"b_infra/nixhm-sudo-oci-apps","image":"ghcr.io/diegonmarcos/nixhm-sudo-oci-apps","deployed_sha":"${"1".repeat(40)}","run_number":90,"run_at":${nowS - 7200},"latest_sha":"${"2".repeat(40)}","behind_commits":1,"behind_since":${nowS - 3600}},
        "images":["ghcr.io/diegonmarcos/zap:latest"],"tf":{"provider":"oci","image":null,"applied_at":${nowS - 7200},"url":"u"},
        "items":[$alpha,${box("beta", "exited", "Exited (0) 42 minutes ago")},${box("zap", "declared, not present", "")},${box("gone", "declared, not present", "")},${box("held-one", "declared, not present", "")},
        {"name":"old-runner","declared":false,"state":"running","status":"Up 6 days","image":"runner:1"}]}"""

    private val history = """{"host":"oci-apps","items":[{"at":${nowS - 50},"source":"nix","item":"home-manager","what":"switch","ok":false,"detail":"switch failed"},{"at":${nowS - 3600},"source":"deploy","item":"alpha","what":"pull","ok":true,"detail":""}]}"""

    private fun input(answer: String = installed(), wakers: Map<String, DeploysModel.Waker> = emptyMap()): DeploysModel.Input {
        val reads = mapOf(StoresBoard.installed("oci-apps") to Read(answer, now), StoresBoard.DEPLOYS to Read("[]", now), StoresBoard.hostHistory("oci-apps") to Read(history, now))
        val held = mapOf("held-one" to FleetDown.Lifecycle("held-one", "ship_hold", "held on purpose"))
        val old = StoresBoard.deploysBoard(listOf(vm), catalog.entries.map { StoresPipeline.Decl(it.name, it.image, it.host, it.role) }, null, reads, emptyMap(), "k", now, held)
        return DeploysModel.Input(
            catalog, listOf(vm), listOf(FleetModel.Vm("oci-A1", "oci-apps", "oci", "eu", "A1.Flex", null, 4, 24, 100, "arm64", null, null, null, null, "apps")),
            mapOf("oci-apps" to StoresHostApi.parseInstalled(answer)!!), emptyMap(), wakers, old, null as ShipProgress.Feed?, emptyMap(), held, { "Cloudy-C3" }, "Cloudy-C3", now,
        )
    }

    private fun List<DeploysModel.Item>.named(n: String) = first { it.name == n }

    @Test
    fun `field parity - every fact, line and event of the Deploys and Drift pages is on Declared or Deployed`() {
        val i = input()
        val pages = Page.entries.flatMap { DeploysModel.items(it, i) }
        val facts = pages.flatMap { it.detail.facts }.toSet()
        val lines = pages.flatMap { it.detail.sections }.flatMap { s -> s.lines.map { it.text } }.toSet()
        val old = i.old.rows + StoresBoard.driftBoard(listOf(vm), catalog.entries.map { StoresPipeline.Decl(it.name, it.image, it.host, it.role) }, null,
            mapOf(StoresBoard.installed("oci-apps") to Read(installed(), now)), emptyMap(), "k", now, i.lifecycle).rows
        assertTrue(old.any { it.state.startsWith("event") } && old.any { it.state == "extra" })
        for (r in old.filter { !it.state.startsWith("event") }) {
            val here = pages.filter { it.key == r.id || (r.id == "host:oci-apps" && it.key == "hm:oci-apps") }
            assertTrue("${r.id} has no item", here.isNotEmpty())
            for (f in r.facts) assertTrue("${r.id}: $f", f in facts)
            for (s in r.sections) for (l in s.lines) assertTrue("${r.id}: ${l.text}", l.text in lines)
        }
        // the drift kind and detail, and the deploy time, run and version keys
        for (k in listOf("What", "Where", "Result", "When", "Which run", "Provenance", "Running", "Latest", "Services")) assertTrue(k, facts.any { it.key == k })
        val declared = DeploysModel.items(Page.DECLARED, i)
        for (e in i.old.rows.filter { it.state.startsWith("event") }) assertTrue(e.title, declared.any { it.kind == DeploysModel.Kind.EVENT && it.name == e.title })
    }

    @Test
    fun `Declared says NOT DEPLOYED for a declared container its host does not have`() {
        val d = DeploysModel.items(Page.DECLARED, input())
        assertEquals("NOT DEPLOYED", d.named("gone").text("deployed"))
        assertEquals("deployed", d.named("alpha").text("deployed"))
        assertEquals("ALWAYS", d.named("alpha").text("class"))
        assertEquals("512M", d.named("alpha").text("ram"))
        assertEquals("1.05G", d.named("alpha").text("image"))
        assertEquals("7K", d.named("alpha").text("data"))
        assertEquals("30 min", d.named("beta").text("idle"))
        assertTrue(d.named("held-one").text("class").startsWith("not available"))
        assertTrue(d.none { it.kind == DeploysModel.Kind.UNDECLARED })
        assertTrue(d.named("alpha").detail.facts.any { it.key == "Depends on" && it.value == "beta" })
    }

    @Test
    fun `Deployed drift - not declared is drift, a stopped idle container is idle ok, a stopped always-on one is drift`() {
        val d = DeploysModel.items(Page.DEPLOYED, input())
        assertEquals("DRIFT: not declared", d.named("old-runner").text("drift"))
        assertEquals("idle ok", d.named("beta").text("state"))
        assertEquals("matches", d.named("beta").text("drift"))
        assertEquals("DRIFT: image present, should be absent", d.named("zap").text("drift"))
        assertEquals("DRIFT: always-on stopped", d.named("gone").text("drift"))
        assertTrue(d.named("held-one").text("drift").startsWith("matches (held"))
        assertEquals("up to date", d.named("alpha").text("uptodate"))
        // mutants: the same rows with the input that turns each word
        val stopped = DeploysModel.items(Page.DEPLOYED, input(installed(box("alpha", "exited", "Exited (1) 2 hours ago"))))
        assertEquals("DRIFT: always-on stopped", stopped.named("alpha").text("drift"))
        val newer = DeploysModel.items(Page.DEPLOYED, input(installed(box("alpha", "running", "Up 3 hours", ""","running_digest":"sha256:a","latest_digest":"sha256:b""""))))
        assertTrue(newer.named("alpha").text("uptodate"), newer.named("alpha").text("uptodate").startsWith("OUTDATED"))
        val asked = input(installed(box("beta", "running", "Up 3 hours")).replace(box("beta", "exited", "Exited (0) 42 minutes ago") + ",", ""), mapOf("beta" to DeploysModel.Waker("awake", nowS - 7200)))
        assertEquals("DRIFT: idle class running", DeploysModel.items(Page.DEPLOYED, asked).named("beta").text("drift"))
        val silent = input(installed(box("beta", "running", "Up 3 hours")).replace(box("beta", "exited", "Exited (0) 42 minutes ago") + ",", ""))
        assertTrue(DeploysModel.items(Page.DEPLOYED, silent).named("beta").text("drift").startsWith("not available"))
    }

    @Test
    fun `a class only the class table names is shown but does not excuse a stopped container`() {
        val table = catalog.copy(entries = catalog.entries.map { e -> if (e.name == "beta") e.copy(extra = e.extra + ("run_class_source" to "run-classes.json")) else e })
        val i = input().copy(catalog = table)
        assertEquals("IDLE\u00B7DISK", DeploysModel.items(Page.DECLARED, i).named("beta").text("class"))
        val live = DeploysModel.items(Page.DEPLOYED, i).named("beta")
        assertEquals("stopped", live.text("state"))
        assertEquals("DRIFT: declared, not running", live.text("drift"))
    }

    @Test
    fun `each VM has a Terraform and a Flakes row on both pages, under Infra and in its VM group`() {
        val i = input()
        for (page in Page.entries) {
            val items = DeploysModel.items(page, i)
            val rows = items.filter { it.runClass == "VM" }
            assertEquals(listOf("Terraform \u00B7 oci-apps", "Flakes \u00B7 oci-apps"), rows.map { it.name })
            assertTrue(rows.all { it.path == listOf("Cloudy-C3", "Infra Apps", "VM") && it.host == "oci-apps" })
            val heads = DeploysModel.lines(items, "host") { "" }.filterIsInstance<DeploysModel.Line2.Head>().map { it.label }
            assertTrue("$heads", "VM" in heads && "oci-apps" in heads && "Idle on disk" in heads)
        }
        val declared = DeploysModel.items(Page.DECLARED, i)
        assertEquals("not declared \u00B7 A1.Flex", declared.named("Terraform \u00B7 oci-apps").text("image"))
        assertEquals("2 h \u00B7 apply", declared.named("Terraform \u00B7 oci-apps").text("deploy"))
        // mutant: a declared image is named
        val imaged = input(installed().replace("\"image\":null,\"applied_at\"", "\"image\":\"projects/x/global/images/family/fedora-42\",\"applied_at\""))
        assertEquals("fedora-42 \u00B7 A1.Flex", DeploysModel.items(Page.DECLARED, imaged).named("Terraform \u00B7 oci-apps").text("image"))
        assertEquals("2 h \u00B7 90", declared.named("Flakes \u00B7 oci-apps").text("deploy"))
        val live = DeploysModel.items(Page.DEPLOYED, i)
        assertEquals("Ubuntu 24.04 \u00B7 Linux 6.8 aarch64", live.named("Terraform \u00B7 oci-apps").text("state"))
        assertEquals("gen 42 \u00B7 1111111", live.named("Flakes \u00B7 oci-apps").text("state"))
        assertEquals("OUTDATED \u00B7 1 h \u00B7 2222222", live.named("Flakes \u00B7 oci-apps").text("uptodate"))
        assertEquals("matches", live.named("Terraform \u00B7 oci-apps").text("drift"))
    }

    @Test
    fun `Per Category nests four levels, a missing one reads unassigned and no container is dropped`() {
        val i = input().let { it.copy(catalog = it.catalog.copy(entries = it.catalog.entries + entry("loose", category = "Inboxes"))) }
        val items = DeploysModel.items(Page.DECLARED, i).filter { it.kind == DeploysModel.Kind.CONTAINER }
        assertEquals(i.catalog.entries.size, items.size)
        assertEquals(listOf("Cloudy-C3", "Infra Apps", "Ops", "Observability"), items.named("alpha").path)
        assertEquals(listOf("Cloudy-C3", "Infra Apps", "Inboxes", "(unassigned)"), items.named("loose").path)
        val heads = DeploysModel.lines(items, "category") { "" }.filterIsInstance<DeploysModel.Line2.Head>()
        assertEquals(listOf(0, 1, 2, 3, 2, 3), heads.map { it.level })
        assertEquals(items.size.toString(), heads.first().note.substringBefore(' '))
        // mutants: no group gives (unassigned) at Cat1, and a declared group of the Projects page replaces the document's
        assertEquals("(unassigned)", DeploysModel.items(Page.DECLARED, i.copy(groupOf = { "" })).named("alpha").path[1])
        assertEquals("Terminal", DeploysModel.items(Page.DECLARED, i.copy(groupOf = { "Terminal" })).named("alpha").path[1])
    }

    @Test
    fun `waker state and last request come from the installed answer`() {
        val body = installed(box("alpha", "running", "Up 3 hours", ""","waker_state":"running","last_request_at":$nowS"""))
        assertEquals(mapOf("alpha" to DeploysModel.Waker("running", nowS)), DeploysModel.wakers(body))
        assertTrue(DeploysModel.wakers(installed()).isEmpty())
    }

    @Test
    fun `the export is the table - same rows, same cells, the as-of time and source commit in the header`() {
        val i = input()
        for (page in Page.entries) for ((view, _) in DeploysModel.VIEWS) {
            val rows = DeploysModel.ordered(DeploysModel.lines(DeploysModel.items(page, i), view) { "" })
            assertEquals(DeploysModel.items(page, i).size, rows.size)
            val g = DeploysModel.grid(page, rows)
            val cols = DeploysModel.columns(page, DeploysModel.urlCount(rows))
            assertEquals(cols.map { it.label }, g.first().drop(5))
            rows.forEachIndexed { n, r -> assertEquals(listOf(r.name) + cols.map { r.text(it.id) }, g[n + 1].drop(4)) }
            val md = DeploysModel.markdown(page, rows, "06:41", "abc1234")
            assertTrue(md.contains("as of 06:41") && md.contains("source commit abc1234") && md.contains(RoutesExport.markdown(g)))
            assertTrue(DeploysModel.csv(page, rows, "06:41", "abc1234").endsWith(RoutesExport.csv(g)))
            assertEquals(rows.size, Regex("\"Container\":").findAll(DeploysModel.json(page, rows, "06:41", "abc1234")).count())
        }
        val drift = DeploysModel.filter(DeploysModel.items(Page.DEPLOYED, i), "drift", "", "")
        assertNotEquals(DeploysModel.items(Page.DEPLOYED, i).size, drift.size)
        assertTrue(drift.all { it.text("drift").startsWith("DRIFT") })
    }

    @Test
    fun `#2464 parity - every #2459 column is still there, the shared ones are added and the Disk map equals the table total`() {
        val i = input()
        for (page in Page.entries) {
            val items = DeploysModel.items(page, i)
            val ids = DeploysModel.columns(page, DeploysModel.urlCount(items)).map { it.id }
            assertTrue("$ids", ids.containsAll((if (page == Page.DECLARED) DeploysModel.DECLARED_COLS else DeploysModel.DEPLOYED_COLS).map { it.id } + DeploysModel.SHARED_COLS.map { it.id }))
            assertTrue(items.all { item -> ids.all { item.text(it).isNotEmpty() } })
            val containers = DeployMapModel.rows(items)
            val summary = DeploysModel.summary(page, items, i).first { it.first == "Disk total" }.second
            assertEquals(summary, DeploysModel.bytes(DeployMapModel.tree(items, "category", DeployMapModel.Metric.DISK).value.toLong()))
            assertEquals("alpha", containers.first { it.name == "alpha" }.name)
            assertEquals("cloudy-u-containers / dir_alpha", items.named("alpha").text("repo"))
        }
        val live = DeploysModel.items(Page.DEPLOYED, i)
        assertEquals("always on", live.named("alpha").text("dstate"))
        assertEquals("running", live.named("alpha").text("live"))
        assertEquals("DRIFT: not declared", live.named("old-runner").text("drift"))
        assertEquals("not declared", live.named("old-runner").text("dstate"))
    }
}
