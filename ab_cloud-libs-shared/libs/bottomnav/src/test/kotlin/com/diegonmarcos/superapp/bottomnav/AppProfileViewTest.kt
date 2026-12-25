package com.diegonmarcos.superapp.bottomnav

import android.content.ComponentName
import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import com.diegonmarcos.superapp.fleetendpoints.AppProfileContract
import com.diegonmarcos.superapp.fleetendpoints.android.AccountClient
import kotlinx.coroutines.flow.flowOf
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

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w360dp-h640dp-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class AppProfileViewTest {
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

    private val secret = "ghp_SECRETVALUE0123456789"
    private val now = 1_800_000_000_000L
    private val day = 86_400_000L
    private val pkg get() = RuntimeEnvironment.getApplication().packageName
    private val facts = AppFacts("com.example.app", "0.3.100 (sha-abcdef12)", 3_000_100L, "Cloud C3")

    private fun cred(id: String, st: AppProfileContract.State, value: String, kind: String = "token") = AppProfileContract.Cred(id, "Label $id", kind, "read only", "api.github.com", "github.com",
        now - day, now + day, now - 120_000L, now - 3_600_000L, listOf("com.diegonmarcos.cloudstore"), AppProfileContract.fingerprint(value), st)

    private val three = listOf(
        cred("git.valid", AppProfileContract.State.VALID, secret),
        cred("mail.expired", AppProfileContract.State.EXPIRED, "x-expired", "password"),
        cred("ntfy.missing", AppProfileContract.State.MISSING, "", "topic").copy(note = AppProfileContract.MISSING_SCOPED),
    )

    private fun profile(creds: List<AppProfileContract.Cred> = three, synced: Long = now - 3_600_000L) =
        AccountClient.ProfileResult(AppProfileContract.Profile("Ada Byron", "ada@x", listOf("acc@x"), listOf("dns"), creds, synced), "")

    private fun sourcesJson(rows: String, extra: String = "") = """{"schemaVersion":1,"owner":"o","apps":{"$pkg":{"app":"x","data_sources":[$rows]$extra}}}"""
    private fun row(repo: String, visibility: String, role: String = "reads", transport: String = "mesh") =
        """{"repo":"$repo","role":"$role","data":"holds $repo","transport":"$transport","visibility":"$visibility"}"""

    private val never = DataSources.Status("", 0L, "")

    @androidx.compose.runtime.Composable
    private fun View(
        r: AccountClient.ProfileResult, hosted: Boolean = true, embedded: Boolean = false, json: String? = null, status: DataSources.Status = never,
    ) = AppProfileView({}, {}, source = { r }, now = { now }, hosted = hosted, embedded = embedded, app = { facts },
        dataSource = { flowOf(json) }, dataStatus = { status })

    private fun show(r: AccountClient.ProfileResult, hosted: Boolean = true, json: String? = null, status: DataSources.Status = never, published: String? = null) {
        compose.setContent {
            CompositionLocalProvider(LocalAppRelease provides published?.let { sha -> suspend { AppRelease(sha, "") } }) { View(r, hosted, json = json, status = status) }
        }
        loaded()
    }

    private fun loaded() = compose.waitUntil(5000) { compose.onAllNodesWithText("Reading Cloud Account…").fetchSemanticsNodes().isEmpty() }
    private fun tab(id: String) { compose.onNodeWithTag(AppProfileTags.tab(id)).performScrollTo().performClick(); compose.waitForIdle() }
    private fun seen(text: String) = compose.onNodeWithText(text, useUnmergedTree = true).performScrollTo().assertIsDisplayed()
    private fun said(text: String) = compose.onNodeWithContentDescription(text, useUnmergedTree = true).performScrollTo().assertIsDisplayed()

    @Test fun `overview shows the user, the chips, the actions, the ring and the four tiles`() {
        show(profile(), json = sourcesJson(row("a", "private") + "," + row("b", "public")), published = "abcdef1234567890")
        for (text in listOf("Connected user", "Ada Byron", "ada@x", "AB", "Cloud Account linked", "services · dns", "accounts · acc@x",
            "Refresh", "Sync now", "Account", "Store", "profile ready", "Credentials", "1 / 3", "Sources synced", "not yet", "App up to date", "yes",
            "KEYS", "1 valid · 1 expired · 1 missing", "SOURCES", "1 private · 1 public", "SYNC", "THIS APP", "0.3.100", "● latest published", "code 3000100")) seen(text)
        // credentials 1/3, sources 0, app 1, synced 1
        seen("58%")
        said("status: linked")
        compose.onNodeWithTag(AppProfileTags.KEYS_BADGE, useUnmergedTree = true).assertIsDisplayed()
        compose.onNodeWithTag(AppProfileTags.tab("overview")).assertIsSelected()
    }

    /** The mock's own numbers: one missing key, no synced copy, the latest build, never synced = 25%. */
    @Test fun `the ring is a quarter per fact, in the fact's real colour`() {
        val missing = AppProfileContract.Profile("A", "", emptyList(), emptyList(), listOf(three[2]), 0)
        val f = Readiness.facts(missing, never, true, 0L, now)
        assertEquals(25, Readiness.percent(f))
        assertEquals(listOf(Tone.BAD, Tone.WARN, Tone.OK, Tone.OFF), f.map { it.tone })
        assertEquals(listOf("0 / 1", "not yet", "yes", "never"), f.map { it.says })
        val all = Readiness.facts(missing.copy(creds = listOf(three[0])), DataSources.Status("v", now, ""), true, now, now)
        assertEquals(100, Readiness.percent(all))
        assertEquals(Tone.BAD, Readiness.facts(missing, DataSources.Status("v", now, "HTTP 503"), null, 0L, now)[1].tone)
        assertEquals(Tone.OFF, Readiness.facts(null, null, null, 0L, now)[0].tone)
    }

    @Test fun `keys lists every credential with its state and a tap opens every other field, never the value`() {
        show(profile())
        tab("keys")
        said("Shared with this app · 3")
        said("1 valid · 1 expired · 1 missing")
        for (c in three) {
            seen(c.label); seen(c.id)
            compose.onNodeWithTag(AppProfileTags.state(c.id), useUnmergedTree = true).assertExists()
        }
        for (word in listOf("VALID", "EXPIRED", "MISSING", AppProfileContract.MISSING_SCOPED)) seen(word)
        for (kind in listOf("token", "password", "topic")) compose.onNodeWithContentDescription("kind $kind", useUnmergedTree = true).assertExists()
        seen("token · api.github.com · in 1 d 0 h")
        assertTrue(compose.onAllNodesWithText("fingerprint", useUnmergedTree = true).fetchSemanticsNodes().isEmpty())
        compose.onNodeWithTag(AppProfileTags.card("git.valid")).performScrollTo().performClick()
        for (label in listOf("scope", "issuer", "created", "expires", "last used", "last synced", "received by", "fingerprint")) seen(label)
        for (value in listOf("read only", "github.com", "1 d ago", "2 min ago", "1 h ago", "com.diegonmarcos.cloudstore")) seen(value)
        compose.onNodeWithTag(AppProfileTags.fingerprint("git.valid"), useUnmergedTree = true).assertExists()
        for (text in listOf("Sync now", "Open Cloud Account")) seen(text)
        said("Fingerprints only · a value is never shown")
        assertTrue(compose.onAllNodesWithText(secret, substring = true).fetchSemanticsNodes().isEmpty())
        assertTrue(AppProfileContract.carriesNone(AppProfileFormat.lines(three[0], now).joinToString { it.second }, listOf(secret)))
    }

    @Test fun `no declared credential reads so`() {
        show(profile(creds = emptyList()))
        tab("keys")
        seen("Cloud Account declares no credential for this app.")
        assertTrue(compose.onAllNodesWithTag(AppProfileTags.KEYS_BADGE).fetchSemanticsNodes().isEmpty())
    }

    @Test fun `sources draws a card per private and public repository and an unsynced copy says so`() {
        show(profile(), json = sourcesJson(row("secret-repo", "private") + "," + row("open-repo", "public", "manages", "git")))
        tab("sources")
        for (text in listOf("Cloud Store copy not synced yet", "Never synced", "this list is served by Cloud Store", "Open Cloud Store",
            "o / secret-repo", "holds secret-repo", "private", "reads", "via mesh", "o / open-repo", "holds open-repo", "public", "manages", "via git")) seen(text)
        compose.onNodeWithTag(DataSources.SYNC_TAG).performScrollTo().assertIsDisplayed()
        said("Repositories this app uses · 2")
        said("Data sources")
    }

    @Test fun `a synced copy and a failed copy are told apart`() {
        show(profile(), json = sourcesJson(row("r", "private")), status = DataSources.Status("abc123", now, ""))
        tab("sources")
        seen("Cloud Store copy synced")
        compose.onNodeWithText("Manifest abc123", substring = true, useUnmergedTree = true).assertExists()
    }

    @Test fun `an app that reads no repository shows the declared reason`() {
        show(profile(), json = sourcesJson("", ""","none_reason":"Contacts live in the phone's own store""""))
        tab("sources")
        seen("This app reads no repository.")
        seen("Contacts live in the phone's own store")
    }

    @Test fun `no declaration and no copy are told apart`() {
        show(profile(), json = """{"schemaVersion":1,"owner":"o","apps":{}}""")
        tab("sources")
        seen("No data-source declaration for this app.")
    }

    @Test fun `sync keeps the two facts apart and says why never`() {
        show(profile(creds = emptyList(), synced = 0))
        tab("sync")
        said("Sync state")
        for (text in listOf("Last synced: never", "no credential is declared for this app", "Last sync run: not run from this app yet",
            "Sync now writes a row here: time · result per key")) seen(text)
    }

    @Test fun `a sync run is shown with its result and kept in the timeline`() {
        show(profile(creds = emptyList()))
        compose.onNodeWithTag(AppProfileTags.SYNC_NOW).performScrollTo().performClick()
        compose.waitUntil(5000) { compose.onAllNodesWithTag(AppProfileTags.SYNC_LINE).fetchSemanticsNodes().isNotEmpty() }
        tab("sync")
        compose.waitUntil(5000) { compose.onAllNodesWithText("Last sync run: ", substring = true).fetchSemanticsNodes().isNotEmpty() }
        compose.waitUntil(5000) { compose.onAllNodesWithText("nothing declared", useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty() }
    }

    @Test fun `the timeline keeps the last twenty runs, newest first`() {
        var list = emptyList<AppProfileSync.Entry>()
        for (i in 1..25) list = AppProfileSync.append(list, AppProfileSync.Entry(i.toLong(), emptyMap()))
        assertEquals((25L downTo 6L).toList(), list.map { it.atMs })
    }

    @Test fun `the app tab says up to date for the published build`() {
        show(profile(), published = "abcdef1234567890")
        tab("app")
        for (text in listOf("package", "com.example.app", "installed", "0.3.100", "version code", "3000100", "published", "0.3.100 (the installed build)",
            "build commit", "abcdef12", "up to date")) seen(text)
        assertTrue(compose.onAllNodesWithTag(AppProfileTags.UPDATE).fetchSemanticsNodes().isEmpty())
    }

    @Test fun `the app tab offers Update for another published build`() {
        show(profile(), published = "1234567890abcdef")
        tab("app")
        seen("build 12345678")
        seen("update available")
        compose.onNodeWithTag(AppProfileTags.UPDATE).performScrollTo().assertIsDisplayed()
    }

    @Test fun `the selected tab survives recreation`() {
        val restore = StateRestorationTester(compose)
        restore.setContent { View(profile()) }
        loaded()
        tab("sources")
        restore.emulateSavedInstanceStateRestore()
        compose.onNodeWithTag(AppProfileTags.tab("sources")).assertIsSelected()
    }

    @Test fun `no answer from Cloud Account reads not connected with the reason and a red dot`() {
        show(AccountClient.ProfileResult(null, "Cloud Account is not installed"))
        seen("Not connected: Cloud Account is not installed")
        said("status: not connected")
        tab("keys")
        seen("Not connected: Cloud Account is not installed")
    }

    @Test fun `refresh asks again from the action row and from any other tab`() {
        val calls = java.util.concurrent.atomic.AtomicInteger()
        compose.setContent { AppProfileView({}, {}, source = { calls.incrementAndGet(); AccountClient.ProfileResult(null, "x") }, now = { now }, hosted = true, app = { facts }, dataSource = { flowOf(null) }, dataStatus = { never }) }
        compose.waitUntil(5000) { calls.get() >= 1 }
        compose.onNodeWithTag(AppProfileTags.REFRESH).performScrollTo().performClick()
        compose.waitForIdle()
        compose.waitUntil(5000) { calls.get() >= 2 }
        tab("keys")
        compose.onNodeWithTag(AppProfileTags.REFRESH).performScrollTo().performClick()
        compose.waitForIdle()
        compose.waitUntil(5000) { calls.get() >= 3 }
    }

    @Test fun `a page has no Close, the dialog form has it, the embedded page has neither Close nor Cloud Account`() {
        var form = androidx.compose.runtime.mutableStateOf(0)
        compose.setContent { androidx.compose.runtime.key(form.value) { View(profile(), hosted = form.value == 0, embedded = form.value == 2) } }
        loaded()
        fun count(tag: String) = compose.onAllNodesWithTag(tag).fetchSemanticsNodes().size
        assertEquals(0, count(AppProfileTags.CLOSE)); assertEquals(1, count(AppProfileTags.OPEN_ACCOUNT))
        form.value = 1; compose.waitForIdle(); loaded()
        assertEquals(1, count(AppProfileTags.CLOSE)); assertEquals(1, count(AppProfileTags.OPEN_ACCOUNT))
        seen("Profile"); seen("Cloud C3")
        form.value = 2; compose.waitForIdle(); loaded()
        assertEquals(0, count(AppProfileTags.CLOSE)); assertEquals(0, count(AppProfileTags.OPEN_ACCOUNT))
    }

    /**
     * #2326 FIELD PARITY with the sheet it replaces (#2264): every label, field and action of that sheet, and where it is now.
     * "Profile" = the breadcrumb (the dialog form's cover); "Close" = Back / the bottom nav (ProfileHost2326Test), Close only in the dialog form;
     * "Cloud Account: linked" = the chip; "Cloud Account" = the Account button (spoken as Cloud Account) and Keys > Open Cloud Account;
     * "accounts:" / "services:" = the chips; "Data sources (n)" = the section line; "reads · private · how" = the card's badge and tags;
     * the credentials count line = the Keys header and its footer; "STATUS ID KIND AUDIENCE EXPIRY FINGERPRINT" = the row and its open fields.
     */
    @Test fun `parity - every label, field and action of the previous sheet is still there`() {
        show(profile(), json = sourcesJson(row("r", "private")))
        for (text in listOf("Connected user", "Ada Byron", "ada@x", "Cloud Account linked", "accounts · acc@x", "services · dns", "Refresh", "Sync now", "Account")) seen(text)
        tab("sync"); said("Sync state"); seen("Last synced: 1 h ago"); seen("Last sync run: not run from this app yet")
        tab("keys"); said("Shared with this app · 3"); said("1 valid · 1 expired · 1 missing"); said("Fingerprints only · a value is never shown")
        compose.onNodeWithTag(AppProfileTags.card("git.valid")).performScrollTo().performClick()
        val c = three[0]
        for ((label, value) in AppProfileFormat.lines(c, now)) when (label) {
            "name", "id" -> seen(value)
            "kind", "audience" -> compose.onAllNodesWithText(value, substring = true, useUnmergedTree = true).fetchSemanticsNodes().let { assertTrue(label, it.isNotEmpty()) }
            "state" -> seen(value.uppercase())
            else -> assertTrue("$label: $value", compose.onAllNodesWithText(label, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty() && compose.onAllNodesWithText(value, substring = true, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty())
        }
        tab("sources"); said("Data sources"); seen("Open Cloud Store")
        compose.onNodeWithTag(DataSources.SYNC_TAG).performScrollTo().assertIsDisplayed()
    }

    @Test fun `every field of a credential is a line (parity list)`() {
        val keys = AppProfileFormat.lines(cred("x.y", AppProfileContract.State.VALID, secret), now).map { it.first }
        assertEquals(listOf("name", "id", "kind", "scope", "audience", "issuer", "created", "expires", "last used", "last synced", "received by", "fingerprint", "state"), keys)
    }

    @Test fun `the page is opaque over any theme colour`() {
        for (c in listOf(Color.Transparent, Color(0x33FF0000), Color.White, Color.Black)) assertEquals(1f, AppProfileFormat.opaque(c).alpha)
        assertEquals(1f, ProfileInk.bg.alpha)
    }

    @Test fun `data sources are read by package, a build suffix included, and linked to the repo`() {
        val json = """{"schemaVersion":1,"owner":"o","apps":{"a.b":{"app":"x","data_sources":[{"repo":"r","role":"reads","data":"d","transport":"web","visibility":"private"}]}}}"""
        val s = DataSources.forPackage(json, "a.b.debug")!!.single()
        assertEquals("https://github.com/o/r", s.url)
        assertEquals("o", s.owner)
        assertEquals("reads · private · web page built from the repo", s.line)
        assertEquals(null, DataSources.forPackage(json, "a.c"))
    }

    @Test fun `before the first sync the section says so and offers sync and open`() {
        val reads = java.util.concurrent.atomic.AtomicInteger()
        val asked = java.util.concurrent.atomic.AtomicInteger()
        compose.setContent { DataSourcesSection(
            source = { reads.incrementAndGet(); flowOf<String?>(null) },
            sync = { asked.incrementAndGet(); "" },
            status = { never }) }
        compose.onNodeWithText("Never synced").assertIsDisplayed()
        compose.onNodeWithTag(DataSources.OPEN_TAG).assertIsDisplayed()
        compose.onNodeWithTag(DataSources.SYNC_TAG).performClick()
        compose.waitUntil(5000) { reads.get() == 2 }
        assertEquals("Sync asks Cloud Store, it does not only read again", 1, asked.get())
    }

    @Test fun `a failed sync shows its reason, and the version and time of the copy kept`() {
        val at = System.currentTimeMillis()
        compose.setContent { DataSourcesSection(source = { flowOf<String?>(null) }, status = { DataSources.status("""{"manifestVersion":"abc123","syncedAt":$at,"error":"manifest: HTTP 503"}""") }) }
        compose.onNodeWithTag(DataSources.STATE_TAG).assertIsDisplayed()
        compose.onNodeWithText("Manifest abc123", substring = true).assertIsDisplayed()
        compose.onNodeWithText("Sync failed: manifest: HTTP 503").assertIsDisplayed()
    }

    /** The served file (tests run in the module's directory): the schema and nothing else, one short line per field, no credential shape. */
    @Test fun `the served data-sources file parses for every app and carries no secret or content`() {
        val file = java.io.File("../../../data/fleet/data-sources.json")
        val json = file.readText()
        val root = org.json.JSONObject(json)
        assertEquals(1, root.getInt("schemaVersion"))
        assertEquals(setOf("schemaVersion", "_doc", "owner", "apps"), root.keys().asSequence().toSet())
        val apps = root.getJSONObject("apps")
        for (p in apps.keys()) {
            val raw = apps.getJSONObject(p).getJSONArray("data_sources")
            // an empty list carries its reason (DS6), a list with rows does not
            assertEquals(if (raw.length() == 0) setOf("app", "data_sources", "none_reason") else setOf("app", "data_sources"), apps.getJSONObject(p).keys().asSequence().toSet())
            for (i in 0 until raw.length()) {
                val o = raw.getJSONObject(i)
                assertEquals(setOf("repo", "role", "data", "transport", "visibility"), o.keys().asSequence().toSet())
                for (k in o.keys()) assertTrue("$p $k", o.getString(k).length in 1..100 && '\n' !in o.getString(k))
            }
            assertEquals(raw.length(), DataSources.forPackage(json, p)!!.size)
        }
        assertTrue(!Regex("gh[pousr]_|github_pat_|AKIA|BEGIN [A-Z ]*KEY|(?i)(password|token|secret)\\s*[=:]|[A-Fa-f0-9]{32}").containsMatchIn(json))
    }
}
