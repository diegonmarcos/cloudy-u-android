package com.diegonmarcos.cloudc3

import com.diegonmarcos.cloudc3.C3Nav.Target
import com.diegonmarcos.cloudc3.pages.ContainersModel
import com.diegonmarcos.cloudc3.pages.DeployActions
import com.diegonmarcos.cloudc3.pages.DeployMapModel
import com.diegonmarcos.cloudc3.pages.DeployMapModel.Metric
import com.diegonmarcos.cloudc3.pages.DeployWebapps
import com.diegonmarcos.cloudc3.pages.DeploysModel
import com.diegonmarcos.cloudc3.pages.DeploysModel.Page
import com.diegonmarcos.cloudc3.pages.StoresBoard
import com.diegonmarcos.cloudc3.pages.StoresBoard.Read
import com.diegonmarcos.superapp.bottomnav.NavDecl
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** #2464 #2466 one column set for every kind, the maps add up to the table, the webapps and the deploy watcher follow their sources. */
class Deploys2464Test {
    private fun item(name: String, project: String, host: String, cls: String, disk: Double?, repo: String = "cloudy-u-containers", kind: DeploysModel.Kind = DeploysModel.Kind.CONTAINER) =
        DeploysModel.Item(
            "k:$name", name, kind, host, cls, listOf(project, "Apps", "Cat"), mapOf("host" to DeploysModel.Cell(host)), emptySet(), StoresBoard.Tone.NONE,
            StoresBoard.Row("k:$name", host, "", StoresBoard.Tone.NONE, name, ""), name, repo = repo,
            metrics = disk?.let { mapOf("disk" to it, "cpu" to it / 1000) } ?: emptyMap(),
        )

    private val items = listOf(
        item("a", "P1", "vm1", "ALWAYS", 3000.0), item("b", "P1", "vm2", "IDLE\u00B7DISK", 1000.0), item("c", "P2", "vm1", "ALWAYS", 6000.0),
        item("none", "P2", "vm1", "ALWAYS", null), item("os", "P2", "vm1", "VM", 9999.0, kind = DeploysModel.Kind.TERRAFORM),
    )

    @Test
    fun `the map adds up to the table total in every grouping, and only containers are drawn`() {
        val total = DeployMapModel.rows(items).sumOf { it.metrics["disk"] ?: 0.0 }
        assertEquals(10_000.0, total, 0.0)
        for (view in listOf("category", "host", "repo")) {
            val root = DeployMapModel.tree(items, view, Metric.DISK)
            assertEquals(view, total, root.value, 0.0)
            fun leaves(n: DeployMapModel.Node): List<DeployMapModel.Node> = if (n.kids.isEmpty()) listOf(n) else n.kids.flatMap(::leaves)
            assertEquals(view, setOf("a", "b", "c", "none"), leaves(root).map { it.name }.toSet())
            fun sums(n: DeployMapModel.Node): Boolean = n.kids.isEmpty() || (n.value == n.kids.sumOf { it.value } && n.kids.all(::sums))
            assertTrue(view, sums(root))
        }
        assertEquals("10K", DeploysModel.diskTotal(DeployMapModel.rows(items)))
        // mutant: a row dropped from the map no longer matches the table
        assertNotEquals(total, DeployMapModel.tree(items.drop(1), "category", Metric.DISK).value, 0.0)
        assertEquals(10.0, DeployMapModel.tree(items, "category", Metric.CPU).value, 1e-9)
        assertEquals(0.0, DeployMapModel.tree(items, "category", Metric.RAM).value, 0.0)
    }

    @Test
    fun `zoom, legend and map export follow the shown block`() {
        val root = DeployMapModel.tree(items, "category", Metric.DISK)
        assertEquals(listOf("P2", "P1"), root.kids.map { it.name })
        val path = DeployMapModel.walk(root, listOf("P1"))
        assertEquals("P1", path.last().name)
        assertEquals(1, DeployMapModel.walk(root, listOf("gone")).size)
        val legend = DeployMapModel.legend(root)
        assertEquals("60.0%", legend.first { it.name == "P2" }.share)
        assertTrue(legend.any { it.depth == 1 })
        val grid = DeployMapModel.grid(Metric.DISK, Page.DECLARED, path)
        assertEquals(listOf("Metric", "Under", "Name", "Value", "Share"), grid.first())
        assertEquals(DeployMapModel.legend(path.last()).size, grid.size - 1)
        assertTrue(grid.drop(1).all { it[1].startsWith("All / P1") })
        assertTrue(DeployMapModel.json(Metric.DISK, Page.DECLARED, path, "06:41").contains("\"Share\""))
        assertTrue(DeployMapModel.csv(Metric.DISK, Page.DECLARED, path, "06:41").contains("06:41"))
    }

    private val doc = DeployWebapps.parse(
        """{"host":"Pages Host","wasm":[
        {"name":"Mail","repo":"r","path":"ac_mail","project":"P","cat1":"Repos","cat2":"Android","declared":false,"kind":"container","target":"webmail","reason":"x","urls":[],"sha":"","date":""},
        {"name":"old","repo":"r","path":"ac_old","project":"P","declared":false,"urls":["h/old/"],"sha":"abcdef012","date":"2026-12-01T00:00:00Z"},
        {"name":"app","repo":"r","path":"ac_app","project":"P","declared":true,"urls":["h/app/"],"sha":"","date":"","framework":"Kotlin/Wasm"}],
        "js":[{"name":"page","repo":"w","path":"src","project":"P","cat1":"Web","cat2":"Web","framework":"Svelte","urls":["h/page/","page.example"]}]}""",
    )

    @Test
    fun `every kind has the same columns and no cell is missing`() {
        val container = DeploysModel.complete(Page.DECLARED, listOf(item("a", "P", "vm", "ALWAYS", 1.0)))
        for (page in Page.entries) {
            val web = DeployWebapps.Shelf.entries.flatMap { DeployWebapps.items(page, it, doc, emptyMap()) }
            val all = DeploysModel.complete(page, container + web)
            val ids = DeploysModel.columns(page, DeploysModel.urlCount(all)).map { it.id }
            assertTrue(ids.containsAll(listOf("dstate", "live", "drift", "cpulim", "disk", "framework", "repo", "mesh", "public", "url1", "url2")))
            for (i in all) assertEquals(i.name, emptyList<String>(), ids.filter { i.text(it).isBlank() })
            assertTrue(web.first().text("cpulim").startsWith("n/a: "))
        }
    }

    @Test
    fun `webapp state follows the declaration and the HTTP check`() {
        val ok = mapOf("h/app/" to DeployWebapps.Probe(200), "h/old/" to DeployWebapps.Probe(200), "h/page/" to DeployWebapps.Probe(404))
        val wasm = DeployWebapps.items(Page.DEPLOYED, DeployWebapps.Shelf.WASM, doc, ok).associateBy { it.name }
        assertEquals(DeployWebapps.PUBLISHED_NOT_DECLARED, wasm.getValue("old").text("drift"))
        assertEquals("matches", wasm.getValue("app").text("drift"))
        assertEquals("not published", wasm.getValue("Mail").text("live"))
        assertEquals("Pages Host", wasm.getValue("app").host)
        val js = DeployWebapps.items(Page.DEPLOYED, DeployWebapps.Shelf.JS, doc, ok).single()
        assertEquals(DeployWebapps.NOT_SERVED, js.text("drift"))
        assertEquals("HTTP 404", js.text("state"))
        assertEquals("page.example", js.text("url2"))
        // mutant: the same page served is no drift
        assertEquals("matches", DeployWebapps.items(Page.DEPLOYED, DeployWebapps.Shelf.JS, doc, mapOf("h/page/" to DeployWebapps.Probe(200))).single().text("drift"))
        assertTrue(DeployWebapps.items(Page.DECLARED, DeployWebapps.Shelf.JS, doc, mapOf("h/page/" to DeployWebapps.Probe(null, "offline"))).single().text("live").contains("offline"))
        assertEquals("NOT DEPLOYED", DeployWebapps.items(Page.DECLARED, DeployWebapps.Shelf.JS, doc, ok).single().text("deployed"))
        assertEquals(listOf("h/old/", "h/app/"), DeployWebapps.probeUrls(doc.wasm))
    }

    private val engines = DeployActions.parse(
        """{"engines":[
        {"name":"ship-a","repo":"cloudy-u-android","file":"ship-a.yml","group":"Ship","type":"deploys","kind":"web","build":true,"deploy":true,"cron":[],"source":"cloudy-u-android/.github/workflows/ship-a.yml"},
        {"name":"ship","repo":"cloudy-t-infra","file":"ship.yml","group":"Ship","type":"deploys","kind":"vm","build":false,"deploy":true,"cron":["17 * * * *"],"source":"cloudy-t-infra/.github/workflows/ship.yml"},
        {"name":"lib","repo":"cloudy-u-android","file":"lib.yml","group":"Build","type":"deploys","kind":"web","build":true,"deploy":false,"source":"x/y"}]}""",
    )

    private fun run(id: Int, file: String, status: String, conclusion: String, at: String) =
        """{"id":$id,"run_number":$id,"name":"$file","display_title":"t$id","status":"$status","conclusion":$conclusion,"head_sha":"abcdef0123","html_url":"u$id","run_started_at":"$at","path":".github/workflows/$file"}"""

    private val reads = mapOf(
        StoresBoard.ghRuns("cloudy-u-android") to Read("""{"workflow_runs":[${run(1, "ship-a.yml", "queued", "null", "2026-12-26T10:00:00Z")},${run(2, "ship-a.yml", "completed", "\"failure\"", "2026-12-26T09:00:00Z")},${run(3, "lib.yml", "in_progress", "null", "2026-12-26T10:01:00Z")},${run(4, "tests.yml", "in_progress", "null", "2026-12-26T10:01:00Z")}]}""", 0),
        StoresBoard.ghRuns("cloudy-t-infra") to Read("""{"workflow_runs":[${run(5, "ship.yml", "queued", "null", "2026-12-26T09:59:00Z")}]}""", 0),
    )
    private val now = java.time.Instant.parse("2026-12-26T10:05:00Z").toEpochMilli()

    @Test
    fun `the watcher lists deploys or builds, queued ones numbered oldest first`() {
        val deploys = DeployActions.watch(engines, reads, now, DeployActions.Watch.DEPLOYS)
        assertEquals(listOf(5L, 1L), deploys.map { it.runId })
        assertEquals(listOf(1, 2), deploys.map { it.queue })
        assertEquals(360L, deploys.first().ageS)
        val builds = DeployActions.watch(engines, reads, now, DeployActions.Watch.BUILDS)
        assertEquals(listOf(1L, 3L), builds.map { it.runId })
        assertTrue(builds.all { it.kind == "build" })
        assertEquals(listOf(5L), DeployActions.filter(deploys, DeployActions.Filter(kind = "vm")).map { it.runId })
        assertTrue(DeployActions.filter(deploys, DeployActions.Filter(status = "in progress")).isEmpty())
    }

    @Test
    fun `actions rows carry the newest run, filter by type and result, and export with the running runs`() {
        val rows = DeployActions.rows(engines, reads, now)
        assertEquals(DeployActions.RUNNING, rows.first().result)
        assertEquals("1", rows.first().runId)
        assertEquals(DeployActions.NONE, DeployActions.rows(engines, emptyMap(), now).first().result)
        assertEquals(1, DeployActions.filter(rows, "", DeployActions.RUNNING, "ship-a").size)
        assertTrue(DeployActions.filter(rows, "alerts", "", "").isEmpty())
        val running = DeployActions.watch(engines, reads, now, DeployActions.Watch.DEPLOYS)
        val grid = DeployActions.grid(rows, running, now)
        assertEquals(1 + rows.size + running.size, grid.size)
        assertTrue(grid.all { it.size == DeployActions.COLUMNS.size })
        assertEquals("c3-actions.csv", DeployActions.export("csv", "c3-actions", grid).fileName)
    }

    @Test
    fun `cron next run`() {
        val at = java.time.Instant.parse("2026-12-26T10:05:00Z").epochSecond
        fun next(c: String) = DeployActions.nextRun(c, at)?.let { java.time.Instant.ofEpochSecond(it).toString() }
        assertEquals("2026-12-26T10:17:00Z", next("17 * * * *"))
        assertEquals("2026-12-27T03:00:00Z", next("0 3 * * *"))
        assertEquals("2026-12-26T10:15:00Z", next("*/15 * * * *"))
        assertEquals("2026-12-28T06:00:00Z", next("0 6 * * 1"))
        assertEquals("2027-01-01T00:00:00Z", next("0 0 1 * *"))
        assertNull(DeployActions.nextRun("@daily", at))
    }

    @Test
    fun `the containers subpages are Declared and Deployed with a repo view, and the CPU and framework declarations are read`() {
        assertEquals(listOf("Declared", "Deployed"), Page.entries.map { it.title })
        assertEquals(listOf("category", "host", "repo"), DeploysModel.VIEWS.map { it.first })
        assertTrue(ContainersModel.OPS_FIELDS.containsAll(listOf("cpus", "framework")))
        val heads = DeploysModel.lines(items, "repo") { "" }.filterIsInstance<DeploysModel.Line2.Head>().map { it.label }
        assertEquals(listOf("cloudy-u-containers"), heads)
    }

    @Test
    fun `the old and new names deep-link to the containers pages`() {
        var dir = java.io.File("").absoluteFile
        while (dir.parentFile != null && !java.io.File(dir, "build.json").isFile) dir = dir.parentFile
        val ui = kotlinx.serialization.json.Json.parseToJsonElement(java.io.File(dir, "build.json").readText()).jsonObject["ui"]!!.jsonObject
        val nav = NavDecl.parse(ui["sections"]!!.toString(), ui["bottom_nav"]!!.jsonArray.joinToString(",") { it.jsonPrimitive.content }, ui["default_section"]!!.jsonPrimitive.content)
        val aliases = Declarations.parseAliases(ui["aliases"]!!.toString())
        for ((path, page) in listOf("stores/declared" to "stores_deployments", "stores/cont-declared" to "stores_deployments", "stores/deployed" to "stores_deployments",
            "stores/cont-deployed" to "stores_deployments", "stores/stores_drift" to "stores_deployments", "stores/stores_bin_apk" to "stores_bin_apk", "stores/stores_deployments" to "stores_deployments", "stores/stores_wasm" to "stores_wasm")) {
            assertEquals(path, Target("stores", page), C3Nav.resolvePath(nav, aliases, path))
        }
    }

    @Test
    fun `Run now sends every publish input on and is offered only for what the c3 API can dispatch`() {
        val e = DeployActions.parse(""" {"engines":[{"name":"ship-x","repo":"cloudy-u-android","file":"ship-x.yml","dispatch":true,"inputs":{"create_release":"false","push_oras":"true"}},
            {"name":"web","repo":"cloudy-h-webapps-mob","file":"a.yml","dispatch":true},{"name":"dag","repo":"cloudy-u-containers","file":"dagu:x","dispatch":true}]} """)
        assertEquals(listOf("ship-x"), e.filter { DeployActions.runnable(it) }.map { it.name })
        assertEquals("""{"repo":"diegonmarcos/cloudy-u-android","workflow":"ship-x.yml","ref":"main","inputs":{"create_release":"true","push_oras":"true"}}""", DeployActions.runBody(e.first()))
        assertEquals(false, DeployActions.dispatchConfigured("""{"repos":[],"dispatchConfigured":false}"""))
        assertNull(DeployActions.dispatchConfigured(null))
    }

    @Test
    fun `the declared Android Ships all publish when run from the page`() {
        val ships = DeployActions.parse(java.io.File(appDir(), "data/deploy_engines.json").readText()).filter { DeployActions.runnable(it) && it.repo == "cloudy-u-android" && it.file.startsWith("ship") }
        assertTrue(ships.size > 30)
        assertTrue(ships.filter { it.inputs.isEmpty() || it.inputs.values.any { v -> v != "true" } }.joinToString { it.file }, ships.all { it.inputs.isNotEmpty() && it.inputs.values.all { v -> v == "true" } })
    }

    private fun appDir(): java.io.File {
        var dir = java.io.File("").absoluteFile
        while (dir.parentFile != null && !java.io.File(dir, "build.json").isFile) dir = dir.parentFile
        return dir
    }
}
