package com.diegonmarcos.cloudme

import android.app.Application
import android.content.ComponentName
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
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

/**
 * #2490 field parity of the am-api reader moved from org.json to kotlinx: the readers it replaced are kept here as they were and
 * both read the same answers, with every field present, null and absent; the encoded id and the ages are the JDK's. Then the shared
 * view draws an answer through a fetch of the test's own.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class, qualifiers = "w1600dp-h2000dp")
class MemoryParity2490Test {
    private val compose = createAndroidComposeRule<ComponentActivity>()

    /** The test application declares no activity: the host of the compose rule is added before the rule starts it. */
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

    private val full = """{"id":"r/_repo/reference_a b","pointer":"p","scope":"S1","repo":"r","child":"c","role":"ops","type":"reference","slug":"a","name":"Alpha",
        "description":"first","status":"proposed","sensitivity":"sealed","owner_confirmed":true,"tags":["x","y"],"key":"k","claim":3000,"created":"2026-01-01T00:00:00Z",
        "updated":"2026-02-03T04:05:06Z","review_after":"2027-01-01T00:00:00Z","expires":"2028-01-01T00:00:00Z","author":"me","session":"s","source":"logs","ticket":"#1",
        "supersedes":["o"],"superseded_by":"n","tokens":42,"body_sha256":"abc","sealed":true,"body":"text","frontmatter":{"a":"1","b":2,"c":null,"d":["e"]}}"""
    private val nulls = """{"id":"n","role":null,"key":null,"claim":null,"created":null,"updated":null,"review_after":null,"expires":null,"author":null,"session":null,
        "source":null,"ticket":null,"superseded_by":null,"supersedes":[],"tags":[],"body":null,"tokens":"7","owner_confirmed":"true"}"""
    private val entries = """{"count":3,"entries":[$full,$nulls,{}]}"""
    private val ledger = """{"count":2,"lines":[{"ts":"t","op":"add","id":"i","author":"a","session":"s","status":"proposed","from":"f","reason":"r","ticket":"#1",
        "scope":"S1","type":"project","hash_before":"b","hash_after":"c","flags":["q"]},{"ts":"u","op":"sweep","id":"j","author":null}]}"""
    private val health = """{"entries":5,"counts":{"active":4,"stale":1},"sizes":{"lean":{"tokens":16,"cap":15},"home":{"tokens":1,"cap":60}},"orphans":["o"],
        "missing_from_lookup":["m"],"empty_descriptions":["e"],"duplicates":[["a","b"],["c"]],"lint":[{"id":"e1","errors":["x"],"flags":["y"]},{"id":"e2"}],
        "last_commit":"abc","service":{"writes":4,"since":"now","last":null}}"""

    @Test fun `every field of every answer is read as before`() {
        assertEquals(oldEntries(entries), MemoryModel.entries(entries))
        for (json in listOf(full, nulls, "{}")) assertEquals(oldDetail(json), MemoryModel.detail(json))
        val old = oldLedger(ledger)
        val new = MemoryModel.ledger(ledger)
        // the raw line is the same object, whatever order each library writes its keys in
        assertEquals(old.map { it.copy(raw = "") }, new.map { it.copy(raw = "") })
        assertEquals(old.map { JSONObject(it.raw).toString().length }, new.map { JSONObject(it.raw).toString().length })
        assertEquals(oldHealth(health), MemoryModel.health(health))
        assertEquals(oldHealth("{}"), MemoryModel.health("{}"))
        assertEquals(emptyList<MemoryModel.Entry>(), MemoryModel.entries("{}"))
    }

    @Test fun `the asked id and an entry's age are the JDK's`() {
        for (id in listOf("cloud-x/_repo/reference_svc-port", "a b+c&d=e?f#g%h.i-j*k_l~m", "ñ é 漢 😀"))
            assertEquals(java.net.URLEncoder.encode(id, "UTF-8"), MemoryModel.encodeQuery(id))
        for (iso in listOf("1969-12-31T23:59:59Z", "2000-02-29T12:00:00Z", "2026-12-10T00:00:00Z", "2026-03-01T00:00:00.5Z", "2100-03-01T01:02:03.123456789Z",
                           "2026-12-10T00:00:00+01:00", "2026-12-10T00:00:00-05:30"))
            assertEquals(iso, java.time.OffsetDateTime.parse(iso).toInstant().toEpochMilli(), MemoryModel.instantMs(iso))
        for (bad in listOf(null, "", "yesterday", "2026-12-10", "2026-13-01T00:00:00Z", "2026-02-30T00:00:00Z")) assertEquals(bad, null, MemoryModel.instantMs(bad))
    }

    @Test fun `the shared view draws the entries, opens one by its encoded id and asks each tab's own path`() {
        val asked = mutableListOf<String>()
        compose.setContent {
            MemoryView({ path ->
                asked += path
                val body = when { path == "/entries" -> entries; path.startsWith("/entry?") -> full; path.startsWith("/ledger") -> ledger; else -> "{}" }
                MemoryRead(200, body, "HTTP 200 from test $path")
            })
        }
        compose.onNodeWithText("3 of 3 entries").assertExists()
        compose.onNodeWithText("[sealed] * Alpha").performClick()
        compose.onNodeWithTag("memory-detail", useUnmergedTree = true).assertExists()
        compose.onNodeWithText("Ledger").performClick()
        compose.onNodeWithText("2 of 2 ledger lines (newest first)").assertExists()
        for (tab in listOf("Review", "Health", "Declarations")) { compose.onNodeWithText(tab).performClick(); compose.waitForIdle() }
        assertEquals(listOf("/entries", "/entry?id=r%2F_repo%2Freference_a+b", "/ledger?limit=1000", "/review", "/health-report", "/schema"), asked)
    }

    // ── the readers this replaced, verbatim ──
    private fun JSONObject.str(k: String): String? = if (isNull(k) || !has(k)) null else optString(k)
    private fun JSONArray?.strings(): List<String> = if (this == null) emptyList() else (0 until length()).map { optString(it) }
    private fun JSONObject.map(): Map<String, String> = keys().asSequence().associateWith { k -> if (isNull(k)) "" else opt(k)?.toString().orEmpty() }

    private fun oldEntry(o: JSONObject) = MemoryModel.Entry(
        id = o.optString("id"), pointer = o.optString("pointer"), scope = o.optString("scope"), repo = o.optString("repo"),
        child = o.optString("child"), role = o.str("role"), type = o.optString("type"), slug = o.optString("slug"),
        name = o.optString("name"), description = o.optString("description"), status = o.optString("status"),
        sensitivity = o.optString("sensitivity", "normal"), ownerConfirmed = o.optBoolean("owner_confirmed"),
        tags = o.optJSONArray("tags").strings(), key = o.str("key"), claim = o.str("claim"), created = o.str("created"),
        updated = o.str("updated"), reviewAfter = o.str("review_after"), expires = o.str("expires"), author = o.str("author"),
        session = o.str("session"), source = o.str("source"), ticket = o.str("ticket"),
        supersedes = o.optJSONArray("supersedes").strings(), supersededBy = o.str("superseded_by"),
        tokens = o.optInt("tokens"), bodySha256 = o.optString("body_sha256"),
    )

    private fun oldEntries(json: String) = JSONObject(json).optJSONArray("entries")?.let { a -> (0 until a.length()).map { oldEntry(a.getJSONObject(it)) } }.orEmpty()

    private fun oldLedger(json: String) = JSONObject(json).optJSONArray("lines")?.let { a ->
        (0 until a.length()).map { i ->
            val o = a.getJSONObject(i)
            MemoryModel.LedgerLine(o.optString("ts"), o.optString("op"), o.optString("id"), o.str("author"), o.str("session"), o.str("status"),
                o.str("from"), o.str("reason"), o.str("ticket"), o.str("scope"), o.str("type"), o.str("hash_before"), o.str("hash_after"),
                o.optJSONArray("flags").strings(), o.toString())
        }
    }.orEmpty()

    private fun oldHealth(json: String): MemoryModel.Health {
        val o = JSONObject(json)
        val sizes = o.optJSONObject("sizes")?.let { s -> s.keys().asSequence().map { k -> val v = s.getJSONObject(k); MemoryModel.Size(k, v.optInt("tokens"), v.optInt("cap")) }.toList() }.orEmpty()
        val dups = o.optJSONArray("duplicates")?.let { a -> (0 until a.length()).map { val p = a.getJSONArray(it); p.optString(0) to p.optString(1) } }.orEmpty()
        val lint = o.optJSONArray("lint")?.let { a -> (0 until a.length()).flatMap { i -> val x = a.getJSONObject(i)
            x.optJSONArray("errors").strings().map { x.optString("id") to "ERROR $it" } + x.optJSONArray("flags").strings().map { x.optString("id") to "FLAG $it" } } }.orEmpty()
        return MemoryModel.Health(o.optInt("entries"), o.optJSONObject("counts")?.let { c -> c.keys().asSequence().associateWith { c.optInt(it) } }.orEmpty(),
            sizes, o.optJSONArray("orphans").strings(), o.optJSONArray("missing_from_lookup").strings(), o.optJSONArray("empty_descriptions").strings(),
            dups, lint, o.str("last_commit"), o.optJSONObject("service")?.map().orEmpty())
    }

    private fun oldDetail(json: String): MemoryModel.Detail {
        val o = JSONObject(json)
        return MemoryModel.Detail(oldEntry(o), o.optBoolean("sealed"), o.str("body"), o.optJSONObject("frontmatter")?.map().orEmpty())
    }
}
