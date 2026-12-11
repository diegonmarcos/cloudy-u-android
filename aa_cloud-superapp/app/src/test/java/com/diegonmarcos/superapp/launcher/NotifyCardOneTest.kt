package com.diegonmarcos.superapp.launcher

import android.app.Application
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.test.core.app.ApplicationProvider
import com.diegonmarcos.superapp.notificationcenter.NotifyBackground
import com.diegonmarcos.superapp.notificationcenter.BackgroundSection
import com.diegonmarcos.superapp.notificationcenter.BackgroundSection.Live
import com.diegonmarcos.superapp.ui.KitPageHarness
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/**
 * #2060 Notify > Cards: every card of All, Persistents and Background is drawn by ONE composable, [NotifyCard], the replica
 * of the Android notification-centre card. Read from the rendered tree: every text of a Cards view sits inside a NotifyCard
 * container ([ShadeCard.View]), except the page's declared subtitles (the title line, the section and app subtitles, the
 * Background summary); every container carries its app row ([ShadeCard.Header]). A card drawn any other way is text outside
 * a NotifyCard, and the planted cases prove the check red.
 *   O1 All (live alarm card, persistent summary lines, app groups), O2 Persistents (opened and folded badge cards),
 *   O3 Background (every card, opened and folded, and the notification access card), O4 the planted defects are red,
 *   O5 source: the container and the app row are private to ShadeCard.kt and no Cards renderer draws a card shape itself.
 *   O6 #2088 the three states on every page: COLLAPSED at most 1 row, EXPANDED_1 at most 13, EXPANDED_2 every row, measured on
 *      the real cards in each state (a 20-notification group and a 21-row Background card hit each limit exactly).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class, qualifiers = "w412dp-h3000dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class NotifyCardOneTest : KitPageHarness() {
    private val ctx get() = ApplicationProvider.getApplicationContext<Application>()
    private val now = System.currentTimeMillis()

    /** The page subtitles that are not cards (as the Android shade titles its sections). */
    private fun chrome(tag: String) = tag == BadgeCardTags.TITLE ||
        tag.startsWith("badge-section:") || tag.startsWith("badge-summary-section:")

    private fun tag(n: SemanticsNode) = n.config.getOrNull(SemanticsProperties.TestTag).orEmpty()
    private fun chain(n: SemanticsNode) = generateSequence(n) { it.parent }

    /** Every text drawn outside a NotifyCard and outside the declared subtitles; every NotifyCard without its app row. */
    private fun violations(): List<String> {
        val nodes = compose.onAllNodes(SemanticsMatcher("any") { true }, useUnmergedTree = true).fetchSemanticsNodes()
        val loose = nodes.filter { n -> !n.config.getOrNull(SemanticsProperties.Text).isNullOrEmpty() }
            .filter { n -> chain(n).none { it.config.getOrNull(ShadeCard.View) != null || chrome(tag(it)) } }
            .map { "text outside a NotifyCard: " + it.config.getOrNull(SemanticsProperties.Text)!!.joinToString() }
        fun hasHeader(n: SemanticsNode): Boolean = n.config.getOrNull(ShadeCard.Header) != null || n.children.any { hasHeader(it) }
        val headless = nodes.filter { it.config.getOrNull(ShadeCard.View) != null && !hasHeader(it) }.map { "a card without its app row: ${tag(it)}" }
        return loose + headless
    }

    // #2088 Background: one card per declared app; the webserver and the store do not run (gray), Tasks has no daemon card
    private val decls get() = NotifyBackground.declared(ctx) { id ->
        Sections.externalApp(id)?.let { listOf(it.hubPackage, it.installPackage, it.altPackage).filter(String::isNotBlank) }.orEmpty()
    }
    private fun live(lines: Int = 1) = listOf(
        Live("m1", "com.diegonmarcos.comms.mail", "", "fleet_background_service", "Cloud Mail · syncing", "3 unread",
            lines = (1..lines).map { "folder $it: 1 unread" }, ongoing = true, at = now - 5_000,
            actions = listOf(BackgroundSection.Action("Sync now", null))),
    )
    @Composable private fun Background(lines: Int = 1) =
        BackgroundCardsList(decls, live(lines), NotifyBackground.Media("com.spotify.music", "Song", "Artist", true), listenerConnected = true)

    private fun render(content: @Composable () -> Unit) {
        showKit { Column(Modifier.verticalScroll(rememberScrollState())) { content() } }
        compose.waitForIdle()
    }

    @Test fun `O1 All draws every card through NotifyCard`() {
        val st = AggregatorState(ctx, "card-one-all", emptyList(), emptyList())
        val g = GroupView(NotifGroup(key = "pkg.a", label = "App a", sub = "pkg.a", rows = listOf(
            NotifRow(now - 60_000, "Pablo", "Llego tarde", id = "phone:a1"), NotifRow(now - 30_000, "Ana", "Hola", id = "phone:a2")),
            launchPackage = "pkg.a"), GroupChip("2", Tone.OK))
        render {
            BadgeCards(summary = true)
            GroupList(st, listOf(g), shade = true) { }
            Timeline(st, "feed-one", listOf(g.group), null) { }
        }
        assertEquals(emptyList<String>(), violations())
    }

    @Test fun `O2 Persistents draws every card through NotifyCard, opened and folded`() {
        val folded = orderedBadges(ctx).first().id
        BadgeCollapse.set(ctx, folded, true)
        try {
            render { BadgeCards(summary = false) }
            assertEquals(emptyList<String>(), violations())
        } finally { BadgeCollapse.set(ctx, folded, false) }
    }

    @Test fun `O3 Background draws every card through NotifyCard, opened and folded`() {
        val key = BackgroundTags.stageKey("cloud-mail")
        BadgeCollapse.setStage(ctx, key, CardStage.COLLAPSED)
        try {
            render { Background() }
            assertEquals(emptyList<String>(), violations())
            // the same composable as Persistents: one header form, the same chevron, the card's own button drawn as a badge button
            for (d in decls) compose.onNodeWithTagExists(BackgroundTags.card(d.id))
        } finally { BadgeCollapse.setStage(ctx, key, CardStage.EXPANDED_1) }
    }

    @Test fun `O4 a card drawn by anything but NotifyCard is red`() {
        render {
            Background()
            // planted: a card of its own (the shape of the Background rows before), outside NotifyCard
            Column(Modifier.testTag("planted-card")) { Text("Cloud Tasks"); Text("Gym") }
        }
        val v = violations()
        assertTrue("the planted card was not caught: $v", v.any { "Gym" in it } && v.any { "Cloud Tasks" in it })
    }

    /** Every card on screen: its stage (NotifyCard's semantics) and how many rows it draws. */
    private fun cardRows(): List<Pair<CardStage, Int>> {
        fun rows(n: SemanticsNode): Int = (if (n.config.getOrNull(NotifyCardRow) != null) 1 else 0) + n.children.sumOf { rows(it) }
        return compose.onAllNodes(SemanticsMatcher("card") { it.config.getOrNull(ShadeCard.View) != null }, useUnmergedTree = true)
            .fetchSemanticsNodes().map { CardStage.valueOf(it.config[NotifyCardStage]) to rows(it) }
    }

    /** The #2088 limits: COLLAPSED at most 1 row, EXPANDED_1 at most 13, EXPANDED_2 any. */
    private fun limitViolations(cards: List<Pair<CardStage, Int>>): List<String> =
        cards.filter { (s, n) -> n > s.maxRows || (s == CardStage.COLLAPSED && n > 1) || (s == CardStage.EXPANDED_1 && n > 13) }.map { "${it.first} with ${it.second} rows" }

    @Test fun `O6 the three states hold their row limits on All, Persistents and Background`() {
        val st = AggregatorState(ctx, "card-one-limits", emptyList(), emptyList())
        val big = GroupView(NotifGroup(key = "pkg.big", label = "App big", sub = "pkg.big",
            rows = (1..20).map { NotifRow(now - it * 1_000L, "t$it", "b$it", id = "phone:big$it") }, launchPackage = "pkg.big"), GroupChip("20", Tone.OK))
        val ids = orderedBadges(ctx).map { it.id }
        for (stage in CardStage.values()) {
            st.setGroupStage("pkg.big", stage)
            for (id in ids) { BadgeCollapse.setStage(ctx, id, stage); BadgeExpansion.set(ctx, id, BadgeExpansion.of(stage)) }
            for (d in decls) BadgeCollapse.setStage(ctx, BackgroundTags.stageKey(d.id), stage)
            render {
                BadgeCards(summary = true)
                GroupList(st, listOf(big), shade = true) { }
                BadgeCards(summary = false)
                Background(lines = 20)
            }
            val cards = cardRows()
            assertTrue("$stage: cards drawn", cards.isNotEmpty() && cards.all { it.first == stage })
            assertEquals("$stage: $cards", emptyList<String>(), limitViolations(cards))
            // the synthetic cards hit each limit exactly: 20 notifications, and the mail card's text plus 20 lines
            fun rowsUnder(tag: String): Int {
                fun rows(n: SemanticsNode): Int = (if (n.config.getOrNull(NotifyCardRow) != null) 1 else 0) + n.children.sumOf { rows(it) }
                return rows(compose.onAllNodes(SemanticsMatcher.expectValue(SemanticsProperties.TestTag, tag), useUnmergedTree = true).fetchSemanticsNodes().single())
            }
            assertEquals("$stage: the 20-notification group", when (stage) { CardStage.COLLAPSED -> 1; CardStage.EXPANDED_1 -> 13; CardStage.EXPANDED_2 -> 20 }, rowsUnder(AggTags.group("pkg.big")))
            assertEquals("$stage: the 21-row mail card", when (stage) { CardStage.COLLAPSED -> 1; CardStage.EXPANDED_1 -> 13; CardStage.EXPANDED_2 -> 21 }, rowsUnder(BackgroundTags.card("cloud-mail")))
        }
        for (id in ids) { BadgeCollapse.setStage(ctx, id, CardStage.EXPANDED_1); BadgeExpansion.set(ctx, id, BadgeExpansion.Stage.COLLAPSED) }
        for (d in decls) BadgeCollapse.setStage(ctx, BackgroundTags.stageKey(d.id), CardStage.EXPANDED_1)
        // planted: a card that shows 14 rows opened once, two rows folded
        assertTrue(limitViolations(listOf(CardStage.EXPANDED_1 to 14)).isNotEmpty())
        assertTrue(limitViolations(listOf(CardStage.COLLAPSED to 2)).isNotEmpty())
        // the chevron cycles the three states
        assertEquals(listOf(CardStage.EXPANDED_1, CardStage.EXPANDED_2, CardStage.COLLAPSED), CardStage.values().map { it.next() })
    }

    private fun androidx.compose.ui.test.junit4.AndroidComposeTestRule<*, *>.onNodeWithTagExists(t: String) =
        onAllNodes(SemanticsMatcher.expectValue(SemanticsProperties.TestTag, t), useUnmergedTree = true).fetchSemanticsNodes()
            .let { assertTrue("$t missing", it.isNotEmpty()) }

    @Test fun `O5 the card's container and app row are private and no Cards renderer draws a card shape itself`() {
        val dir = File(System.getProperty("user.dir"), "src/main/java/com/diegonmarcos/superapp/launcher")
        val shade = File(dir, "ShadeCard.kt").readText()
        assertTrue(shade.contains("private fun ShadeCardBox(") && shade.contains("private fun ShadeCardHeader("))
        assertTrue(shade.contains("internal fun NotifyCard("))
        for (f in listOf("AggregatorNotify.kt", "BadgeCards.kt", "BackgroundAppsPanel.kt", "LiveAlarmCards.kt")) {
            val src = File(dir, f).readText()
            assertTrue("$f calls NotifyCard", src.contains("NotifyCard("))
            assertTrue("$f draws a card shape of its own", !Regex("""\.clip\(NotifCard\.shape\)""").containsMatchIn(src))
        }
    }
}
