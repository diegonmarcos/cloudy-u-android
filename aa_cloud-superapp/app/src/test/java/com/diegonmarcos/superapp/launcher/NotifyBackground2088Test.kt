package com.diegonmarcos.superapp.launcher

import android.app.Application
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.onNodeWithTag
import androidx.test.core.app.ApplicationProvider
import com.diegonmarcos.superapp.notificationcenter.NotifyBackground
import com.diegonmarcos.superapp.notificationcenter.BackgroundSection.Live
import com.diegonmarcos.superapp.ui.KitPageHarness
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/**
 * #2088 (owner order 2026-12-11) Notify > Cards > Background: exactly ONE card per declared background app.
 *   G1 the card set and order equal the declaration (build.json::ui.notify_background) and the owner's five, drawn top to bottom
 *      in that order (planted: a card missing, a card moved, red)
 *   G2 an app that does not run is the same card, gray (NotifyCard enabled = false), titled by its declared idle text: "App not
 *      running", "No trigger daemon" for Cloud Tasks; a running app is drawn enabled with its live data (planted: a gray card
 *      titled otherwise, a running card drawn gray, red)
 *   G3 the sources are the apps' published status: a shade card of another package or a non-background card does not light an
 *      app; Media runs only while Spotify or Tidal plays
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class, qualifiers = "w412dp-h3000dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class NotifyBackground2088Test : KitPageHarness() {
    private val ctx get() = ApplicationProvider.getApplicationContext<Application>()
    private val now = System.currentTimeMillis()
    private val five = listOf("cloud-mail" to "Cloud Mail", "cloud-c3-webserver" to "Cloud C3 Webserver", "cloud-tasks" to "Cloud Tasks",
        "cloud-store" to "Cloud Store", "superapp-media" to "SuperApp Media")

    private val decls get() = NotifyBackground.declared(ctx) { id ->
        Sections.externalApp(id)?.let { listOf(it.hubPackage, it.installPackage, it.altPackage).filter(String::isNotBlank) }.orEmpty()
    }
    private val mailLive = Live("m1", "com.diegonmarcos.comms.mail", "", "fleet_background_service", "Cloud Mail · syncing", "3 unread",
        ongoing = true, at = now - 5_000)

    private fun declaredInBuildJson(): List<Pair<String, String>> {
        val a = JSONObject(File("../build.json").readText()).getJSONObject("ui").getJSONArray("notify_background")
        return (0 until a.length()).map { a.getJSONObject(it).let { o -> o.getString("id") to o.getString("label") } }
    }

    private fun node(tag: String): SemanticsNode = compose.onNodeWithTag(tag, useUnmergedTree = true).fetchSemanticsNode()

    /** The cards drawn, top to bottom, by their declared id. */
    private fun drawnOrder(): List<String> = decls.map { it.id }
        .filter { id -> runCatching { node(BackgroundTags.card(id)) }.isSuccess }
        .sortedBy { node(BackgroundTags.card(it)).positionInRoot.y }

    private fun orderViolations(drawn: List<String>): List<String> =
        if (drawn == five.map { it.first } && drawn == declaredInBuildJson().map { it.first }) emptyList() else listOf("drawn $drawn")

    /** Gray cards must say their declared idle text; running cards must be enabled. */
    private fun stateViolations(cards: List<Triple<String, Boolean, String>>): List<String> = cards.mapNotNull { (id, enabled, title) ->
        val d = decls.first { it.id == id }
        val want = if (d.idle == NotifyBackground.IDLE_NO_DAEMON) "No trigger daemon" else "App not running"
        val running = id == "cloud-mail" || id == "superapp-media"
        when {
            running && !enabled -> "$id runs but is drawn gray"
            !running && enabled -> "$id does not run but is drawn enabled"
            !running && title != want -> "$id says '$title', not '$want'"
            else -> null
        }
    }

    private fun render(media: NotifyBackground.Media?) {
        showKit { Column(Modifier.verticalScroll(rememberScrollState())) { BackgroundCardsList(decls, listOf(mailLive), media, true) } }
        compose.waitForIdle()
    }

    @Test fun `G1 the card set and order equal the declaration`() {
        assertEquals(five, declaredInBuildJson())
        assertEquals(five.map { it.first }, decls.map { it.id })
        render(NotifyBackground.Media("com.spotify.music", "Song", "Artist", true))
        assertEquals(emptyList<String>(), orderViolations(drawnOrder()))
        for ((id, label) in five) assertEquals(label, node(BackgroundTags.header(id)).config.getOrNull(ShadeCard.Header))
        // planted: a card missing, two cards swapped
        assertTrue(orderViolations(drawnOrder().drop(1)).isNotEmpty())
        assertTrue(orderViolations(drawnOrder().let { listOf(it[1], it[0]) + it.drop(2) }).isNotEmpty())
    }

    @Test fun `G2 not running is the same card, gray, with its declared state text`() {
        render(NotifyBackground.Media("com.spotify.music", "Song", "Artist", true))
        val cards = decls.map { d ->
            val n = node(BackgroundTags.card(d.id))
            val title = runCatching { node(BackgroundTags.title(d.id)).config.getOrNull(SemanticsProperties.Text)?.joinToString { it.text } }.getOrNull().orEmpty()
            Triple(d.id, n.config.getOrNull(NotifyCardEnabled) == true, title)
        }
        assertEquals(emptyList<String>(), stateViolations(cards))
        assertEquals("No trigger daemon", cards.first { it.first == "cloud-tasks" }.third)
        assertEquals("Cloud Mail · syncing", cards.first { it.first == "cloud-mail" }.third)
        assertEquals(ShadeCard.BACKGROUND, node(BackgroundTags.card("cloud-store")).config.getOrNull(ShadeCard.View))
        // planted: a gray card with another text, a running card drawn gray
        assertTrue(stateViolations(cards.map { if (it.first == "cloud-store") Triple(it.first, false, "Idle") else it }).isNotEmpty())
        assertTrue(stateViolations(cards.map { if (it.first == "cloud-mail") Triple(it.first, false, it.third) else it }).isNotEmpty())
    }

    @Test fun `G3 the sources are the apps' published status`() {
        val idle: (String) -> String = { it }
        val d = decls
        // another package's card and a non-background card light nothing
        val foreign = Live("x", "com.whatsapp", "", "msg", "Hi", "", ongoing = true, at = now)
        val plain = Live("y", "com.diegonmarcos.cloudstore", "", "store", "Done", "", ongoing = false, foreground = false, at = now)
        val c = NotifyBackground.cards(d, listOf(foreign, plain, mailLive), null, true, idle, "off")
        assertEquals(listOf(true, false, false, false, false), c.map { it.running })
        assertEquals("no_daemon", c.first { it.decl.id == "cloud-tasks" }.title)
        // Media: only a playing held player
        fun media(m: NotifyBackground.Media?) = NotifyBackground.cards(d, emptyList(), m, true, idle, "off").first { it.decl.id == "superapp-media" }.running
        assertTrue(media(NotifyBackground.Media("com.aspiro.tidal", "S", "A", true)))
        assertTrue(!media(NotifyBackground.Media("com.aspiro.tidal", "S", "A", false)))
        assertTrue(!media(NotifyBackground.Media("com.google.android.youtube", "S", "A", true)))
        assertTrue(!media(null))
        // the webserver's foreground card lights it, with its own lines
        val web = Live("w", "com.diegonmarcos.cloudwebserver", "", "server", "Server on :8080", "SSHd up · MCP up", lines = listOf("2 clients"), foreground = true, ongoing = false, at = now)
        val w = NotifyBackground.cards(d, listOf(web), null, true, idle, "off").first { it.decl.id == "cloud-c3-webserver" }
        assertTrue(w.running); assertEquals("Server on :8080", w.title); assertEquals(listOf("2 clients"), w.lines)
    }
}
