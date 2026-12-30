package com.diegonmarcos.cloudinbox

import android.app.Application
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.diegonmarcos.fleet.platform.FixtureAppPlatform
import com.diegonmarcos.fleet.platform.FleetPlatform
import com.diegonmarcos.fleet.platform.FleetReply
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** #2498 every screen draws: each section with no account, and a Mattermost conversation with its message menu. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class ScreensTest {
    @get:Rule val compose = createComposeRule()

    private fun open(section: String, platform: FixtureAppPlatform = FixtureAppPlatform()) {
        FleetPlatform.install(platform)
        compose.setContent { AppRoot(platform, section) }
    }

    private fun shows(tag: String) = compose.onNodeWithTag(tag).assertIsDisplayed()

    @Test fun `messages with no account`() {
        open("messages")
        shows("screen_messages")
        shows("tab_archive")
        compose.onNodeWithText("Connect an account").assertIsDisplayed()
    }

    @Test fun `accounts lists the declared networks`() {
        open("accounts")
        shows("screen_accounts")
        shows("network_whatsapp")
    }

    @Test fun `workspaces with no account`() {
        open("workspaces")
        shows("screen_workspaces")
    }

    @Test fun `spaces with no account`() {
        open("spaces")
        shows("screen_spaces")
    }

    @Test fun `home draws the grid`() {
        open("home")
        shows("screen_home")
    }

    @Test fun `a Mattermost conversation and its message menu`() {
        val base = "https://m/api/v4"
        val replies = mapOf(
            "$base/users/me/teams" to """[{"id":"t1","display_name":"Team"}]""",
            "$base/users/me/teams/t1/channels/members" to "[]",
            "$base/users/me/teams/t1/channels" to """[{"id":"c1","type":"O","display_name":"General","total_msg_count":0,"last_post_at":5}]""",
            "$base/channels/c1/posts?per_page=60" to
                """{"posts":{"p1":{"id":"p1","user_id":"u1","message":"hello","create_at":5,
                "metadata":{"files":[{"id":"f1","name":"a.pdf","mime_type":"application/pdf"}]}}}}""",
            "$base/channels/members/me/view" to "{}",
            "$base/users/ids" to """[{"id":"u1","username":"me"}]""",
        ).mapValues { FleetReply(200, it.value) }
        val account = mapOf("mattermost.server" to "https://m", "mattermost.user" to "u1", "mattermost.token" to "tok")
        open("messages", FixtureAppPlatform(replies, kvInitial = mapOf("secure:accounts" to account)))
        compose.waitUntil(5_000) { compose.onAllNodesWithText("General").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("General").performClick()
        shows("screen_conversation")
        shows("attach")
        compose.waitUntil(5_000) { compose.onAllNodesWithText("hello").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithTag("message_actions_p1").performClick()
        listOf("react_+1", "menu_reply", "download_f1", "menu_edit", "menu_delete").forEach { shows(it) }
    }
}
