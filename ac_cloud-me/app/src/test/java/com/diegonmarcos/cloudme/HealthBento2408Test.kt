package com.diegonmarcos.cloudme

import android.app.Application
import android.content.ComponentName
import android.content.Context
import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import com.diegonmarcos.cloudme.health.Bucket
import com.diegonmarcos.cloudme.health.HEALTH_ROWS
import com.diegonmarcos.cloudme.health.HealthContent
import com.diegonmarcos.cloudme.health.load
import com.diegonmarcos.cloudme.health.HealthSummary
import com.diegonmarcos.cloudme.health.LocalHealthSummary
import com.diegonmarcos.cloudme.health.MetricDay
import com.diegonmarcos.cloudme.health.Reading
import com.diegonmarcos.superapp.uikit.CloudKitTheme
import com.diegonmarcos.superapp.uikit.KitPalette
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.rules.TestRule
import org.junit.runner.RunWith
import org.junit.runners.model.Statement
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * #2408 the Health page, DRAWN: the hero is bound to the summary read from Health Connect, every subpage is a tile that opens in place
 * holding everything its #2403 section held, and every old deep link opens its tile. Mutations: test/test-trackers-2089.sh.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class, qualifiers = "w412dp-h900dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class HealthBento2408Test {
    private val compose = createAndroidComposeRule<ComponentActivity>()

    @get:Rule
    val rules: RuleChain = RuleChain.outerRule(TestRule { base, _ ->
        object : Statement() {
            override fun evaluate() {
                val app = RuntimeEnvironment.getApplication()
                shadowOf(app.packageManager).addActivityIfNotPresent(ComponentName(app, ComponentActivity::class.java))
                base.evaluate()
            }
        }
    }).around(compose)

    private val app: Context get() = RuntimeEnvironment.getApplication()
    private val sections get() = Sections.details(app, "pers").filter { it.tab == "trk-health" }
    private var page by mutableStateOf("trk-health")

    private fun show(first: String = "trk-health", summary: HealthSummary? = null) {
        page = first
        val fetched: suspend (String) -> Result<Unit> = { Result.success(Unit) }
        compose.setContent {
            val providers = listOfNotNull(LocalPageFetch provides fetched, summary?.let { s -> LocalHealthSummary provides { _: Context -> s } })
            CompositionLocalProvider(*providers.toTypedArray()) {
                CloudKitTheme(KitPalette(Color.Black, Color.DarkGray, Color.White, Color.LightGray, Color.Magenta, Color.Gray, Color.Black)) { SectionScreen("pers", page) }
            }
        }
        compose.waitForIdle()
    }

    private fun node(tag: String) = compose.onNodeWithTag(tag, useUnmergedTree = true)
    private fun has(within: String, m: SemanticsMatcher) =
        compose.onAllNodes(m and hasAnyAncestor(hasTestTag(within)), useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()
    private fun assertHas(within: String, text: String) = assertTrue("$within does not show \"$text\"", has(within, hasText(text, substring = true, ignoreCase = true)))
    private fun tap(tag: String) { node(tag).performScrollTo().performClick(); compose.waitForIdle() }
    private fun bounds(id: String) = node("me:health:section:$id").fetchSemanticsNode().let { it.positionInRoot to it.size }

    private val today: LocalDate = LocalDate.now()
    private fun week(vararg v: Double) = v.mapIndexed { i, x -> today.minusDays(v.size - 1L - i).let { d -> Bucket(d.atStartOfDay(), d.dayOfWeek.name.take(3), x) } }
    private val summary = HealthSummary(
        days = mapOf(
            "steps" to MetricDay(5835.0, week(4000.0, 8012.0, 3000.0, 5000.0, 7000.0, 6000.0, 5835.0)),
            "calories" to MetricDay(263.0, emptyList()), "distance" to MetricDay(3.98, emptyList()), "active" to MetricDay(null, emptyList()),
        ),
        why = mapOf("active" to "nothing in Health Connect today", "night" to "no session last night"),
        syncedAt = today.atTime(20, 24).atZone(ZoneId.systemDefault()).toInstant(),
        restingHr = listOf(Reading(Instant.now(), 58.0)),
        hrv = listOf(Reading(Instant.now().minusSeconds(86_400), 58.0), Reading(Instant.now(), 64.0)),
    )

    @Test fun `the hero shows what Health Connect answered - steps, progress, calories, active, distance, sync`() {
        show(summary = summary)
        assertHas("me:health:hero", "5 835")
        assertHas("me:health:hero", "steps of 8 000")
        assertHas("me:health:hero", "73% · 2 165 to go")
        assertHas("me:health:hero", "synced 20:24")
        assertHas("me:health:hero", today.format(DateTimeFormatter.ofPattern("EEEE · d MMM", Locale.US)))
        assertHas("me:health:hero:calories", "263")
        assertHas("me:health:hero:calories", "/500")
        assertHas("me:health:hero:distance", "3.98")
        assertHas("me:health:hero:active", "—")
        assertHas("me:health:hero:active", "nothing in Health Connect today")
    }

    @Test fun `the closed Trackers tiles carry their own figures, a missing one is a dash and its reason`() {
        show(summary = summary)
        assertHas("me:health:section:tracked", "5 835")
        assertHas("me:health:section:tracked", "8 012")
        assertHas("me:health:section:hr", "58")
        assertHas("me:health:section:hr", "HRV 64 ms · ▲ 6")
        assertHas("me:health:section:sleep", "—")
        assertHas("me:health:section:sleep", "no session last night")
        assertHas("me:health:section:activities", "no session this week")
    }

    @Test fun `without Health Connect every figure is a dash with the reason, never a sample number`() {
        show()
        assertHas("me:health:hero", "—")
        assertHas("me:health:hero", "Health Connect is not available")
        for (id in listOf("tracked", "hr", "sleep", "activities", "bodycomp")) assertHas("me:health:section:$id", "—")
        assertTrue("a sample badge is on a closed page", compose.onAllNodes(hasText("mock data"), useUnmergedTree = true).fetchSemanticsNodes().isEmpty())
    }

    @Test fun `the tiles are laid out as the mock's bento, all 14 Plan pages at once`() {
        show()
        for ((group, rows) in HEALTH_ROWS) {
            assertEquals("$group rows do not name exactly its sections", sections.filter { it.group == group }.map { it.id }.toSet(), rows.flatten().map { it.first }.toSet())
            for (row in rows) {
                assertEquals("a row is not 6 columns wide: $row", 6, row.sumOf { it.second })
                assertEquals("not side by side: $row", 1, row.map { bounds(it.first).first.y }.distinct().size)
                val xs = row.map { bounds(it.first).first.x }
                assertEquals("wrong order in $row", xs.sorted(), xs)
            }
            val ys = rows.map { bounds(it.first().first).first.y }
            assertEquals("$group rows are out of order", ys.sorted(), ys)
        }
        assertEquals(14, HEALTH_ROWS.getValue("Plan").flatten().size)
    }

    @Test fun `a tap opens a tile in place at full width, the close button shuts it`() {
        show()
        node("me:health:open:hr").assertDoesNotExist()
        val closed = bounds("hr").second.width
        tap("me:health:section:hr")
        node("me:health:open:hr").assertExists()
        assertHas("me:health:section:hr", "HR & HRV · OPEN")
        assertTrue("the open tile is not full width", bounds("hr").second.width > closed * 3 / 2)
        assertTrue("it left its place", bounds("tracked").first.y < bounds("hr").first.y && bounds("hr").first.y < bounds("sleep").first.y && bounds("sleep").first.y < bounds("activities").first.y)
        tap("me:health:close:hr")
        node("me:health:open:hr").assertDoesNotExist()
        assertEquals(bounds("hr").first.y, bounds("sleep").first.y)
    }

    @Test fun `every old deep link opens its tile`() {
        show()
        for (d in sections) {
            page = d.id
            compose.waitForIdle()
            node("me:health:open:${d.id}").assertExists()
            node("me:health:section:${d.id}").assertIsDisplayed()
        }
        page = "trk-health"
        compose.waitForIdle()
        for (d in sections) node("me:health:open:${d.id}").assertDoesNotExist()
    }

    /** What each #2403 section held: its fields, inputs, actions and cards (test tags start with "me:"). */
    private fun parity(): Map<String, List<String>> {
        val c = HealthContent.load(app)
        val schema = JSONObject(CloudMeApiData.text(app, "profiles/health.schema.json")).getJSONArray("sections")
        val record = (0 until schema.length()).map { schema.getJSONObject(it) }.flatMap { s -> s.getJSONArray("fields").let { f -> (0 until f.length()).map { f.getJSONObject(it).getString("label") } } }
        val tags = { prefix: String, ids: List<String> -> ids.map { prefix + it } }
        return mapOf(
            "tracked" to listOf("me:tracked:rings", "me:tracked:goals", "Your metrics", "Browse") +
                tags("me:tracked:card:", listOf("steps", "active", "calories", "distance", "heart", "sleep", "weight", "water")) +
                tags("me:tracked:browse:", listOf("activities", "hr", "sleep", "bodycomp", "workout")),
            "activities" to tags("me:tracked:chart:", listOf("steps", "active", "distance", "calories")) + "me:health:journal",
            "bodycomp" to listOf("me:health:body:kpis", "me:tracked:chart:weight", "me:tracked:chart:bodyfat"),
            "hr" to listOf("me:health:zones", "me:tracked:chart:resting_hr", "me:tracked:chart:hrv"),
            "sleep" to listOf("me:health:sleep:last", "me:health:sleep:hours", "me:health:sleep:stages", "Sleep debt", "Target (hours per night)", "Save target"),
            "home" to tags("me:health:home:tracker:", listOf("tracked", "activities", "hr", "sleep", "bodycomp", "workout")) +
                c.home.clusters.indices.map { "me:health:home:cluster:$it" } + tags("me:health:home:page:", c.home.clusters.flatMap { it.pages }),
            "bio" to listOf("Parameters", "Mass (kg)", "Height (cm)", "Body fat (%)", "Activity", "Diagnostics", "History"),
            "circadian" to listOf("24 h hormone kinetics", "Now (") + c.formulas.circadian.map { it.label },
            "biomarkers" to listOf("New result") + c.plan.biomarkers.map { it.label },
            "timeline" to listOf("24-hour execution timeline", "Done today") + c.plan.timeline.map { it.title },
            "objectives" to c.plan.objectives.map { it.title },
            "matrix" to listOf("Filter", "Window", "Meal", "Pharm", "Rule"),
            "culinary" to c.plan.culinary.map { it.method },
            "clash" to listOf("Protein source", "Co-factor / addition", "Your plan, window by window"),
            "thermal" to listOf("Sauna duration", "Fluid to replace", "Before (kg)", "After (kg)"),
            "hemo" to listOf("Exertion:", "Meal to training gaps in your plan"),
            "shop" to listOf("Extra items", "Add an item"),
            "dossier" to listOf("Include", "Notes for the physician", "Save notes", "Export PDF"),
            "workout" to listOf("This week", "Load (kg)", "Recorded by your devices") + c.workout.flatMap { d -> listOf(d.label) + d.exercises.map { it.name } },
            "health-profile" to listOf("Import data", "Export PDF") + record,
            "gym" to listOf("me:health:gym:bodyweight", "me:health:gym:sample", "me:health:gym:clear", "me:health:gym:rating", "me:health:gym:gauge", "me:health:gym:weight", "me:health:gym:exercise", "me:health:gym:save", "me:health:gym:matrix", "Standard Working Set Tiers", "Muscles Logged", "Top Performance"),
        )
    }

    @Test fun `parity - every open tile holds everything its section held`() {
        val want = parity()
        assertEquals(sections.map { it.id }.toSet(), want.keys)
        show()
        val missing = mutableListOf<String>()
        for (d in sections) {
            page = d.id
            compose.waitForIdle()
            val open = "me:health:open:${d.id}"
            for (w in want.getValue(d.id)) {
                val m = if (w.startsWith("me:")) hasTestTag(w) else hasText(w, substring = true, ignoreCase = true)
                if (!has(open, m)) missing += "${d.id}: $w"
            }
        }
        assertEquals(emptyList<String>(), missing)
    }

    @Test fun `log water on the open Tracked tile opens the water entry`() {
        show("tracked")
        tap("me:health:log-water")
        node("me:tracked:add:water").assertExists()
    }

    @Test fun `the health ID card shows the record's own values and opens the record in place`() {
        fun v(x: String) = JSONObject().put("value", x).put("status", "declared")
        ProfileStore.save(app, ProfileStore.HEALTH, JSONObject().put("schema", "health").put("values", JSONObject()
            .put("identity_and_emergency_contacts.full_name", v("Test Person")).put("blood_type.abo_rh", v("O+"))
            .put("allergies.drug", v("penicillin")).put("identity_and_emergency_contacts.emergency_contact_1", v("A, sibling, 1"))))
        show()
        assertHas("me:health:id", "Test Person")
        assertHas("me:health:id", "O+")
        assertHas("me:health:id", "penicillin")
        assertHas("me:health:id", "A, sibling, 1")
        assertHas("me:health:id", "—")   // no medication recorded
        for (t in listOf("open", "import", "export")) node("me:health:id:$t").assertExists()
        node("me:health:open:health-profile").assertDoesNotExist()
        tap("me:health:id:open")
        node("me:health:open:health-profile").assertExists()
    }
}
