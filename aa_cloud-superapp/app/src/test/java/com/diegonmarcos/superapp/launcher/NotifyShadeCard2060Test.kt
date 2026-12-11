package com.diegonmarcos.superapp.launcher

import android.app.Application
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ApplicationProvider
import com.diegonmarcos.superapp.notificationcenter.BackgroundSection
import com.diegonmarcos.superapp.notificationcenter.BackgroundSection.Decl
import com.diegonmarcos.superapp.notificationcenter.BackgroundSection.DeclCard
import com.diegonmarcos.superapp.notificationcenter.BackgroundSection.Live
import com.diegonmarcos.superapp.notificationcenter.BadgeCardData
import com.diegonmarcos.superapp.ui.KitPageHarness
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.math.abs

/**
 * #2060 Notify > Cards: All, Persistents and Background draw every card through the one notification-centre card
 * (ShadeCard.kt), so the three look exactly alike:
 *   C1 All: every persistent summary line, every app group and every timeline item is THE card (NotifyCard, view "all"),
 *      each app row carrying its app name
 *   C2 Persistents: every badge card is THE card (view "persistent") with its app row, opened or folded
 *   C3 Background: every background card is THE card (view "background") with its app row; each opens and folds exactly as
 *      a Persistents badge card (folded: the one-line form; opened: everything, nothing lost), under its app's subtitle
 *   C4 the same look, measured: the full app row is one height on all three views and starts at the card's edge; the
 *      one-line form is one height on All, on a folded Persistents card and on a folded Background card
 * test-notify-shade-card-2060.sh holds the sources to the component with mutations.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class, qualifiers = "w412dp-h3000dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class NotifyShadeCard2060Test : KitPageHarness() {
    private val ctx get() = ApplicationProvider.getApplicationContext<Application>()
    private val now = System.currentTimeMillis()

    private fun node(tag: String): SemanticsNode = compose.onNodeWithTag(tag, useUnmergedTree = true).fetchSemanticsNode()
    private fun view(n: SemanticsNode): String? = n.config.getOrNull(ShadeCard.View)
    private fun header(n: SemanticsNode): String? = n.config.getOrNull(ShadeCard.Header)
    private fun cardsOf(v: String) = compose.onAllNodes(SemanticsMatcher.expectValue(ShadeCard.View, v), useUnmergedTree = true).fetchSemanticsNodes()

    private fun group(key: String, vararg rows: NotifRow) = GroupView(
        NotifGroup(key = key, label = "App $key", sub = key, rows = rows.toList(), launchPackage = key), GroupChip("${rows.size}", Tone.OK))

    private val tasks = Decl("ac_cloud-tasks", "com.diegonmarcos.cloudagenda", "Cloud Tasks", listOf(
        DeclCard("next-alarm", "Next alarm", "clock_next", "The next alarm", listOf("Skip next", "Open alarms")),
        DeclCard("clock-running", "Clock running", "clock_running", "A timer runs", emptyList())))
    private val mail = Decl("ac_cloud-mail", "com.diegonmarcos.comms.mail", "Cloud Mail", listOf(
        DeclCard("keep-alive", "Keep-alive", "fleet_background_service", "Mail sync", emptyList())))
    private val bgSnap get() = BackgroundSection.Snapshot(BackgroundSection.group(listOf(tasks, mail), listOf(
        Live("t1", "com.diegonmarcos.cloudagenda", "", "clock_next", "Gym", "Today 07:00 · Sound", ongoing = true, at = now - 60_000),
        Live("m1", "com.diegonmarcos.comms.mail", "", "fleet_background_service", "Cloud Mail · syncing", "", ongoing = true, at = now - 5_000),
    ), { it in setOf("com.diegonmarcos.cloudagenda", "com.diegonmarcos.comms.mail") }), listenerConnected = true)

    @Test fun `C1 All draws the summary, the app groups and the timeline as the one card`() {
        val st = AggregatorState(ctx, "shade-2060-all", emptyList(), emptyList())
        val g = group("pkg.a", NotifRow(now - 60_000, "Pablo", "Llego tarde", id = "phone:a1"))
        showKit {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                BadgeCards(summary = true)
                GroupList(st, listOf(g), shade = true) { }
                Timeline(st, "feed-2060", listOf(g.group), null) { }
            }
        }
        compose.waitForIdle()
        for (b in orderedBadges(ctx)) {
            assertEquals("${b.id}: the summary line is the card's header", BadgeCardData.read(ctx, b).appName, header(node(BadgeCardTags.summary(b.id))))
        }
        assertTrue("every summary line is a card", cardsOf(ShadeCard.ALL).size >= orderedBadges(ctx).size + 2)
        assertEquals("App pkg.a", header(node(AggTags.groupHeader("pkg.a"))))
        assertTrue("the group is the one card", node(AggTags.group("pkg.a")).children.any { view(it) == ShadeCard.ALL })
        assertTrue("every timeline item is the one card", node(AggTags.timeline("feed-2060")).children.isNotEmpty() &&
            node(AggTags.timeline("feed-2060")).children.all { view(it) == ShadeCard.ALL })
    }

    @Test fun `C2 Persistents draws every badge as the one card, opened and folded`() {
        val ids = orderedBadges(ctx).map { it.id }
        val folded = ids.first()
        BadgeCollapse.set(ctx, folded, true)
        try {
            showKit { Column(Modifier.verticalScroll(rememberScrollState())) { BadgeCards(summary = false) } }
            compose.waitForIdle()
            for (b in orderedBadges(ctx)) {
                assertEquals("${b.id}: a card", ShadeCard.PERSISTENT, view(node(BadgeCardTags.card(b.id))))
                if (b.id != folded) assertEquals("${b.id}: its app row", BadgeCardData.read(ctx, b).appName, header(node(BadgeCardTags.title(b.id))))
            }
            compose.onNodeWithTag(BadgeCardTags.collapsed(folded), useUnmergedTree = true).assertExists()
        } finally { BadgeCollapse.set(ctx, folded, false) }
    }

    @Test fun `C3 Background draws every card as the one card that opens and folds like a Persistents card`() {
        val t = "com.diegonmarcos.cloudagenda"
        BadgeCollapse.set(ctx, BackgroundTags.foldKey(t, 0), false)
        BadgeCollapse.set(ctx, BackgroundTags.foldKey(t, 1), false)
        showKit { Column(Modifier.verticalScroll(rememberScrollState())) { BackgroundAppsList(bgSnap) } }
        compose.waitForIdle()
        for ((pkg, label, n) in listOf(Triple(t, "Cloud Tasks", 2), Triple("com.diegonmarcos.comms.mail", "Cloud Mail", 1))) {
            for (i in 0 until n) {
                assertEquals("$pkg/$i: a card", ShadeCard.BACKGROUND, view(node(BackgroundTags.card(pkg, i))))
                assertEquals("$pkg/$i: its app row", label, header(node(BackgroundTags.cardHeader(pkg, i))))
            }
            assertTrue("$pkg: the app subtitle is not inside a card",
                generateSequence(node(BackgroundTags.header(pkg))) { it.parent }.none { view(it) != null })
        }
        // opened (the default): both cards
        compose.onNodeWithTag(BackgroundTags.card(t, 1), useUnmergedTree = true).assertExists()
        // folded: the one-line form of that card only, as a Persistents card folds; opened again: everything back
        compose.onNodeWithTag(BackgroundTags.toggle(t, 0), useUnmergedTree = true).performScrollTo().performClick()
        compose.waitForIdle()
        compose.onNodeWithTag(BackgroundTags.collapsed(t, 0), useUnmergedTree = true).assertExists()
        compose.onNodeWithTag(BackgroundTags.card(t, 1), useUnmergedTree = true).assertExists()
        assertTrue(BadgeCollapse.isCollapsed(ctx, BackgroundTags.foldKey(t, 0)))
        compose.onNodeWithTag(BackgroundTags.toggle(t, 0), useUnmergedTree = true).performClick()
        compose.waitForIdle()
        assertTrue(compose.onAllNodesWithTag(BackgroundTags.collapsed(t, 0), useUnmergedTree = true).fetchSemanticsNodes().isEmpty())
        BadgeCollapse.set(ctx, BackgroundTags.foldKey(t, 0), false)
    }

    @Test fun `C4 the app row has one height and one start on All, Persistents and Background`() {
        val st = AggregatorState(ctx, "shade-2060-look", emptyList(), emptyList())
        val badge = orderedBadges(ctx).first { it.id != com.diegonmarcos.superapp.notificationcenter.WeatherBadgeService.BADGE_ID }
        val folded = orderedBadges(ctx).last().id
        val bgFolded = BackgroundTags.foldKey("com.diegonmarcos.comms.mail", 0)
        BadgeCollapse.set(ctx, folded, true)
        BadgeCollapse.set(ctx, bgFolded, true)
        try {
            showKit {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    GroupList(st, listOf(group("pkg.b", NotifRow(now - 60_000, "Ana", "Hola", id = "phone:b1"),
                        NotifRow(now - 30_000, "Ana", "¿Estás?", id = "phone:b2"))), shade = true) { }
                    BadgeCards(summary = true)
                    BadgeCards(summary = false)
                    BackgroundAppsList(bgSnap)
                }
            }
            compose.waitForIdle()
            val all = node(AggTags.groupHeader("pkg.b")); val per = node(BadgeCardTags.title(badge.id)); val bg = node(BackgroundTags.cardHeader("com.diegonmarcos.cloudagenda", 0))
            // the laid-out size and position, not the clipped bounds (a row below the viewport has empty clipped bounds)
            val h = listOf(all, per, bg).map { it.size.height.toFloat() }
            assertTrue("one app-row height on the three views: $h", h.all { abs(it - h[0]) < 1.5f } && h[0] > 0f)
            val starts = listOf(all, per, bg).map { it.positionInRoot.x }
            assertTrue("one start: $starts", starts.all { abs(it - starts[0]) < 1.5f })
            // the one-line form: All's summary line of the folded badge and the folded Persistents card (the card is its header alone)
            val line = node(BadgeCardTags.summary(folded)).size.height.toFloat()
            val fold = compose.onAllNodesWithTag(BadgeCardTags.card(folded), useUnmergedTree = true).fetchSemanticsNodes().map { it.size.height.toFloat() }
            assertEquals("one folded card on Persistents", 1, fold.size)
            assertTrue("the one-line form is one height on All and folded on Persistents: $line vs $fold", abs(fold[0] - line) < 1.5f)
            val bgFold = node(BackgroundTags.card("com.diegonmarcos.comms.mail", 0)).size.height.toFloat()
            assertTrue("the one-line form is one height folded on Background too: $bgFold vs $fold", abs(bgFold - fold[0]) < 1.5f)
        } finally { BadgeCollapse.set(ctx, folded, false); BadgeCollapse.set(ctx, bgFolded, false) }
    }
}
