package com.diegonmarcos.cloudsuperintel

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onChild
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import com.diegonmarcos.cloudsuperintel.ui.TopicsScreen
import com.diegonmarcos.cloudsuperintel.ui.TopicsTags
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.LocalDateTime
import java.time.ZoneOffset

/** #2083 The Topics screen as Telegram draws it: folder tabs and rows, the group's left rail with its accent bar, the header pill, the pane and the composer. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w412dp-h915dp-port-420dpi")
class TopicsUiTest {
    @get:Rule val compose = createComposeRule()

    private val decl = TopicsDecl.parse(Data.buildJson().getJSONObject("topics").toString())
    private fun ms(d: Int, h: Int) = LocalDateTime.of(2026, 12, d, h, 0).toInstant(ZoneOffset.UTC).toEpochMilli()
    private val now = ms(11, 10)

    private fun channels() = decl.groups[0].topics.map { t ->
        ChannelInfo("id-${t.t}", decl.channelName(t.g, t.t), """cloud-chat-group:{"v":1,"g":"${t.g}","gn":"${t.gn}","t":"${t.t}","l":"${t.l}","o":${t.o},"i":"${t.i}","pin":${t.pin},"gen":false,"ca":false}""")
    }

    private fun data(live: Boolean = true): TopicsData {
        val groups = TopicGroups.derive(if (live) channels() else emptyList(), decl)
        if (!live) return TopicsData(decl, DmChat(null, decl.dmLabel), groups)
        fun msg(id: String, c: String, d: Int, text: String) = TopicMessage(id, c, "Cloud_bot_C3_Infra", text, ms(d, 18), false)
        return TopicsData(
            decl, DmChat("dm-1", decl.dmLabel), groups,
            last = mapOf("id-summary" to LastPost("Cloud_bot_C3_Infra", "Backlog status", ms(9, 18)), "dm-1" to LastPost("c3-bot", "hello", ms(7, 8))),
            unread = mapOf("id-summary" to 2, "id-done" to 1),
            messages = mapOf("id-summary" to listOf(msg("s1", "id-summary", 9, "Backlog status 1"), msg("s2", "id-summary", 9, "Backlog status 2")), "id-done" to listOf(msg("d1", "id-done", 10, "3 done")), "dm-1" to listOf(TopicMessage("m1", "dm-1", "c3-bot", "hello", ms(7, 8), false))),
        )
    }

    private fun render(d: TopicsData, sent: MutableList<Pair<String, String>> = mutableListOf()) {
        compose.setContent { com.diegonmarcos.cloudsuperintel.ui.SiTheme { TopicsScreen(d, { c, t -> sent += c to t }, nowMs = now, zone = ZoneOffset.UTC) } }
    }

    @Test fun theListHasTheFolderTabsAndTheTwoDefaultChats() {
        render(data())
        for (f in decl.folders) compose.onNodeWithTag(TopicsTags.folder(f.id)).assertIsDisplayed()
        compose.onNodeWithTag(TopicsTags.row(TopicsView.DM_KEY)).assertIsDisplayed()
        compose.onNodeWithTag(TopicsTags.row("c3-bot")).assertIsDisplayed()
        compose.onNodeWithTag(TopicsTags.rowBadge("c3-bot"), useUnmergedTree = true).onChild().assertTextEquals("3")
        compose.onNodeWithTag(TopicsTags.folderBadge("unread"), useUnmergedTree = true).onChild().assertTextEquals("1")
    }

    @Test fun aFolderFiltersTheList() {
        render(data())
        compose.onNodeWithTag(TopicsTags.folder("dm")).performClick()
        compose.onNodeWithTag(TopicsTags.row(TopicsView.DM_KEY)).assertIsDisplayed()
        compose.onAllNodesWithTag(TopicsTags.row("c3-bot")).assertCountEquals(0)
        compose.onNodeWithTag(TopicsTags.folder("unread")).performClick()
        compose.onNodeWithTag(TopicsTags.row("c3-bot")).assertIsDisplayed()
        compose.onAllNodesWithTag(TopicsTags.row(TopicsView.DM_KEY)).assertCountEquals(0)
    }

    @Test fun theGroupOpensWithTheLeftRailInTheOwnersOrder() {
        render(data())
        compose.onNodeWithTag(TopicsTags.row("c3-bot")).performClick()
        compose.onNodeWithTag(TopicsTags.RAIL).assertIsDisplayed()
        compose.onNodeWithTag(TopicsTags.RAIL_LAYOUT).assertIsDisplayed()
        compose.onNodeWithTag(TopicsTags.RAIL_ALL).assertIsDisplayed()
        compose.onNodeWithTag(TopicsTags.RAIL_NEW).assertIsDisplayed()
        for (t in decl.groups[0].topics) compose.onNodeWithTag(TopicsTags.railTopic(t.t)).assertExists()
        compose.onNodeWithTag(TopicsTags.pin("summary"), useUnmergedTree = true).assertExists()          // the pinned topic has its glyph
        compose.onAllNodesWithTag(TopicsTags.pin("questions"), useUnmergedTree = true).assertCountEquals(0)
        compose.onNodeWithTag(TopicsTags.HEADER_COUNT).assertTextEquals("3 messages")   // All: the 2 + 1 posts of the topics that have some
    }

    @Test fun theSelectedTopicHasTheAccentBarAndTheHeaderPill() {
        render(data())
        compose.onNodeWithTag(TopicsTags.row("c3-bot")).performClick()
        compose.onNodeWithTag(TopicsTags.accent("all"), useUnmergedTree = true).assertExists()
        compose.onNodeWithTag(TopicsTags.railTopic("summary")).performClick()
        compose.onNodeWithTag(TopicsTags.accent("summary"), useUnmergedTree = true).assertExists()
        compose.onAllNodesWithTag(TopicsTags.accent("all"), useUnmergedTree = true).assertCountEquals(0)
        compose.onNodeWithTag(TopicsTags.HEADER_TITLE).assertTextEquals("# Summary")
        compose.onNodeWithTag(TopicsTags.HEADER_COUNT).assertTextEquals("2 messages")
        compose.onNodeWithTag(TopicsTags.bubble("s1")).assertIsDisplayed()
        compose.onNodeWithTag(TopicsTags.railTopic("done")).performClick()
        compose.onNodeWithTag(TopicsTags.HEADER_TITLE).assertTextEquals("# Done")
        compose.onNodeWithTag(TopicsTags.HEADER_COUNT).assertTextEquals("1 message")
    }

    @Test fun theComposerWritesToTheSelectedTopicsChannel() {
        val sent = mutableListOf<Pair<String, String>>()
        render(data(), sent)
        compose.onNodeWithTag(TopicsTags.row("c3-bot")).performClick()
        compose.onNodeWithTag(TopicsTags.railTopic("questions")).performClick()
        compose.onNodeWithTag(TopicsTags.MIC).assertIsDisplayed()
        compose.onNodeWithTag(TopicsTags.INPUT).performTextInput("what is open?")
        compose.onNodeWithTag(TopicsTags.SEND).performClick()
        assertEquals(listOf("id-questions" to "what is open?"), sent)
    }

    @Test fun theDirectChatIsThePaneAloneWithItsComposer() {
        val sent = mutableListOf<Pair<String, String>>()
        render(data(), sent)
        compose.onNodeWithTag(TopicsTags.row(TopicsView.DM_KEY)).performClick()
        compose.onAllNodesWithTag(TopicsTags.RAIL).assertCountEquals(0)
        compose.onNodeWithTag(TopicsTags.HEADER_TITLE).assertTextEquals(decl.dmLabel)
        compose.onNodeWithTag(TopicsTags.bubble("m1")).assertIsDisplayed()
        compose.onNodeWithTag(TopicsTags.INPUT).performTextInput("hi")
        compose.onNodeWithTag(TopicsTags.SEND).performClick()
        assertEquals(listOf("dm-1" to "hi"), sent)
    }

    @Test fun withNoServerTheDeclaredGroupShowsEmptyAndWaiting() {
        render(data(live = false))
        compose.onNodeWithTag(TopicsTags.row("c3-bot")).assertIsDisplayed()
        compose.onNodeWithTag(TopicsTags.row("c3-bot")).performClick()
        compose.onNodeWithTag(TopicsTags.NOTE).assertIsDisplayed()
        for (t in decl.groups[0].topics) compose.onNodeWithTag(TopicsTags.railTopic(t.t)).assertExists()
        compose.onNodeWithTag(TopicsTags.HEADER_COUNT).assertTextEquals("0 messages")
    }
}
