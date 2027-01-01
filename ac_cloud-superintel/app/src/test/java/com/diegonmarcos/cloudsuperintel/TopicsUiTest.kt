package com.diegonmarcos.cloudsuperintel

import com.diegonmarcos.testshots.Shots
import androidx.compose.foundation.background
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsDisplayed
import org.junit.Assert.assertTrue
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onChild
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import com.diegonmarcos.cloudsuperintel.ui.PollTags
import com.diegonmarcos.cloudsuperintel.ui.TopicsScreen
import com.diegonmarcos.cloudsuperintel.ui.TopicsTags
import com.github.takahirom.roborazzi.captureRoboImage
import androidx.compose.ui.test.onRoot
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
    @get:org.junit.Rule val resourcesContext = com.diegonmarcos.cloudsuperintel.ComposeResourcesContext()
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

    // ── #2087 c3-bot polls, Telegram's look ──

    private fun renderPoll(poll: com.diegonmarcos.superapp.chat.MattermostPoll, me: String = "zed", votes: MutableList<List<Int>> = mutableListOf(), shot: String? = null) {
        val m = TopicMessage("poll1", "dm-1", "c3-bot", "Lunch?", ms(9, 18), false, poll)
        val d = TopicsData(decl, DmChat("dm-1", decl.dmLabel), TopicGroups.derive(emptyList(), decl), messages = mapOf("dm-1" to listOf(m)), meName = me)
        compose.setContent { com.diegonmarcos.cloudsuperintel.ui.SiTheme { TopicsScreen(d, { _, _ -> }, onVote = { _, c -> votes += c }, nowMs = now, zone = ZoneOffset.UTC) } }
        compose.onNodeWithTag(TopicsTags.row(TopicsView.DM_KEY)).performClick()
        compose.onNodeWithTag(PollTags.poll("poll1")).assertIsDisplayed()
        if (shot != null) {
            val path = "src/test/snapshots/si/topics-poll-$shot.png"
            compose.onRoot().fetchSemanticsNode().size.let { Shots.record(java.io.File(path), it.width, it.height) { own -> compose.onRoot().captureRoboImage(own.path) } }
        }
    }

    @Test fun beforeIVoteEachOptionIsARadioWithNoResults() {
        val votes = mutableListOf<List<Int>>()
        renderPoll(PollFixture.poll(), votes = votes, shot = "before")
        for (i in 0..2) { compose.onNodeWithTag(PollTags.radio("poll1", i), useUnmergedTree = true).assertExists(); compose.onAllNodesWithTag(PollTags.percent("poll1", i), useUnmergedTree = true).assertCountEquals(0) }
        compose.onNodeWithTag(PollTags.total("poll1"), useUnmergedTree = true).assertTextEquals("3 votes")
        compose.onAllNodesWithTag(PollTags.vote("poll1")).assertCountEquals(0)
        compose.onNodeWithTag(PollTags.option("poll1", 1)).performClick()
        assertEquals(listOf(listOf(1)), votes)   // single choice: one tap votes
    }

    @Test fun afterIVoteThePercentagesBarsAndMyCheckShow() {
        renderPoll(PollFixture.poll(), me = "ann", shot = "after")
        compose.onNodeWithTag(PollTags.percent("poll1", 0), useUnmergedTree = true).assertTextEquals("67%")
        compose.onNodeWithTag(PollTags.percent("poll1", 1), useUnmergedTree = true).assertTextEquals("33%")
        compose.onNodeWithTag(PollTags.percent("poll1", 2), useUnmergedTree = true).assertTextEquals("0%")
        for (i in 0..1) compose.onNodeWithTag(PollTags.bar("poll1", i), useUnmergedTree = true).assertExists()
        compose.onNodeWithTag(PollTags.check("poll1", 0), useUnmergedTree = true).assertExists()   // ann is in option 0
        compose.onAllNodesWithTag(PollTags.check("poll1", 1), useUnmergedTree = true).assertCountEquals(0)
        compose.onAllNodesWithTag(PollTags.radio("poll1", 0), useUnmergedTree = true).assertCountEquals(0)
    }

    @Test fun aClosedPollShowsResultsAndTakesNoVote() {
        val votes = mutableListOf<List<Int>>()
        renderPoll(PollFixture.poll(closed = true), votes = votes)
        compose.onNodeWithTag(PollTags.percent("poll1", 0), useUnmergedTree = true).assertTextEquals("67%")
        compose.onNodeWithTag(PollTags.option("poll1", 2)).performClick()
        assertEquals(emptyList<List<Int>>(), votes)
    }

    @Test fun aMultipleChoicePollTicksThenVotesWithTheButton() {
        val votes = mutableListOf<List<Int>>()
        renderPoll(PollFixture.poll(multiple = true), votes = votes, shot = "multiple")
        compose.onNodeWithTag(PollTags.option("poll1", 2)).performClick()
        compose.onNodeWithTag(PollTags.option("poll1", 0)).performClick()
        assertEquals(emptyList<List<Int>>(), votes)   // ticking does not vote
        compose.onNodeWithTag(PollTags.vote("poll1")).performClick()
        assertEquals(listOf(listOf(0, 2)), votes)
    }

    @Test fun myOwnOptionAgainRetractsAndAMultipleVoteCanBeChanged() {
        val votes = mutableListOf<List<Int>>()
        renderPoll(PollFixture.poll(), me = "ann", votes = votes)
        compose.onNodeWithTag(PollTags.option("poll1", 0)).performClick()
        assertEquals(listOf(emptyList<Int>()), votes)
    }

    @Test fun aMultipleChoiceVoteIsChangedByTickingAndPressingVote() {
        val votes = mutableListOf<List<Int>>()
        renderPoll(PollFixture.poll(multiple = true), me = "ann", votes = votes)   // ann holds option 0
        compose.onAllNodesWithTag(PollTags.vote("poll1")).assertCountEquals(0)      // nothing changed yet
        compose.onNodeWithTag(PollTags.option("poll1", 2)).performClick()
        compose.onNodeWithTag(PollTags.vote("poll1")).performClick()
        assertEquals(listOf(listOf(0, 2)), votes)
    }

    /** #2103 this run's own shot directory (the debug and release test tasks run at the same time; the Android test classpath has no process id). */
    private val shotRun = java.util.UUID.randomUUID().toString()

    /** One node's pixels, rendered by roborazzi (captureToImage waits for a hardware redraw Robolectric never delivers) into build/topics-shots and read back. */
    private fun shot(tag: String, name: String): android.graphics.Bitmap {
        // #2103 one directory per test JVM: the debug and release unit-test tasks run in parallel and used to write and read the SAME file,
        // so one task could decode the other's half-written PNG (decodeFile null, seen on the x86_64 Ship of 261a367f)
        val f = java.io.File("build/topics-shots/run-$shotRun").apply { mkdirs() }.resolve("$name.png")
        return compose.onNodeWithTag(tag).fetchSemanticsNode().size.let { Shots.record(f, it.width, it.height) { own -> compose.onNodeWithTag(tag).captureRoboImage(own.path) } }
    }

    private fun same(a: android.graphics.Bitmap, b: android.graphics.Bitmap): Boolean {
        if (a.width != b.width || a.height != b.height) return false
        for (y in 0 until a.height) for (x in 0 until a.width) if (a.getPixel(x, y) != b.getPixel(x, y)) return false
        return true
    }

    /**
     * #2093 The chat row the Topics list draws and the fleet's shared one (libs:ui-kit KitChatRow, which the SuperApp's Inboxes board draws too) are the same
     * pixels for the same words: the list's own row, then a standalone KitChatRow in the same theme and background. Planted: a standalone row with another unread
     * count must differ, or the comparison proves nothing.
     */
    @Test fun theListRowIsTheSharedChatRowPixelForPixel() {
        val d = data()
        val row = TopicsView.rows(d).first { it.key == "c3-bot" }
        var standalone by androidx.compose.runtime.mutableStateOf(0)
        compose.setContent {
            com.diegonmarcos.cloudsuperintel.ui.SiTheme {
                if (standalone == 0) TopicsScreen(d, { _, _ -> }, nowMs = now, zone = ZoneOffset.UTC)
                else androidx.compose.foundation.layout.Box(androidx.compose.ui.Modifier.fillMaxSize().background(androidx.compose.material3.MaterialTheme.colorScheme.background)) {
                    com.diegonmarcos.superapp.uikit.KitChatRow(
                        name = row.name, avatar = row.avatar, avatarColor = androidx.compose.ui.graphics.Color(TopicsView.avatarColor(row.name)),
                        time = TopicsView.timeLabel(row.atMs, now, ZoneOffset.UTC), line = (if (row.sender.isNotEmpty()) row.sender + ": " else "") + row.preview.replace('\n', ' '),
                        unread = row.unread + (if (standalone == 2) 1 else 0), onClick = {}, modifier = androidx.compose.ui.Modifier.testTag("std-row"), topicLine = row.topicLine,
                    )
                }
            }
        }
        val own = shot(TopicsTags.row("c3-bot"), "topics-row-own")
        standalone = 1; compose.waitForIdle()
        val kit = shot("std-row", "topics-row-kit")
        assertTrue("the Topics list's row differs from KitChatRow for the same words (${own.width}x${own.height} vs ${kit.width}x${kit.height})", same(own, kit))
        standalone = 2; compose.waitForIdle()
        assertTrue("planted: a different unread count must not compare equal", !same(own, shot("std-row", "topics-row-planted")))
    }
}
