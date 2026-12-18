package com.diegonmarcos.superapp.bottomnav

import android.content.ComponentName
import androidx.activity.ComponentActivity
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.diegonmarcos.superapp.fleetendpoints.AppProfileContract
import com.diegonmarcos.superapp.fleetendpoints.android.AccountClient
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
        compose.onNodeWithText("Connected user: Ada · ada@x").assertIsDisplayed()
        compose.onNodeWithTag(AppProfileTags.state(c.id)).assertIsDisplayed()
        compose.onNodeWithText("fingerprint: ${c.fingerprint}").assertIsDisplayed()
        compose.onNodeWithText("issuer: github.com").assertIsDisplayed()
        compose.onNodeWithText("audience: api.github.com").assertIsDisplayed()
        compose.onNodeWithText("received by: com.diegonmarcos.cloudstore").assertIsDisplayed()
        assertTrue(AppProfileContract.carriesNone(AppProfileFormat.lines(c, now).joinToString { it.second }, listOf(secret)))
    }

    @Test fun `a missing scoped token reads missing with the owner action`() {
        val c = cred("git.github_store_token", AppProfileContract.State.MISSING, "").copy(note = AppProfileContract.MISSING_SCOPED)
        show(AccountClient.ProfileResult(AppProfileContract.Profile("", "", emptyList(), emptyList(), listOf(c), 0), ""))
        loaded()
        compose.onNodeWithText("GitHub read token · MISSING").assertIsDisplayed()
        compose.onNodeWithText(AppProfileContract.MISSING_SCOPED).assertIsDisplayed()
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
        compose.onNodeWithText("GitHub read token · MISSING").assertIsDisplayed()
        compose.onNodeWithTag(AppProfileTags.REFRESH).assertIsDisplayed()
        compose.onNodeWithTag(AppProfileTags.SYNC_NOW).assertIsDisplayed()
        assertTrue(compose.onAllNodesWithTag(AppProfileTags.CLOSE).fetchSemanticsNodes().isEmpty())
        assertTrue(compose.onAllNodesWithTag(AppProfileTags.OPEN_ACCOUNT).fetchSemanticsNodes().isEmpty())
    }
}
