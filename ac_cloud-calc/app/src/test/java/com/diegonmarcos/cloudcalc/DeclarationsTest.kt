package com.diegonmarcos.cloudcalc

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File

/**
 * The parser the phone runs, over THIS repository's build.json::ui (the test runs from app/), and
 * the per-mode declaration rules every renderer relies on.
 */
@RunWith(RobolectricTestRunner::class)
class DeclarationsTest {
    private val ui = JSONObject(File("../build.json").readText()).getJSONObject("ui")
    // #868 the navigation: ui.bottom_nav + ui.sections (with `pages`) + ui.default_section.
    private val nav = Declarations.parseNav(
        ui.getJSONArray("sections").toString(),
        (0 until ui.getJSONArray("bottom_nav").length()).joinToString(",") { ui.getJSONArray("bottom_nav").getString(it) },
        ui.getString("default_section"),
    )
    private val tabs = Declarations.tabsIn(nav)
    private val modes = Declarations.parseModes(undoc(ui.getJSONArray("modes")).toString())

    /** #1409 app/build.gradle drops `_doc*` keys before baking; the on-disk declaration is compared the same way. */
    private fun undoc(o: Any?): Any? = when (o) {
        is JSONObject -> JSONObject().also { r -> o.keys().forEach { k -> if (!k.startsWith("_doc")) r.put(k, undoc(o.get(k))) } }
        is org.json.JSONArray -> org.json.JSONArray().also { r -> (0 until o.length()).forEach { r.put(undoc(o.get(it))) } }
        else -> o
    }

    /** The parser keeps the declaration's key order in the JSON texts it passes on; this side's input came through org.json, which does not. */
    private fun canonical(m: Declarations.Mode) =
        m.copy(options = JSONObject(m.options).toString(), clock = JSONObject(m.clock).toString(), spec = JSONObject(m.spec).toString())

    @Test fun `the declaration parses and matches what gradle baked`() {
        assertEquals(tabs, Declarations.tabs)
        assertEquals(modes.map(::canonical), Declarations.modes.map(::canonical))
        assertTrue(tabs.any { it.id == Declarations.defaultTab })
    }

    @Test fun `sections parse, match what gradle baked, and every page sits in one`() {
        val sections = Declarations.sectionsOf(nav)
        assertEquals(sections, Declarations.sections)
        assertEquals("the island is the declared bottom_nav, at most five", listOf("calculator", "sheet", "measure", "toolkit"), sections.map { it.id })
        assertTrue(sections.size <= 5)
        assertEquals(sections.size, sections.map { it.id }.toSet().size)
        tabs.forEach { t -> assertTrue("tab ${t.id} names section ${t.section}", nav.sections.any { it.id == t.section }) }
        nav.sections.forEach { s -> assertTrue("section ${s.id} has no tab", tabs.any { it.section == s.id }) }
        assertEquals(sections.first { s -> s.id == Declarations.sectionOf(Declarations.defaultTab) }.id, Declarations.sectionOf(Declarations.defaultTab))
        assertEquals(sections.first().id, Declarations.sectionOf("no-such-tab"))
    }

    @Test fun `the bar reads Calc, Sheet, Measure, Tools, Home is in the first row and Configs is off the bar`() {
        assertEquals(listOf("Calc", "Sheet", "Measure", "Tools"), Declarations.sections.map { it.label })
        assertEquals("Home is a declared section off the bar", "Home", Declarations.nav.section("home")?.label)
        val configs = Declarations.configsTab
        assertEquals("configs", configs?.id)
        assertTrue("Configs is not on the bar", Declarations.sections.none { it.id == configs?.section })
        assertEquals(listOf("jev_token", "jev_routing", "jev_models", "jev_test", "image_route", "configs_calc", "configs_general", "configs_notifications", "configs_agents", "configs_cache", "configs_permissions", "configs_logcat", "configs_xray", "configs_remote", "configs_about"), Declarations.modesOf("configs").map { it.id })
        // #1852 the strip ends with the shared tabs, in the exact owner order, the "|" before the first of the six (General)
        val strip = com.diegonmarcos.cloudcalc.ui.ConfigsTail.order("configs", Declarations.modesOf("configs"))
        assertEquals(listOf("fleet_general", "fleet_notifications", "fleet_agents", "fleet_cache", "fleet_perms", "fleet_logcat", "fleet_xray", "fleet_remote", "fleet_about"), strip.takeLast(9).map { it.kind })   // #2031 Cache & Data right before Perms
        assertEquals(listOf("jev_token", "jev_routing", "jev_models", "jev_test", "image_route", "configs_calc"), strip.take(6).map { it.id })   // the own modes come first (#2240 Calc)
        assertEquals("configs_general", com.diegonmarcos.cloudcalc.ui.ConfigsTail.separatorBefore("configs", strip))
        assertTrue("no tab was lost", Declarations.modesOf("configs").all { m -> strip.any { it.id == m.id } })
    }

    @Test fun `the jev block parses, validates, and is what gradle baked`() {
        val jev = JSONObject(File("../build.json").readText()).getJSONObject("jev")
        val cfg = com.diegonmarcos.cloudcalc.jev.JevConfig.parse(jev.toString())
        assertEquals(cfg, com.diegonmarcos.cloudcalc.decide.JevStore.defaults)
        assertEquals(emptyList<String>(), com.diegonmarcos.cloudcalc.decide.JevStore.appErrors(cfg))
    }

    @Test fun `the sound block parses, is what gradle baked, and its defaults pass its own guard`() {
        val c = com.diegonmarcos.cloudcalc.audio.SoundDecl.parse(JSONObject(File("../build.json").readText()).getJSONObject("sound").toString())
        assertEquals(c, com.diegonmarcos.cloudcalc.audio.SoundDecl.config)
        val a = c.analysis
        assertTrue("frame ${a.frame}", a.frame > 0 && (a.frame and (a.frame - 1)) == 0)
        assertTrue(a.hop in 1..a.frame && a.block in 1..a.frame)
        assertTrue(a.fmin > 0 && a.fmax > a.fmin && a.fmax < c.sampleRate / 2.0)
        assertTrue(a.silenceDb < 0 && a.gateDb > 0 && a.yinThreshold in 0.0..1.0)
        assertTrue(c.a4Hz > 0 && c.temperatureC > -273.15 && c.recordMs in 100..c.maxRecordMs)
        assertTrue(c.history.bands > 0 && c.history.rows > 0 && c.history.maxWavSeconds > 0)
        val g = com.diegonmarcos.cloudcalc.sound.Generator.guard(c.generatorDefaults, c.limits, c.sampleRate, 0.0)
        assertEquals("the declared defaults are already safe: ${g.notes}", emptyList<String>(), g.notes)
    }

    @Test fun `every tab has a mode and every mode has a tab`() {
        tabs.forEach { t -> assertTrue("tab ${t.id} has no mode", modes.any { it.tab == t.id }) }
        modes.forEach { m -> assertTrue("mode ${m.id} names tab ${m.tab}", tabs.any { it.id == m.tab }) }
        assertEquals(modes.size, modes.map { it.id }.toSet().size)
    }

    @Test fun `each kind carries what its renderer reads`() {
        modes.forEach { m ->
            when (m.kind) {
                "expression" -> assertTrue("${m.id}: no keys", m.keys.isNotEmpty() && m.keys.all { r -> r.all { it.label.isNotBlank() } })
                "catalog" -> assertTrue("${m.id}: no catalog", m.catalog.isNotEmpty())
                "converter" -> assertTrue("${m.id}: no categories", m.categories.isNotEmpty() && (m.defaults["category"] ?: m.categories.first()) in m.categories)
                // Network / Data: every chip is a declared unit set or the transfer chip, every pair is in its set.
                "data_converter" -> {
                    assertEquals("${m.id}: chips", m.unitSets.map { it.category } + listOfNotNull(m.transfer?.category), m.categories)
                    assertTrue("${m.id}: default category", (m.defaults["category"] ?: m.categories.first()) in m.categories)
                    m.unitSets.forEach { u ->
                        assertTrue("${m.id}/${u.category}: ${u.from} -> ${u.to}", u.unit(u.from) != null && u.unit(u.to) != null)
                        assertTrue("${m.id}/${u.category}: factors", u.units.all { it.factor.signum() > 0 })
                    }
                    m.unitSets.firstOrNull { it.category == m.defaults["category"] }?.let { u ->
                        assertTrue("${m.id}: default pair", u.unit(m.defaults["from"].orEmpty()) != null && u.unit(m.defaults["to"].orEmpty()) != null)
                    }
                }
                "nutrition" -> assertEquals("${m.id}: chapters", 4, m.categories.size)
                "form" -> assertTrue("${m.id}: no forms", m.forms.isNotEmpty())
                "plot" -> assertTrue("${m.id}: bad range", m.plot != null && m.plot!!.xmax > m.plot!!.xmin && m.plot!!.steps > 0)
                "meter" -> m.meter!!.let { assertTrue("${m.id}: fft ${it.fftSize}", it.fftSize > 0 && (it.fftSize and (it.fftSize - 1)) == 0) }
                "history" -> assertTrue(m.historyMax > 0)
                // #768 the Clock kinds: what CalcClockHost hands libs:clock-tools must be there and make sense.
                "worldclock" -> JSONObject(m.clock).getJSONArray("zones").let { z ->
                    assertTrue("${m.id}: no zones", z.length() > 0)
                    (0 until z.length()).forEach { java.time.ZoneId.of(z.getString(it)) }
                }
                "alarms" -> JSONObject(m.clock).let { c ->
                    val choices = c.getJSONArray("snooze_choices").let { a -> (0 until a.length()).map { a.getInt(it) } }
                    assertTrue("${m.id}: snooze_default not a choice", c.getInt("snooze_default") in choices)
                    assertTrue(c.getInt("ring_minutes") > 0)
                }
                "timers" -> JSONObject(m.clock).getJSONArray("presets").let { a ->
                    assertTrue(a.length() > 0)
                    (0 until a.length()).forEach { assertTrue(a.getLong(it) > 0) }
                }
                "interval" -> JSONObject(m.clock).getJSONArray("presets").let { a ->
                    assertTrue(a.length() > 0)
                    (0 until a.length()).map { a.getJSONObject(it) }.forEach { p -> assertTrue(p.getLong("work") > 0 && p.getInt("rounds") > 0) }
                }
                "bedtime" -> JSONObject(m.clock).let { c ->
                    assertTrue(c.getJSONArray("sleep_choices").length() > 0)
                    assertTrue("${m.id}: bedtime_default", com.diegonmarcos.clocktools.ClockLogic.parseTime(c.getString("bedtime_default")) != null)
                }
                // #1970 the Pomodoro's declared lengths: what ClockConfig.parse hands the page, unclamped
                "pomodoro" -> JSONObject(m.clock).let { c ->
                    assertEquals(listOf(25, 5, 15, 4), listOf(c.getInt("work"), c.getInt("short_break"), c.getInt("long_break"), c.getInt("long_every")))
                    assertEquals(com.diegonmarcos.clocktools.Pomodoro(), com.diegonmarcos.clocktools.ClockConfig.parse(mapOf("pomodoro" to m.clock)).pomodoro)
                }
            }
        }
    }

    @Test fun `Clock moved from Measure to Toolkit and the new pages' modes carry what their renderers read`() {
        assertEquals(listOf("sensors", "phone", "camera", "wifi", "bluetooth", "nfc", "lfrfid", "sensors_inbuilt", "sensors_connected"), Declarations.tabsOf("measure").map { it.id })
        assertEquals(listOf("light", "recorder", "tracker", "clock"), Declarations.tabsOf("toolkit").map { it.id })
        assertEquals(listOf("home"), Declarations.tabsOf("home").map { it.id })
        // #1987 Tools > Clock keeps only the World clock (an owner-named removal; the other pages are Cloud Tasks')
        assertEquals("Calc's clock modes are ClockSubpages.CALC", com.diegonmarcos.clocktools.ClockSubpages.CALC, Declarations.modesOf("clock").map { it.id })
        fun spec(id: String) = JSONObject(Declarations.mode(id)!!.spec)
        // the Sensors page: every sensor group has its mode, and every tool mode names real sensors
        val catalog = com.diegonmarcos.cloudcalc.sensors.SensorDecl.catalog
        val shown = modes.filter { it.kind == "sensor_group" }.map { JSONObject(it.spec).getString("group") }.toSet()
        assertEquals(catalog.groups().toSet(), shown)
        listOf("gravity", "accelerometer", "field").forEach { assertTrue("compass $it", catalog.sensor(spec("sx_compass").getString(it)) != null) }
        assertTrue(catalog.sensor(spec("sx_seismo").getString("sensor")) != null)
        assertTrue(catalog.sensor(spec("sx_metal").getString("sensor")) != null)
        listOf("sx_compass" to "band", "sx_seismo" to "band", "sx_metal" to "band").forEach { (id, k) -> assertTrue("$id band", spec(id).getString(k) in catalog.bands) }
        assertTrue(spec("sx_seismo").getInt("window") > 1)
        assertTrue(spec("sx_metal").getInt("baseline_samples") > 1)
        assertEquals(listOf("mm", "in"), spec("sx_ruler").getJSONArray("units").let { a -> (0 until a.length()).map { a.getString(it) } })
        // Toolkit
        spec("recorder").let { assertTrue(it.getInt("sample_rate") >= 8000 && it.getInt("max_minutes") > 0 && it.getString("dir").isNotBlank()) }
        spec("tracker").let { t ->
            assertEquals("nav", t.getString("fleet"))
            assertEquals("shortcut_action", t.getString("extra"))
            assertTrue((0 until t.getJSONArray("pages").length()).all { t.getJSONArray("pages").getJSONObject(it).getString("target").startsWith("page:tracker/") })
        }
        assertEquals("a mode without a spec parses to an empty object", "{}", Declarations.mode("standard")!!.spec)
    }

    @Test fun `every tracker deep link is one Cloud Navigation declares`() {
        val nav = File("../../ac_cloud-nav/build.json")
        if (!nav.exists()) return   // the repository's other apps are not part of this app's checkout
        val pages = JSONObject(nav.readText()).getJSONObject("ui").getJSONArray("sections").let { a ->
            (0 until a.length()).map { a.getJSONObject(it) }.first { it.getString("id") == "tracker" }.getJSONArray("pages")
        }.let { p -> (0 until p.length()).map { p.getJSONObject(it).getString("id") } }
        val links = JSONObject(Declarations.mode("tracker")!!.spec).getJSONArray("pages")
        (0 until links.length()).map { links.getJSONObject(it).getString("target").removePrefix("page:tracker/") }.forEach { assertTrue("Cloud Navigation has no Tracker page $it", it in pages) }
    }

    @Test fun `every expression keypad can evaluate and clear`() {
        modes.filter { it.kind == "expression" }.forEach { m ->
            val actions = m.keys.flatten().mapNotNull { it.action }.toSet()
            assertTrue("${m.id} has no = key", Declarations.Action.EVALUATE in actions)
            assertTrue("${m.id} has no AC key", Declarations.Action.CLEAR in actions)
        }
    }

    @Test fun `every form expression names only its own fields`() {
        modes.flatMap { it.forms }.forEach { f ->
            val ids = f.fields.map { it.id }.toSet()
            f.outputs.filter { it.calc.isEmpty() }.forEach { o ->
                val named = Logic.templateFields(o.expr)
                assertFalse("${f.id}/${o.label} names nothing", named.isEmpty())
                assertTrue("${f.id}/${o.label} names ${named - ids}", ids.containsAll(named))
            }
        }
    }

    @Test fun `choice rows set a real engine option`() {
        val keys = setOf("in_base", "out_base", "angle", "approx", "precision")
        modes.flatMap { it.angleChoices + it.baseChoices + it.showBases }.forEach { assertTrue(it.key, it.key in keys) }
    }

    @Test fun `a choice row starts on the option its mode really sets`() {
        modes.forEach { m ->
            (m.angleChoices + m.baseChoices).groupBy { it.key }.forEach { (key, row) ->
                val v = Logic.optionValue(m.options, key, Int.MIN_VALUE)
                assertTrue("${m.id}: options set $key=$v, which no chip shows", row.any { it.value == v })
            }
        }
    }

    // ── #1893 Home and the hierarchy ──────────────────────────────────────────

    private val hier = Declarations.hierarchyIn(undoc(ui.getJSONArray("sections")).toString())

    /** The page set of the app before #1893 (ui.sections of the previous build.json), AI being the one page the owner ordered deleted. */
    private val pagesBefore = listOf(
        "calc", "latex", "convert", "history", "datetime", "sound", "finance", "graph", "sheet", "ai", "ask",
        "sensors", "phone", "camera", "wifi", "bluetooth", "nfc", "lfrfid", "light", "recorder", "tracker", "clock", "configs",
    )

    @Test fun `the hierarchy model equals the declared tree and what gradle baked`() {
        assertEquals(hier, Declarations.hierarchy)
        assertEquals(listOf("Calculations", "Toolkit"), hier.map { it.label })
        assertEquals(listOf("Calc", "Sheet"), hier[0].children.map { it.label })
        assertEquals(listOf("Measure", "Tools"), hier[1].children.map { it.label })
        assertEquals(listOf("Sound", "Camera", "Wireless", "Sensors"), hier[1].children[0].children.map { it.label })
        assertEquals(listOf("wifi", "bluetooth", "nfc", "lfrfid"), hier[1].children[0].children[2].pages)
        assertEquals(listOf("light", "recorder", "tracker", "clock"), hier[1].children[1].pages)
    }

    @Test fun `Home lists every tool exactly once and nothing else`() {
        val listed = hier.flatMap { it.allPages() }
        assertEquals("a tool appears twice on Home", listed.size, listed.toSet().size)
        val tools = tabs.map { it.id }.filter { it != "home" && it != "configs" }
        assertEquals(tools.toSet(), listed.toSet())
        listed.forEach { assertTrue("Home lists $it, which is no page", tabs.any { t -> t.id == it }) }
    }

    @Test fun `the navigation follows the hierarchy section by section`() {
        fun walk(n: Declarations.HNode, section: String?, out: MutableList<Pair<String, String>>) {
            val sec = section ?: ""
            n.pages.forEach { out += it to sec }
            n.children.forEach { walk(it, sec, out) }
        }
        val declared = mutableListOf<Pair<String, String>>()
        val sectionOf = mapOf("calc" to "calculator", "sheet" to "sheet", "measure" to "measure", "tools" to "toolkit")
        hier.forEach { top -> top.children.forEach { c -> walk(c, sectionOf.getValue(c.id), declared) } }
        declared.forEach { (page, section) -> assertEquals("page $page sits in section $section", section, Declarations.sectionOf(page)) }
        assertEquals(listOf("sensors", "camera", "phone", "wifi", "bluetooth", "nfc", "lfrfid", "sensors_inbuilt", "sensors_connected"), nav.section("measure")!!.rowGroups().flatMap { g -> g.pages.map { it.id } })
        assertEquals(listOf("Measure", "Wireless", "Sensors"), nav.section("measure")!!.rowGroups().map { it.label })
    }

    // ── #1909 the nested Home tree ───────────────────────────────────────────

    private val tree = Declarations.homeTreeOf(hier, tabs, modes)

    /** The declared leaf set: every mode of a several-mode page, the page itself for a one-mode page; Home and Configs are no tools. */
    private fun declaredLeaves(): List<String> = tabs.map { it.id }.filter { it != "home" && it != "configs" }.flatMap { p ->
        val ms = modes.filter { it.tab == p }
        if (ms.size <= 1) listOf(p) else ms.map { "$p:${it.id}" }
    }

    /** Problems of [t] against the declarations: a declared leaf missing or drawn twice, a leaf nobody declared. */
    private fun leafProblems(t: List<Declarations.HomeGroup>): List<String> {
        val drawn = t.flatMap { it.leaves() }.map { it.id }
        val want = declaredLeaves()
        return want.filter { w -> drawn.count { it == w } != 1 }.map { "leaf $it not exactly once" } + drawn.filter { it !in want }.map { "undeclared leaf $it" }
    }

    /** Problems of [t] against the Home before #1909: every old tile (page id, label) is still a tile, a heading or a mode-tile's page. */
    private fun parityProblems(t: List<Declarations.HomeGroup>): List<String> {
        val old = listOf(
            "calc" to "Calc", "latex" to "LaTeX", "convert" to "Convert", "history" to "History", "datetime" to "Time & Date", "sound" to "Sound",
            "finance" to "Finance", "graph" to "Graph", "ask" to "Ask Jev", "sheet" to "Sheet", "sensors" to "Sound", "camera" to "Camera",
            "wifi" to "WiFi", "bluetooth" to "Bluetooth", "nfc" to "NFC", "lfrfid" to "LF-RFID-Tags", "phone" to "Sensors",
            "light" to "Light", "recorder" to "Voice Recorder", "tracker" to "Tracker", "clock" to "Clock",
        )
        val leaves = t.flatMap { it.leaves() }
        fun heads(g: Declarations.HomeGroup): List<String> = listOf(g.label) + g.items.filterIsInstance<Declarations.HomeGroup>().flatMap(::heads)
        val words = leaves.map { it.label } + t.flatMap(::heads)
        return old.filter { (page, label) -> leaves.none { it.page == page } || label !in words }.map { "old tile $it lost" }
    }

    private fun walk(g: Declarations.HomeGroup, depth: Int, out: MutableList<Pair<String, Int>>) {
        out += g.id to depth
        g.items.filterIsInstance<Declarations.HomeGroup>().forEach { walk(it, depth + 1, out) }
    }

    @Test fun `every declared leaf page appears exactly once on Home`() {
        assertEquals(emptyList<String>(), leafProblems(tree))
        assertEquals(5, tree[1].leaves().count { it.page == "sensors" })
        assertEquals(setOf("sx_motion", "sx_position", "sx_environment", "sx_activity", "sx_device", "sx_all", "sx_compass", "sx_seismo", "sx_metal", "sx_ruler", "sx_protractor"),
            tree[1].leaves().filter { it.page == "phone" }.map { it.mode }.toSet())
        assertEquals(Declarations.homeTree, tree)
    }

    @Test fun `no tile of the old Home is lost, same pages and same labels`() {
        assertEquals(emptyList<String>(), parityProblems(tree))
    }

    @Test fun `Calc is split Decimals and Others as the Calc section's own groups, down to the last app`() {
        val calc = tree[0].items.filterIsInstance<Declarations.HomeGroup>().first { it.label == "Calc" }
        val groups = calc.items.filterIsInstance<Declarations.HomeGroup>()
        assertEquals(listOf("Decimals", "Finance", "Others"), groups.map { it.label })
        val declared = nav.section("calculator")!!.rowGroups()
        assertEquals(declared.map { it.label }, groups.map { it.label })
        assertEquals(declared.map { g -> g.pages.map { it.id } }, groups.map { g -> g.leaves().map { it.page }.distinct() })
        // Decimals > Calc > its five modes: the tree reaches the last app.
        val decCalc = groups[0].items.filterIsInstance<Declarations.HomeGroup>().first { it.label == "Calc" }
        assertEquals(listOf("standard", "scientific", "programmer", "cas", "physics"), decCalc.leaves().map { it.mode })
    }

    @Test fun `each level sits one step deeper than its parent`() {
        val out = mutableListOf<Pair<String, Int>>()
        tree.forEach { walk(it, 0, out) }
        val d = out.toMap()
        assertEquals(0, d["toolkit"]); assertEquals(1, d["measure"]); assertEquals(2, d["measure_wireless"]); assertEquals(3, d["page_wifi"])
        assertEquals(0, d["calculations"]); assertEquals(1, d["calc"]); assertEquals(2, d["calc_decimals"]); assertEquals(3, d["page_calc"])
        val home = File("src/commonMain/kotlin/com/diegonmarcos/cloudcalc/ui/HomeScreen.kt").readText()
        assertTrue("one indent step per depth", home.contains("INDENT * depth") && home.contains("INDENT * (depth + 1)"))
    }

    @Test fun `mutations of the tree turn the checks red`() {
        fun drop(g: Declarations.HomeGroup): Declarations.HomeGroup =
            g.copy(items = g.items.drop(1).map { if (it is Declarations.HomeGroup) drop(it) else it })
        assertTrue("a dropped tile must be caught", leafProblems(tree.map(::drop)).isNotEmpty())
        assertTrue("a dropped tile must be caught as a lost old tile", parityProblems(listOf(tree[1].copy(items = emptyList()))).isNotEmpty())
        val dup = tree.map { g -> g.copy(items = g.items + g.leaves().first()) }
        assertTrue("a duplicated tile must be caught", leafProblems(dup).isNotEmpty())
        assertTrue("an invented tile must be caught", leafProblems(tree + Declarations.HomeGroup("x", "X", listOf(Declarations.HomeLeaf("ghost", "Ghost", "", "calc", null)))).isNotEmpty())
        assertTrue("the real tree is green", leafProblems(tree).isEmpty() && parityProblems(tree).isEmpty())
    }

    @Test fun `the AI page is gone and every other page of before is still there`() {
        val now = tabs.map { it.id }.toSet()
        assertFalse("ai page", "ai" in now)
        assertTrue("ai section", nav.sections.none { it.id == "ai" })
        assertTrue("ai mode", modes.none { it.id == "ai" || it.kind == "ai" })
        assertEquals("the page set minus AI, plus Home and Exchange (#1945)", (pagesBefore.toSet() - "ai") + "home" + "exchange" + "sensors_inbuilt" + "sensors_connected", now)
        assertEquals("Ask Jev renders", "jev", Declarations.modesOf("ask").single().kind)
        assertEquals("home", Declarations.modesOf("home").single().kind)
    }
}
