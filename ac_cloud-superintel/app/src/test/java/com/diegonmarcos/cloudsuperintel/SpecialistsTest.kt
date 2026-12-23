package com.diegonmarcos.cloudsuperintel

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * #2217 slice A3: Models > Specialists Lite / Tiny. The Store's 24 Lite-ML / Tiny-ML rows are all here with the Store's
 * label, description and installable flag (store-ml-parity.json, the A6 gate), the gateway's device experts are merged
 * first, the states are the real ones, and the pages are declared after Tasks.
 */
class SpecialistsTest {
    private val fleet = JSONObject(File("../../aa_cloud-superapp/data/constellation-fleet.json").readText())
    private val parity = JSONObject(File("../test/fixtures/store-ml-parity.json").readText()).getJSONArray("rows")
    private val experts = JSONObject("""{"experts":[
        {"id":"lang-detect","label":"Language detection","tier":"tiny","task":"nlp/lang-detect","runtime":"builtin","state":"ready","bytes_on_disk":0,"declared_bytes":0,"licence":"MIT","device":true},
        {"id":"e5-small","label":"Multilingual E5 small","tier":"lite","task":"nlp/embed","runtime":"onnx","state":"not_installed","bytes_on_disk":0,"declared_bytes":135390915,"licence":"MIT","device":true},
        {"id":"prompt-guard","label":"Prompt guard","tier":"tiny","task":"nlp/prompt-guard","runtime":"builtin","state":"disabled","declared_bytes":0,"licence":"own","device":true},
        {"id":"bge-m3","label":"BGE-M3","tier":"lite","task":"nlp/embed","runtime":"proxy","state":"ready","declared_bytes":0,"licence":"MIT","device":false}]}""")

    @Test fun everyStoreRowIsHereUnchanged() {
        val rows = Specialists.storeRows(fleet) { false }
        assertEquals(24, parity.length())
        assertEquals("the same rows in the Store's order", (0 until parity.length()).map { parity.getJSONObject(it).getString("id") }, rows.map { it.id })
        for (i in 0 until parity.length()) {
            val p = parity.getJSONObject(i)
            val r = rows[i]
            assertEquals(p.getString("id"), p.getString("label"), r.label)
            assertEquals(p.getString("id"), p.getString("description"), r.description)
            assertEquals(p.getString("id"), p.getBoolean("installable"), r.installable)
            assertEquals(p.getString("id"), p.getString("group"), r.group)
        }
        assertEquals(15, rows.count { it.tier == Specialists.LITE })
        assertEquals(9, rows.count { it.tier == Specialists.TINY })
        assertEquals(22, rows.count { it.state == Specialists.State.REFERENCE })
    }

    @Test fun theTwoRealLibsShowWhetherTheyAreInstalled() {
        val pkgs = setOf("com.diegonmarcos.cloudlib.mllimagemlkit")
        val rows = Specialists.storeRows(fleet) { it in pkgs }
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

    @Test fun eachPageIsOneTierGatewayFirstThenStore() {
        val lite = Specialists.page(Specialists.LITE, experts, fleet) { false }
        val tiny = Specialists.page(Specialists.TINY, experts, fleet) { false }
        assertEquals("e5-small", lite.first().id)
        assertEquals(16, lite.size)
        assertEquals(listOf("lang-detect", "prompt-guard"), tiny.take(2).map { it.id })
        assertEquals(11, tiny.size)
        assertTrue(lite.all { it.tier == Specialists.LITE } && tiny.all { it.tier == Specialists.TINY })
        // Gateway down and nothing kept: the Store rows are still all listed.
        assertEquals(15, Specialists.page(Specialists.LITE, null, fleet) { false }.size)
    }

    @Test fun thePagesComeRightAfterTasksAndJoinTheGroup() {
        val bj = JSONObject(File("../build.json").readText())
        val secs = bj.getJSONObject("ui").getJSONArray("sections")
        val models = (0 until secs.length()).map { secs.getJSONObject(it) }.single { it.getString("id") == Decl.SECTION_MODELS }
        val pages = models.getJSONArray("pages").let { a -> (0 until a.length()).map { a.getJSONObject(it).getString("id") } }
        assertEquals(listOf(Decl.PAGE_TOOLS_PICKERS, Decl.PAGE_TOOLS_MODELS, Decl.PAGE_TOOLS_TASKS, Decl.PAGE_SPECIALISTS_LITE, Decl.PAGE_SPECIALISTS_TINY, "apis"), pages)
        val group = models.getJSONArray("groups").let { a -> (0 until a.length()).map { a.getJSONObject(it) } }.single { it.getString("id") == "agents_models_tasks" }
        assertEquals(JSONArray(listOf(Decl.PAGE_TOOLS_PICKERS, Decl.PAGE_TOOLS_MODELS, Decl.PAGE_TOOLS_TASKS, Decl.PAGE_SPECIALISTS_LITE, Decl.PAGE_SPECIALISTS_TINY)).toString(), group.getJSONArray("pages").toString())
    }

    /** The parity check cannot pass vacuously: a planted loss is seen. */
    @Test fun aPlantedLossIsCaught() {
        val planted = JSONObject(fleet.toString())
        val g = planted.getJSONArray("groups")
        for (i in 0 until g.length()) if (g.getJSONObject(i).getString("id") == "libs-t-ml") g.getJSONObject(i).getJSONArray("members").remove(0)
        assertEquals(23, Specialists.storeRows(planted) { false }.size)
        val cat = planted.getJSONArray("catalogue")
        for (i in 0 until cat.length()) if (cat.getJSONObject(i).getString("id") == "lib-ml-t-text-cld3") cat.getJSONObject(i).put("label", "changed")
        assertTrue(Specialists.storeRows(planted) { false }.single { it.id == "lib-ml-t-text-cld3" }.label == "changed")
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
        // #2217 A3 the Store's two lib APKs: Install when absent, Update only when a newer release is known, nothing when
        // current; the 22 reference rows never get an action.
        val absent = Specialists.storeRows(fleet) { false }
        val libs = setOf("lib-ml-l-image-mlkit", "lib-ml-l-sound-yamnet")
        assertEquals(libs, absent.filter { Specialists.action(it, device) == Specialists.ACTION_INSTALL }.map { it.id }.toSet())
        assertTrue(absent.filter { it.id !in libs }.all { Specialists.action(it, device) == null })
        val present = Specialists.storeRows(fleet) { true }.associateBy { it.id }
        assertEquals(null, Specialists.action(present.getValue("lib-ml-l-image-mlkit"), device))
        assertEquals(Specialists.ACTION_UPDATE, Specialists.action(present.getValue("lib-ml-l-image-mlkit"), device, setOf("lib-ml-l-image-mlkit")))
        assertEquals(null, Specialists.action(present.getValue("lib-ml-l-sound-yamnet"), device, setOf("lib-ml-l-image-mlkit")))
        assertTrue(present.values.filter { it.id !in libs }.all { Specialists.action(it, device, libs) == null })
        assertEquals(Specialists.State.INSTALLED, Specialists.page(Specialists.LITE, experts, fleet, device) { false }.first().state)
    }

    @Test fun sizesPrintAsTheStorePrintsThem() {
        assertEquals("", Specialists.size(null))
        assertEquals("0", Specialists.size(0))
        assertEquals("129.1 MB", Specialists.size(135390915))
        assertEquals("2 KB", Specialists.size(2048))
    }
}
