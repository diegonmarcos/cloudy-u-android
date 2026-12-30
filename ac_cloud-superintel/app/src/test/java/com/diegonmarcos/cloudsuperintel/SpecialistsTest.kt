package com.diegonmarcos.cloudsuperintel

import com.diegonmarcos.cloudsuperintel.specialists.MlLibs
import com.diegonmarcos.superapp.fleetdata.MlCatalog
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * #2217 / #2336: Models > Specialists Lite / Tiny from THE catalogue (data/fleet/ml-catalog.json). Every row the six former
 * pages listed is here (ml-catalog-parity.json), the former Store rows keep their label, description and installable flag
 * (store-ml-parity.json), the states are the real ones, and the pages are declared after Tasks.
 */
class SpecialistsTest {
    private val catalog = MlCatalog.parse(File("../../data/fleet/ml-catalog.json").readText())
    private val parity = JSONObject(File("../test/fixtures/store-ml-parity.json").readText()).getJSONArray("rows")
    private val pages = JSONObject(File("../test/fixtures/ml-catalog-parity.json").readText())
    private val experts = JSONObject("""{"experts":[
        {"id":"lang-detect","label":"Language detection","tier":"tiny","task":"nlp/lang-detect","runtime":"builtin","state":"ready","bytes_on_disk":0,"declared_bytes":0,"licence":"MIT","device":true},
        {"id":"e5-small","label":"Multilingual E5 small","tier":"lite","task":"nlp/embed","runtime":"onnx","state":"not_installed","bytes_on_disk":0,"declared_bytes":135390915,"licence":"MIT","device":true},
        {"id":"prompt-guard","label":"Prompt guard","tier":"tiny","task":"nlp/prompt-guard","runtime":"builtin","state":"disabled","declared_bytes":0,"licence":"own","device":true},
        {"id":"bge-m3","label":"BGE-M3","tier":"lite","task":"nlp/embed","runtime":"proxy","state":"ready","declared_bytes":0,"licence":"MIT","device":false}]}""")

    private fun page(tier: String, device: Map<String, String> = emptyMap(), installed: (String) -> Boolean = { false }) =
        Specialists.page(tier, catalog, experts, device, installed)
    private fun all(installed: (String) -> Boolean = { false }) = page(Specialists.LITE, installed = installed) + page(Specialists.TINY, installed = installed)

    private fun formerIds(vararg keys: String) = keys.flatMap { k -> pages.getJSONArray(k).let { a -> (0 until a.length()).map { a.getString(it) } } }

    @Test fun everyRowOfTheFormerPagesIsOnItsTiersPage() {
        val lite = page(Specialists.LITE).map { it.id }.toSet()
        val tiny = page(Specialists.TINY).map { it.id }.toSet()
        assertEquals(emptyList<String>(), formerIds("store_lite_ml", "store_build_time", "si_lite", "c3_lite").filter { it !in lite })
        assertEquals(emptyList<String>(), formerIds("store_tiny_ml", "si_tiny", "c3_tiny").filter { it !in tiny })
        assertEquals(38, lite.size + tiny.size)
    }

    @Test fun everyStoreRowIsHereUnchanged() {
        val rows = all().associateBy { it.id }
        assertEquals(24, parity.length())
        for (i in 0 until parity.length()) {
            val p = parity.getJSONObject(i)
            val r = rows.getValue(p.getString("id"))
            assertEquals(r.id, p.getString("label"), r.label)
            assertEquals(r.id, p.getString("description"), r.description)
            assertEquals(r.id, p.getBoolean("installable"), r.installable)
            assertEquals(r.id, p.getString("group"), r.group)
        }
        assertEquals(22, rows.values.count { it.state == Specialists.State.REFERENCE })
        assertEquals(6, rows.values.count { it.state == Specialists.State.COMPILED_IN && it.apps.isNotEmpty() })
    }

    @Test fun theTwoRealLibsShowWhetherTheyAreInstalled() {
        val rows = page(Specialists.LITE) { it == "com.diegonmarcos.cloudlib.mllimagemlkit" }
        val mlkit = rows.single { it.id == "lib-ml-l-image-mlkit" }
        assertEquals(Specialists.State.INSTALLED, mlkit.state)
        assertEquals("Cloud-Lib-Ml-L-Image-Mlkit.apk", mlkit.asset)
        assertEquals(Specialists.State.NOT_INSTALLED, rows.single { it.id == "lib-ml-l-sound-yamnet" }.state)
    }

    @Test fun gatewayRowsAreTheDeviceExpertsWithTheirRealState() {
        val g = Specialists.gatewayRows(experts)
        assertEquals(listOf("lang-detect", "e5-small", "prompt-guard"), g.map { it.id })
        assertEquals(Specialists.State.GATEWAY_READY, g[0].state)
        assertEquals(Specialists.State.GATEWAY_MISSING, g[1].state)
        assertEquals(Specialists.State.DISABLED, g[2].state)
        assertEquals(135390915L, g[1].bytes)
        assertTrue(g[1].installable)
        assertTrue(!g[0].installable)
        assertEquals(emptyList<Specialists.Row>(), Specialists.gatewayRows(null))
    }

    @Test fun aGatewayOnlyExpertOpensOnTheGatewayAndAnUnaskedOneSaysSo() {
        val bge = page(Specialists.LITE).single { it.id == "bge-m3" }
        assertEquals(Specialists.State.GATEWAY_READY, bge.state)
        assertEquals("gateway", bge.runsOn)
        assertEquals(Specialists.ACTION_OPEN, Specialists.action(bge, emptyMap()))
        assertEquals(Specialists.State.GATEWAY_UNKNOWN, page(Specialists.LITE).single { it.id == "bge-reranker" }.state)
        // Gateway down and nothing kept, or no catalogue: nothing is lost that is known.
        assertEquals(38, listOf(Specialists.LITE, Specialists.TINY).sumOf { Specialists.page(it, catalog, null) { false }.size })
        assertEquals(listOf("e5-small"), Specialists.page(Specialists.LITE, null, experts) { false }.map { it.id })
    }

    @Test fun theFiltersAndGroups() {
        val lite = page(Specialists.LITE) { it == "com.diegonmarcos.cloudlib.mllimagemlkit" }
        fun ids(f: Specialists.Filter, up: Set<String> = emptySet()) = Specialists.filter(lite, f, up).map { it.id }
        assertEquals(lite.size, ids(Specialists.Filter.ALL).size)
        assertEquals(listOf("lib-ml-l-image-mlkit"), ids(Specialists.Filter.INSTALLED))
        assertEquals(listOf("lib-ml-l-sound-yamnet"), ids(Specialists.Filter.UPDATES, setOf("lib-ml-l-sound-yamnet")))
        assertEquals(listOf("e5-small", "lib-ml-l-sound-yamnet"), ids(Specialists.Filter.MISSING))
        assertEquals(listOf("e5-small", "bge-m3", "bge-reranker"), ids(Specialists.Filter.GATEWAY))
        assertEquals(2, ids(Specialists.Filter.LOCAL).size)
        assertEquals(6, ids(Specialists.Filter.BUILD_TIME).size)
        assertEquals(13, ids(Specialists.Filter.REFERENCE).size)
        val g = Specialists.groups(catalog, lite)
        assertEquals(listOf("Image", "Sound", "Voice", "Text", "Tabular", MlCatalog.BUILD_TIME_GROUP), g.map { it.first })
        assertEquals("no row is dropped by grouping", lite.map { it.id }.toSet(), g.flatMap { it.second }.map { it.id }.toSet())
    }

    /** The pipeline's choices: only the fleet libs are installed, downloaded or updated, and the quota refuses what does not fit. */
    @Test fun theInstallPipelineTakesOnlyTheFleetLibs() {
        val absent = all()
        val libs = listOf("lib-ml-l-image-mlkit", "lib-ml-l-sound-yamnet")
        assertEquals(libs, MlLibs.missing(absent).map { it.id })
        assertEquals(libs, MlLibs.downloadable(absent, emptySet()).map { it.id })
        val present = all { true }
        assertEquals(emptyList<String>(), MlLibs.missing(present).map { it.id })
        assertEquals(listOf("lib-ml-l-sound-yamnet"), MlLibs.updatable(present, setOf("lib-ml-l-sound-yamnet", "lib-ml-t-text-cld3", "ml-l-sound")).map { it.id })
        assertEquals("", MlLibs.overQuota("x", 100, 100, 200))
        assertTrue(MlLibs.overQuota("x", 101, 100, 200).contains("quota"))
    }

    @Test fun thePagesComeRightAfterTasksAndJoinTheGroup() {
        val bj = JSONObject(File("../build.json").readText())
        val secs = bj.getJSONObject("ui").getJSONArray("sections")
        val models = (0 until secs.length()).map { secs.getJSONObject(it) }.single { it.getString("id") == Decl.SECTION_MODELS }
        val pages = models.getJSONArray("pages").let { a -> (0 until a.length()).map { a.getJSONObject(it).getString("id") } }
        assertEquals(listOf(Decl.PAGE_TOOLS_PICKERS, Decl.PAGE_TOOLS_MODELS, Decl.PAGE_TOOLS_TASKS, Decl.PAGE_SPECIALISTS_LITE, Decl.PAGE_SPECIALISTS_TINY, "apis", Decl.PAGE_ROUTER), pages)
        val group = models.getJSONArray("groups").let { a -> (0 until a.length()).map { a.getJSONObject(it) } }.single { it.getString("id") == "agents_models_tasks" }
        assertEquals(JSONArray(listOf(Decl.PAGE_TOOLS_PICKERS, Decl.PAGE_TOOLS_MODELS, Decl.PAGE_TOOLS_TASKS, Decl.PAGE_SPECIALISTS_LITE, Decl.PAGE_SPECIALISTS_TINY)).toString(), group.getJSONArray("pages").toString())
    }

    /** The parity check cannot pass vacuously: a planted loss is seen. */
    @Test fun aPlantedLossIsCaught() {
        val planted = MlCatalog(catalog.categories, catalog.endpoints, catalog.rows.filter { it.id != "lib-ml-t-text-cld3" })
        val ids = Specialists.page(Specialists.TINY, planted, experts) { false }.map { it.id }
        assertEquals(listOf("lib-ml-t-text-cld3"), formerIds("store_tiny_ml").filter { it !in ids })
    }

    /** #2217 A3 the phone's own state wins over the gateway's, and the page offers the matching action. */
    @Test fun thePhonesStateAndActions() {
        val device = mapOf("e5-small" to "installed", "prompt-guard" to "not_installed", "lang-detect" to "ready")
        val g = Specialists.gatewayRows(experts, device).associateBy { it.id }
        assertEquals(Specialists.State.INSTALLED, g.getValue("e5-small").state)
        assertEquals(Specialists.State.INSTALLED, g.getValue("lang-detect").state)
        assertEquals(Specialists.State.DISABLED, g.getValue("prompt-guard").state)
        assertEquals(Specialists.ACTION_REMOVE, Specialists.action(g.getValue("e5-small"), device))
        assertEquals(Specialists.ACTION_INSTALL, Specialists.action(g.getValue("e5-small"), emptyMap()))
        assertEquals(Specialists.ACTION_INSTALL, Specialists.action(g.getValue("prompt-guard"), device))
        assertEquals(null, Specialists.action(g.getValue("prompt-guard"), mapOf("prompt-guard" to "ready")))
        assertEquals(null, Specialists.action(g.getValue("lang-detect"), device))
        // #2217 A3 the two lib APKs: Install when absent, Update only when a newer release is known, nothing when current;
        // the reference and build-time rows never get an action.
        val absent = all()
        val libs = setOf("lib-ml-l-image-mlkit", "lib-ml-l-sound-yamnet")
        assertEquals(libs, absent.filter { it.source == "store" && Specialists.action(it, device) == Specialists.ACTION_INSTALL }.map { it.id }.toSet())
        assertTrue(absent.filter { it.source != "gateway" && it.id !in libs }.all { Specialists.action(it, device, libs) == null })
        val present = all { true }.associateBy { it.id }
        assertEquals(null, Specialists.action(present.getValue("lib-ml-l-image-mlkit"), device))
        assertEquals(Specialists.ACTION_UPDATE, Specialists.action(present.getValue("lib-ml-l-image-mlkit"), device, setOf("lib-ml-l-image-mlkit")))
        assertEquals(null, Specialists.action(present.getValue("lib-ml-l-sound-yamnet"), device, setOf("lib-ml-l-image-mlkit")))
    }

    @Test fun sizesPrintAsTheStorePrintsThem() {
        assertEquals("", Specialists.size(null))
        assertEquals("0", Specialists.size(0))
        assertEquals("129.1 MB", Specialists.size(135390915))
        assertEquals("2 KB", Specialists.size(2048))
    }
}
