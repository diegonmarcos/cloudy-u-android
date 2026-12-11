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
import com.diegonmarcos.superapp.notificationcenter.BackgroundSection
import com.diegonmarcos.superapp.notificationcenter.BackgroundSection.Decl
import com.diegonmarcos.superapp.notificationcenter.BackgroundSection.DeclCard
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
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class, qualifiers = "w412dp-h3000dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class NotifyCardOneTest : KitPageHarness() {
    private val ctx get() = ApplicationProvider.getApplicationContext<Application>()
    private val now = System.currentTimeMillis()

    /** The page subtitles that are not cards (as the Android shade titles its sections). */
    private fun chrome(tag: String) = tag == BadgeCardTags.TITLE || tag == BackgroundTags.SUMMARY ||
        tag.startsWith("badge-section:") || tag.startsWith("badge-summary-section:") || tag.startsWith("bg:header:")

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

    private val tasks = Decl("ac_cloud-tasks", "com.diegonmarcos.cloudagenda", "Cloud Tasks", listOf(
        DeclCard("next-alarm", "Next alarm", "clock_next", "The next alarm", listOf("Skip next", "Open alarms")),
        DeclCard("clock-running", "Clock running", "clock_running", "A timer runs", emptyList())))
    private val mail = Decl("ac_cloud-mail", "com.diegonmarcos.comms.mail", "Cloud Mail", listOf(
        DeclCard("keep-alive", "Keep-alive", "fleet_background_service", "Mail sync", emptyList())))
    private val bgSnap get() = BackgroundSection.Snapshot(BackgroundSection.group(listOf(tasks, mail), listOf(
        Live("t1", "com.diegonmarcos.cloudagenda", "", "clock_next", "Gym", "Today 07:00 · Sound", lines = listOf("Repeats Mon"), ongoing = true, at = now - 60_000,
            actions = listOf(BackgroundSection.Action("Skip next", null))),
        Live("m1", "com.diegonmarcos.comms.mail", "", "fleet_background_service", "Cloud Mail · syncing", "", ongoing = true, at = now - 5_000),
    ), { it in setOf("com.diegonmarcos.cloudagenda", "com.diegonmarcos.comms.mail") }), listenerConnected = false)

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
        val key = BackgroundTags.foldKey("com.diegonmarcos.cloudagenda", 1)
        BadgeCollapse.set(ctx, key, true)
        try {
            render { BackgroundAppsList(bgSnap) }
            assertEquals(emptyList<String>(), violations())
            // the same composable as Persistents: one header form, the same chevron, the card's own button drawn as a badge button
            compose.onNodeWithTagExists(BackgroundTags.collapsed("com.diegonmarcos.cloudagenda", 1))
            compose.onNodeWithTagExists(BackgroundTags.action("com.diegonmarcos.cloudagenda", "Skip next"))
            compose.onNodeWithTagExists(BackgroundTags.LISTENER_OFF)
        } finally { BadgeCollapse.set(ctx, key, false) }
    }

    @Test fun `O4 a card drawn by anything but NotifyCard is red`() {
        render {
            BackgroundAppsList(bgSnap)
            // planted: a card of its own (the shape of the Background rows before), outside NotifyCard
            Column(Modifier.testTag("planted-card")) { Text("Cloud Tasks"); Text("Gym") }
        }
        val v = violations()
        assertTrue("the planted card was not caught: $v", v.any { "Gym" in it } && v.any { "Cloud Tasks" in it })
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
