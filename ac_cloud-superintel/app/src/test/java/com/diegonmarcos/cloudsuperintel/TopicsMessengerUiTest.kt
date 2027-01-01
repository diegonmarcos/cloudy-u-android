package com.diegonmarcos.cloudsuperintel

import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.longClick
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

/** #2092 P5/P7 on screen: a source's note sits with its own chats, plain Cloud Chat conversations open, and the messenger actions (search, reply, react, attachment, attach, offline) are there. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w412dp-h915dp-port-420dpi")
class TopicsMessengerUiTest {
    @get:org.junit.Rule val resourcesContext = com.diegonmarcos.cloudsuperintel.ComposeResourcesContext()
    @get:Rule val compose = createComposeRule()

    private val decl = TopicsDecl.parse(Data.buildJson().getJSONObject("topics").toString())
    private val now = 1_765_000_000_000L

    private fun channels() = decl.groups[0].topics.map { t ->
        ChannelInfo("feed-${t.t}", decl.channelName(t.g, t.t), """${decl.prefix}{"v":1,"g":"${t.g}","gn":"${t.gn}","t":"${t.t}","l":"${t.l}","o":${t.o},"i":"${t.i}","pin":${t.pin},"gen":false,"ca":false}""")
    }

    private fun data(notes: Map<String, String> = emptyMap(), offline: Boolean = false): TopicsData {
        val bot = { id: String, text: String, at: Long, replyTo: String, rx: List<ChatReaction>, files: List<ChatFile> -> TopicMessage(id, "feed-summary", "C3-bot", text, at, false, null, replyTo, rx, files) }
        val town = listOf(TopicMessage("t1", "town", "ann", "lunch at noon? the relay plan is attached", now - 5000, false, null, "", listOf(ChatReaction("thumbsup", 2, false)), listOf(ChatFile("fa", "plan.pdf", 2048, "application/pdf"))))
        return TopicsData(
            decl, DmChat("feed-direct", decl.dmLabel), TopicGroups.derive(channels(), decl),
            last = mapOf("town" to LastPost("ann", "lunch", now - 5000)),
            messages = mapOf(
                "feed-summary" to listOf(bot("s1", "Backlog status", now - 9000, "", emptyList(), emptyList()), bot("s2", "got it", now - 8000, "s1", listOf(ChatReaction("tada", 1, true)), emptyList())),
                "town" to town,
            ),
            others = listOf(OtherChat("town", "Town Square", "channel", Sources.CHAT)), sourceNotes = notes, offline = offline,
        )
    }

    private fun render(d: TopicsData, replies: MutableList<Triple<String, String, String>> = mutableListOf(), reacts: MutableList<Pair<String, String>> = mutableListOf(), attaches: MutableList<String> = mutableListOf(), files: MutableList<String> = mutableListOf()) {
        compose.setContent {
            com.diegonmarcos.cloudsuperintel.ui.SiTheme {
                TopicsScreen(d, { c, t -> replies += Triple(c, t, "") }, nowMs = now, zone = ZoneOffset.UTC,
                    onReply = { c, t, r -> replies += Triple(c, t, r) }, onReact = { p, e -> reacts += p to e }, onAttach = { attaches += it }, onOpenFile = { files += it.name })
            }
        }
    }

    @Test fun aSourceThatIsDownSaysSoNextToItsOwnChatsAndTheC3BotCarriesNoLoginNote() {
        render(data(notes = mapOf(Sources.CHAT to "Mattermost login is not set: enter it in Cloud Account > App credentials")))
        compose.onNodeWithTag(TopicsTags.sourceNote(Sources.CHAT)).assertIsDisplayed().assertTextContains("Mattermost login", substring = true)
        compose.onAllNodesWithTag(TopicsTags.sourceNote(Sources.FEED)).assertCountEquals(0)
        compose.onNodeWithTag(TopicsTags.row("c3-bot")).assertIsDisplayed()
        compose.onNodeWithTag(TopicsTags.row("c3-bot")).performClick()
        compose.onAllNodesWithTag(TopicsTags.NOTE).assertCountEquals(0)   // the group is open and shows no "waiting" or login line
    }

    @Test fun theOfflineCopyIsLabelled() {
        render(data(offline = true)); compose.onNodeWithTag(TopicsTags.OFFLINE).assertIsDisplayed()
        compose.onAllNodesWithTag(TopicsTags.OFFLINE).assertCountEquals(1)
    }

    @Test fun aPlainCloudChatConversationIsAListedChatThatOpens() {
        render(data())
        compose.onNodeWithTag(TopicsTags.row(TopicsView.OTHER_PREFIX + "town")).assertIsDisplayed().performClick()
        compose.onNodeWithTag(TopicsTags.HEADER_TITLE).assertTextEquals("Town Square")
        compose.onNodeWithTag(TopicsTags.bubble("t1")).assertIsDisplayed()
        compose.onNodeWithTag(TopicsTags.reaction("t1", "thumbsup"), useUnmergedTree = true).assertExists()
        compose.onNodeWithTag(TopicsTags.file("t1"), useUnmergedTree = true).assertExists()
    }

    @Test fun searchingFindsMessagesAndTheHitOpensItsChat() {
        render(data())
        compose.onNodeWithTag(TopicsTags.SEARCH).performTextInput("relay plan")
        compose.onNodeWithTag(TopicsTags.hit("t1")).assertIsDisplayed().performClick()
        compose.onNodeWithTag(TopicsTags.HEADER_TITLE).assertTextEquals("Town Square")
    }

    @Test fun aReplyShowsTheQuotedMessageAndTheReactionChipsAndTappingOneToggles() {
        val reacts = mutableListOf<Pair<String, String>>()
        render(data(), reacts = reacts)
        compose.onNodeWithTag(TopicsTags.row("c3-bot")).performClick()
        compose.onNodeWithTag(TopicsTags.quote("s2"), useUnmergedTree = true).assertExists()
        compose.onNodeWithTag(TopicsTags.reaction("s2", "tada"), useUnmergedTree = true).performClick()
        assertEquals(listOf("s2" to "tada"), reacts)
    }

    @Test fun longPressOpensTheMenuReplyThenSendCarriesTheTarget() {
        val replies = mutableListOf<Triple<String, String, String>>()
        render(data(), replies)
        compose.onNodeWithTag(TopicsTags.row("c3-bot")).performClick()
        compose.onNodeWithTag(TopicsTags.railTopic("summary")).performClick()
        compose.onNodeWithTag(TopicsTags.bubble("s1")).performTouchInput { longClick() }
        compose.onNodeWithTag(TopicsTags.menuReply("s1")).performClick()
        compose.onNodeWithTag(TopicsTags.REPLY_BAR).assertIsDisplayed()
        compose.onNodeWithTag(TopicsTags.INPUT).performTextInput("thanks")
        compose.onNodeWithTag(TopicsTags.SEND).performClick()
        assertEquals(listOf(Triple("feed-summary", "thanks", "s1")), replies)
        compose.onAllNodesWithTag(TopicsTags.REPLY_BAR).assertCountEquals(0)
    }

    @Test fun theMenuReactsWithAQuickEmoji() {
        val reacts = mutableListOf<Pair<String, String>>()
        render(data(), reacts = reacts)
        compose.onNodeWithTag(TopicsTags.row("c3-bot")).performClick()
        compose.onNodeWithTag(TopicsTags.bubble("s1")).performTouchInput { longClick() }
        compose.onNodeWithTag(TopicsTags.menuReact("s1", "heart")).performClick()
        assertEquals(listOf("s1" to "heart"), reacts)
    }

    @Test fun attachAsksTheHostForTheChatsChannelAndAnAttachmentOpens() {
        val attaches = mutableListOf<String>(); val files = mutableListOf<String>()
        render(data(), attaches = attaches, files = files)
        compose.onNodeWithTag(TopicsTags.row(TopicsView.OTHER_PREFIX + "town")).performClick()
        compose.onNodeWithTag(TopicsTags.ATTACH).performClick()
        assertEquals(listOf("town"), attaches)
        compose.onNodeWithTag(TopicsTags.file("t1"), useUnmergedTree = true).performClick()
        assertEquals(listOf("plan.pdf"), files)
    }

}
