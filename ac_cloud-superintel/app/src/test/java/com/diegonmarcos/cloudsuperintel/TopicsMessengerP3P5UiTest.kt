package com.diegonmarcos.cloudsuperintel

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import com.diegonmarcos.cloudsuperintel.ui.TopicsScreen
import com.diegonmarcos.cloudsuperintel.ui.TopicsTags
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.ZoneOffset

/** #2103 P3/P5 on screen: the "Load older" row, an unsent message with Retry / Discard, an expired attachment. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w412dp-h915dp-port-420dpi")
class TopicsMessengerP3P5UiTest {
    @get:org.junit.Rule val resourcesContext = com.diegonmarcos.cloudsuperintel.ComposeResourcesContext()
    @get:Rule val compose = createComposeRule()
    private val decl = TopicsDecl.parse(Data.buildJson().getJSONObject("topics").toString())

    @Test fun theDirectChatShowsLoadOlderTheOutboxStateAndAnExpiredFile() {
        val older = mutableListOf<List<String>>(); var retried = 0; val discarded = mutableListOf<String>()
        val d = TopicsData(
            decl, DmChat("dm-1", decl.dmLabel), TopicGroups.derive(emptyList(), decl),
            messages = mapOf("dm-1" to listOf(
                TopicMessage("f1", "dm-1", "c3-bot", "", 1_000, false, files = listOf(ChatFile("f1", "old.md", 6, "text/markdown", expired = true))),
                TopicMessage("out-1", "dm-1", "me", "are you there?", 2_000, true, pending = TopicsOutbox.FAILED),
            )),
            older = setOf("dm-1"),
        )
        compose.setContent { com.diegonmarcos.cloudsuperintel.ui.SiTheme {
            TopicsScreen(d, { _, _ -> }, nowMs = 3_000, zone = ZoneOffset.UTC, onLoadOlder = { older += it }, onRetry = { retried++ }, onDiscard = { discarded += it })
        } }
        compose.onNodeWithTag(TopicsTags.row(TopicsView.DM_KEY)).performClick()
        compose.onNodeWithTag(TopicsTags.LOAD_OLDER).assertIsDisplayed().performClick()
        assertEquals(listOf(listOf("dm-1")), older)
        compose.onNodeWithTag(TopicsTags.pending("out-1"), useUnmergedTree = true).assertExists()
        compose.onNodeWithTag(TopicsTags.retry("out-1"), useUnmergedTree = true).performClick()
        compose.onNodeWithTag(TopicsTags.discard("out-1"), useUnmergedTree = true).performClick()
        assertEquals(1, retried); assertEquals(listOf("out-1"), discarded)
        compose.onNodeWithTag(TopicsTags.expired("f1"), useUnmergedTree = true).assertExists()
    }
}
