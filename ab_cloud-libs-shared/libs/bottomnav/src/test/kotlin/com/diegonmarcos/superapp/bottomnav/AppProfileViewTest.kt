package com.diegonmarcos.superapp.bottomnav

import android.content.ComponentName
import androidx.activity.ComponentActivity
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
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
import org.junit.runners.model.Statement
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** #2140 the shared Profile: user, every field of a credential (parity list), state, fingerprint only, no secret. */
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
    private fun cred(id: String, st: AppProfileContract.State, value: String) = AppProfileContract.Cred(id, "GitHub read token", "token", "read only", "api.github.com", "github.com",
        now - 86_400_000L, now + 86_400_000L, now - 120_000L, now - 3_600_000L, listOf("com.diegonmarcos.cloudstore"), AppProfileContract.fingerprint(value), st)

    private fun loaded() = compose.waitUntil(5000) { compose.onAllNodesWithText("Reading Cloud Account…").fetchSemanticsNodes().isEmpty() }

    private fun show(r: AccountClient.ProfileResult) = compose.setContent {
        MaterialTheme { AppProfileView({}, {}, source = { r }, now = { now }) }
    }

    @Test fun `shows the user, the credential fields, the state and the fingerprint but never the value`() {
        val c = cred("git.github_store_token", AppProfileContract.State.VALID, secret)
        show(AccountClient.ProfileResult(AppProfileContract.Profile("Ada", "ada@x", emptyList(), emptyList(), listOf(c), now - 3_600_000L), ""))
        loaded()
        compose.onNodeWithTag(AppProfileTags.USER).assertIsDisplayed()
        compose.onNodeWithText("Connected user").assertIsDisplayed()
        compose.onNodeWithText("Ada").assertIsDisplayed()
        compose.onNodeWithText("ada@x").assertIsDisplayed()
        // #2264 the table row: status, id, kind, audience, expiry, fingerprint; every other field opens on a tap
        for (text in listOf("VALID", c.id, c.kind, c.audience, "in 1 d 0 h", c.fingerprint)) compose.onNodeWithText(text, useUnmergedTree = true).performScrollTo().assertIsDisplayed()
        assertTrue(compose.onAllNodesWithText("issuer: github.com").fetchSemanticsNodes().isEmpty())
        compose.onNodeWithTag(AppProfileTags.card(c.id)).performScrollTo().performClick()
        for ((k, v) in AppProfileFormat.lines(c, now)) compose.onNodeWithText("$k: $v", useUnmergedTree = true).performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("fingerprint: ${c.fingerprint}", useUnmergedTree = true).performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("issuer: github.com", useUnmergedTree = true).performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("audience: api.github.com", useUnmergedTree = true).performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("received by: com.diegonmarcos.cloudstore", useUnmergedTree = true).performScrollTo().assertIsDisplayed()
        assertTrue(AppProfileContract.carriesNone(AppProfileFormat.lines(c, now).joinToString { it.second }, listOf(secret)))
    }

    @Test fun `a missing scoped token reads missing with the owner action`() {
        val c = cred("git.github_store_token", AppProfileContract.State.MISSING, "").copy(note = AppProfileContract.MISSING_SCOPED)
        show(AccountClient.ProfileResult(AppProfileContract.Profile("", "", emptyList(), emptyList(), listOf(c), 0), ""))
        loaded()
        compose.onNodeWithText("MISSING", useUnmergedTree = true).performScrollTo().assertIsDisplayed()
        compose.onNodeWithText(AppProfileContract.MISSING_SCOPED, useUnmergedTree = true).performScrollTo().assertIsDisplayed()
    }

    /** #2264 a translucent theme background (an app's gradient is painted behind) must not show the page through the sheet. */
    @Test fun `the sheet's background is opaque over any theme colour`() {
        for (c in listOf(Color.Transparent, Color(0x33FF0000), Color.White, Color.Black)) assertEquals(1f, AppProfileFormat.opaque(c).alpha)
        assertEquals(Color.White, AppProfileFormat.opaque(Color.White))
    }

    @Test fun `no answer from Cloud Account reads not connected with the reason`() {
        show(AccountClient.ProfileResult(null, "Cloud Account is not installed"))
        loaded()
        compose.onNodeWithText("Not connected: Cloud Account is not installed").assertIsDisplayed()
    }

    @Test fun `every field of the credential card is a line (parity list)`() {
        val keys = AppProfileFormat.lines(cred("x.y", AppProfileContract.State.VALID, secret), now).map { it.first }
        assertEquals(listOf("name", "id", "kind", "scope", "audience", "issuer", "created", "expires", "last used", "last synced", "received by", "fingerprint", "state"), keys)
    }

    @Test fun `refresh asks again`() {
        val calls = java.util.concurrent.atomic.AtomicInteger()
        compose.setContent { MaterialTheme { AppProfileView({}, {}, source = { calls.incrementAndGet(); AccountClient.ProfileResult(null, "x") }, now = { now }) } }
        compose.waitUntil(5000) { calls.get() >= 1 }
        compose.onNodeWithTag(AppProfileTags.REFRESH).performClick(); compose.waitForIdle()
        compose.waitUntil(5000) { calls.get() >= 2 }
        assertEquals(2, calls.get())
    }

    @Test fun `the dialog form draws Close and Cloud Account, the embedded page form draws neither (SuperApp Account strip, 2140 P3)`() {
        val r = AccountClient.ProfileResult(AppProfileContract.Profile("Ada", "", emptyList(), emptyList(), emptyList(), 0), "")
        compose.setContent { MaterialTheme { AppProfileView({}, {}, source = { r }, now = { now }) } }
        loaded()
        compose.onNodeWithTag(AppProfileTags.CLOSE).assertIsDisplayed()
        compose.onNodeWithTag(AppProfileTags.OPEN_ACCOUNT).assertIsDisplayed()
    }

    @Test fun `embedded keeps the user, the credentials, refresh and sync now`() {
        val c = cred("git.github_store_token", AppProfileContract.State.MISSING, "").copy(note = AppProfileContract.MISSING_SCOPED)
        val r = AccountClient.ProfileResult(AppProfileContract.Profile("Ada", "ada@x", emptyList(), emptyList(), listOf(c), 0), "")
        compose.setContent { MaterialTheme { AppProfileView({}, {}, source = { r }, now = { now }, embedded = true) } }
        loaded()
        compose.onNodeWithTag(AppProfileTags.USER).assertIsDisplayed()
        compose.onNodeWithText("MISSING", useUnmergedTree = true).performScrollTo().assertIsDisplayed()
        compose.onNodeWithTag(AppProfileTags.REFRESH).assertIsDisplayed()
        compose.onNodeWithTag(AppProfileTags.SYNC_NOW).assertIsDisplayed()
        assertTrue(compose.onAllNodesWithTag(AppProfileTags.CLOSE).fetchSemanticsNodes().isEmpty())
        assertTrue(compose.onAllNodesWithTag(AppProfileTags.OPEN_ACCOUNT).fetchSemanticsNodes().isEmpty())
    }

    /** #2264 field parity: every field and action of the sheet before the rebuild is still on it. */
    @Test fun `every field and action of the previous sheet is still there (parity)`() {
        show(AccountClient.ProfileResult(AppProfileContract.Profile("Ada", "ada@x", emptyList(), emptyList(), emptyList(), 0), ""))
        loaded()
        for (text in listOf("Profile", "Connected user", "Ada", "ada@x", "Last synced: never: no credential is declared for this app",
            "Credentials shared with this app (0); fingerprints only, a value is never shown.", "Cloud Account declares no credential for this app.",
            "Refresh", "Sync now", "Cloud Account", "Close")) compose.onNodeWithText(text).performScrollTo().assertIsDisplayed()
    }

    @Test fun `a sync run with nothing to hand over is shown as run, with its result`() {
        val r = AccountClient.ProfileResult(AppProfileContract.Profile("Ada", "", emptyList(), emptyList(), emptyList(), 0), "")
        compose.setContent { MaterialTheme { AppProfileView({}, {}, source = { r }) } }
        loaded()
        compose.onNodeWithTag(AppProfileTags.SYNC_NOW).performClick()
        compose.waitUntil(5000) { compose.onAllNodesWithText("Last sync run: just now · no credential is declared for this app").fetchSemanticsNodes().isNotEmpty() }
    }

    @Test fun `data sources are read by package, a build suffix included, and linked to the repo`() {
        val json = """{"schemaVersion":1,"owner":"o","apps":{"a.b":{"app":"x","data_sources":[{"repo":"r","role":"reads","data":"d","transport":"web","visibility":"private"}]}}}"""
        val s = DataSources.forPackage(json, "a.b.debug")!!.single()
        assertEquals("https://github.com/o/r", s.url)
        assertEquals("reads · private · web page built from the repo", s.line)
        assertEquals(null, DataSources.forPackage(json, "a.c"))
    }

    @Test fun `before the first sync the section says so and offers sync and open`() {
        val reads = java.util.concurrent.atomic.AtomicInteger()
        val asked = java.util.concurrent.atomic.AtomicInteger()
        compose.setContent { MaterialTheme { DataSourcesSection(
            source = { reads.incrementAndGet(); flowOf<String?>(null) },
            sync = { asked.incrementAndGet(); "" },
            status = { DataSources.Status("", 0L, "") }) } }
        compose.onNodeWithText("Never synced").assertIsDisplayed()
        compose.onNodeWithTag(DataSources.OPEN_TAG).assertIsDisplayed()
        compose.onNodeWithTag(DataSources.SYNC_TAG).performClick()
        compose.waitUntil(5000) { reads.get() == 2 }
        assertEquals("Sync asks Cloud Store, it does not only read again", 1, asked.get())
    }

    @Test fun `a failed sync shows its reason, and the version and time of the copy kept`() {
        val now = System.currentTimeMillis()
        compose.setContent { MaterialTheme { DataSourcesSection(source = { flowOf<String?>(null) }, status = { DataSources.status("""{"manifestVersion":"abc123","syncedAt":$now,"error":"manifest: HTTP 503"}""") }) } }
        compose.onNodeWithTag(DataSources.STATE_TAG).assertIsDisplayed()
        compose.onNodeWithText("Manifest abc123", substring = true).assertIsDisplayed()
        compose.onNodeWithText("Sync failed: manifest: HTTP 503").assertIsDisplayed()
    }

    @Test fun `after sync every field of a source is shown`() {
        val pkg = RuntimeEnvironment.getApplication().packageName
        val json = """{"schemaVersion":1,"owner":"o","apps":{"$pkg":{"app":"x","data_sources":[{"repo":"r","role":"manages","data":"what it holds","transport":"git","visibility":"public"}]}}}"""
        compose.setContent { MaterialTheme { DataSourcesSection(source = { flowOf<String?>(json) }) } }
        for (text in listOf("Data sources (1)", "r", "what it holds", "manages · public · git / gh")) compose.onNodeWithText(text, useUnmergedTree = true).assertIsDisplayed()
    }

    /** The served file (tests run in the module's directory): the schema and nothing else, one short line per field, no credential shape. */
    @Test fun `the served data-sources file parses for every app and carries no secret or content`() {
        val file = java.io.File("../../../data/fleet/data-sources.json")
        val json = file.readText()
        val root = org.json.JSONObject(json)
        assertEquals(1, root.getInt("schemaVersion"))
        assertEquals(setOf("schemaVersion", "_doc", "owner", "apps"), root.keys().asSequence().toSet())
        val apps = root.getJSONObject("apps")
        for (pkg in apps.keys()) {
            val raw = apps.getJSONObject(pkg).getJSONArray("data_sources")
            // #2264 an app that declares no repository says why, and only that app does
            assertEquals(pkg, setOf("app", "data_sources") + if (raw.length() == 0) setOf("none_reason") else emptySet(), apps.getJSONObject(pkg).keys().asSequence().toSet())
            for (i in 0 until raw.length()) {
                val o = raw.getJSONObject(i)
                assertEquals(setOf("repo", "role", "data", "transport", "visibility"), o.keys().asSequence().toSet())
                for (k in o.keys()) assertTrue("$pkg $k", o.getString(k).length in 1..100 && '\n' !in o.getString(k))
            }
            assertEquals(raw.length(), DataSources.forPackage(json, pkg)!!.size)
        }
        assertTrue(!Regex("gh[pousr]_|github_pat_|AKIA|BEGIN [A-Z ]*KEY|(?i)(password|token|secret)\\s*[=:]|[A-Fa-f0-9]{32}").containsMatchIn(json))
    }
}
