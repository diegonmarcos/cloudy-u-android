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
import com.diegonmarcos.superapp.notificationcenter.NotifyBackground
import com.diegonmarcos.superapp.notificationcenter.BackgroundSection
import androidx.compose.runtime.Composable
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
 *   C3 Background (#2088): every declared app is THE card (view "background") with its app row, gray when it does not run
 *   C4 the same look, measured: the app row is one height on All (groups and badges), Persistents and Background and starts
 *      at the card's edge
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

    // #2088 Background: one card per declared app (build.json::ui.notify_background), from the live shade and the Media session
    private val decls get() = NotifyBackground.declared(ctx) { id ->
        Sections.externalApp(id)?.let { listOf(it.hubPackage, it.installPackage, it.altPackage).filter(String::isNotBlank) }.orEmpty()
    }
    private val live get() = listOf(
        BackgroundSection.Live("m1", "com.diegonmarcos.comms.mail", "", "fleet_background_service", "Cloud Mail · syncing", "3 unread", ongoing = true, at = now - 5_000),
        BackgroundSection.Live("t1", "com.diegonmarcos.cloudagenda", "", "clock_next", "Gym", "Today 07:00 · Sound", ongoing = true, at = now - 60_000),
    )
    @Composable private fun Background() = BackgroundCardsList(decls, live, NotifyBackground.Media("com.spotify.music", "Song", "Artist", true), true)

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

    @Test fun `C3 Background draws every declared app as the one card, gray when it does not run`() {
        showKit { Column(Modifier.verticalScroll(rememberScrollState())) { Background() } }
        compose.waitForIdle()
        for (d in decls) {
            assertEquals("${d.id}: a card", ShadeCard.BACKGROUND, view(node(BackgroundTags.card(d.id))))
            assertEquals("${d.id}: its app row", d.label, header(node(BackgroundTags.header(d.id))))
        }
        assertEquals(true, node(BackgroundTags.card("cloud-mail")).config.getOrNull(NotifyCardEnabled))
        assertEquals(false, node(BackgroundTags.card("cloud-c3-webserver")).config.getOrNull(NotifyCardEnabled))
    }

    @Test fun `C4 the app row has one height and one start on All, Persistents and Background`() {
        val st = AggregatorState(ctx, "shade-2060-look", emptyList(), emptyList())
        val badge = orderedBadges(ctx).first { it.id != com.diegonmarcos.superapp.notificationcenter.WeatherBadgeService.BADGE_ID }
        showKit {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                GroupList(st, listOf(group("pkg.b", NotifRow(now - 60_000, "Ana", "Hola", id = "phone:b1"),
                    NotifRow(now - 30_000, "Ana", "¿Estás?", id = "phone:b2"))), shade = true) { }
                BadgeCards(summary = true)
                BadgeCards(summary = false)
                Background()
            }
        }
        compose.waitForIdle()
        val all = node(AggTags.groupHeader("pkg.b")); val sum = node(BadgeCardTags.summary(badge.id))
        val per = node(BadgeCardTags.title(badge.id)); val bg = node(BackgroundTags.header("cloud-mail"))
        // the laid-out size and position, not the clipped bounds (a row below the viewport has empty clipped bounds)
        val h = listOf(all, sum, per, bg).map { it.size.height.toFloat() }
        assertTrue("one app-row height on the three views: $h", h.all { abs(it - h[0]) < 1.5f } && h[0] > 0f)
        val starts = listOf(all, sum, per, bg).map { it.positionInRoot.x }
        assertTrue("one start: $starts", starts.all { abs(it - starts[0]) < 1.5f })
    }
}
