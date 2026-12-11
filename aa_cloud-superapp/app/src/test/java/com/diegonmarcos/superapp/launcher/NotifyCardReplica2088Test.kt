package com.diegonmarcos.superapp.launcher

import android.app.Application
import android.app.Notification
import android.app.PendingIntent
import android.content.Intent
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasTestTag
import androidx.core.app.NotificationCompat
import androidx.test.core.app.ApplicationProvider
import com.diegonmarcos.superapp.core.BackgroundApps
import com.diegonmarcos.superapp.core.FleetNotify
import com.diegonmarcos.superapp.core.NotifyCardModel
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
 * #2088 P-design (owner order 2026-12-11): the in-app card is an exact replica of the Android notification-centre card of the
 * same data. The Android card is the notification a fleet app posts through the shared builder (FleetNotify keep-alive, the
 * Notify card model); the in-app card is [NotifyCard], drawn from the same data in each of its three states. Compared:
 *   R1 collapsed: app name, title, exactly the notification's one collapsed row, no actions
 *   R2 expanded-1: the notification's big-style rows (13 of 20) and every action, in order
 *   R3 expanded-2: every row of the card the notification carries (all 20: the in-app extra), every action
 *   R4 the drawn card of each state is written to build/board-shots/notify-card-replica-*.png (the ship uploads that folder)
 *   R5 planted defects red: a notification that bypasses the model (14-row big style, 2-row collapsed text, a dropped action)
 *      differs from the card
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class, qualifiers = "w412dp-h3000dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class NotifyCardReplica2088Test : KitPageHarness() {
    private val ctx get() = ApplicationProvider.getApplicationContext<Application>()
    private val app = "Cloud Mail"
    private val title = "Cloud Mail · syncing"
    private val lines = (1..20).map { "folder $it: $it unread" }
    private val buttons = listOf("Stop", "Sync now")

    private fun pi(a: String): PendingIntent = PendingIntent.getBroadcast(ctx, 0, Intent(a), PendingIntent.FLAG_IMMUTABLE)

    /** The Android card: what the shared builder posts for the app. */
    private fun android(): Notification = FleetNotify.keepAliveNotification(ctx, android.R.drawable.ic_dialog_info, title, lines,
        stop = pi("stop"), extraActions = listOf(FleetNotify.Action(0, "Sync now", pi("sync"))), cardApp = app)

    /** What an Android card shows in [stage]: the app, the title, the rows and the action labels. */
    private class Shown(val app: String, val title: String, val rows: List<String>, val actions: List<String>)

    private fun expected(n: Notification, stage: CardStage): Shown {
        val card = BackgroundApps.fromNotification(n, 1)!!
        val text = n.extras.getCharSequence(Notification.EXTRA_TEXT)?.toString().orEmpty()
        val big = n.extras.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString().orEmpty().split("\n").filter { it.isNotBlank() }
        val actions = n.actions?.map { it.title.toString() }.orEmpty()
        return when (stage) {
            CardStage.COLLAPSED -> Shown(card.app, n.extras.getCharSequence(Notification.EXTRA_TITLE).toString(), text.split("\n").filter { it.isNotBlank() }, emptyList())
            CardStage.EXPANDED_1 -> Shown(card.app, n.extras.getCharSequence(Notification.EXTRA_TITLE).toString(), big, actions)
            CardStage.EXPANDED_2 -> Shown(card.app, n.extras.getCharSequence(Notification.EXTRA_TITLE).toString(), BackgroundApps.lines(card), actions)
        }
    }

    private fun texts(n: SemanticsNode): List<String> =
        (n.config.getOrNull(SemanticsProperties.Text)?.map { it.text }.orEmpty()) + n.children.flatMap { texts(it) }

    private fun nodes(m: SemanticsMatcher) = compose.onAllNodes(m, useUnmergedTree = true).fetchSemanticsNodes()

    /** Draws the in-app card in [stage] from the same data and reads back what it shows. */
    private fun drawn(stage: CardStage): Shown {
        showKit {
            Column(Modifier.fillMaxWidth()) {
                NotifyCard(view = ShadeCard.BACKGROUND, glyph = {}, appName = app, stage = stage, onStage = {}, chevronTag = "replica-chevron",
                    title = title, titleTag = "replica-title", rows = lines.map { textRow(it) },
                    buttons = buttons.map { NotifyCardButton(it, "replica-btn:$it") {} }, buttonsTag = "replica-buttons")
            }
        }
        val rows = nodes(SemanticsMatcher("row") { it.config.getOrNull(NotifyCardRow) != null }).flatMap { texts(it) }
        val btn = nodes(SemanticsMatcher("button") { it.config.getOrNull(SemanticsProperties.TestTag)?.startsWith("replica-btn:") == true })
            .mapNotNull { it.config.getOrNull(SemanticsProperties.ContentDescription)?.firstOrNull() }
        val appName = nodes(SemanticsMatcher("app") { texts(it).contains(app) }).firstOrNull()?.let { app }.orEmpty()
        val t = nodes(hasTestTag("replica-title")).flatMap { texts(it) }.firstOrNull().orEmpty()
        return Shown(appName, t, rows, btn)
    }

    private fun differences(want: Shown, got: Shown): List<String> = buildList {
        if (want.app != got.app) add("app name '${got.app}' != '${want.app}'")
        if (want.title != got.title) add("title '${got.title}' != '${want.title}'")
        if (want.rows != got.rows) add("rows ${got.rows.size} != ${want.rows.size}")
        if (want.actions != got.actions) add("actions ${got.actions} != ${want.actions}")
    }

    private fun shoot(stage: CardStage) {
        var bmp: android.graphics.Bitmap? = null
        compose.runOnUiThread {
            val v = compose.activity.window.decorView
            bmp = android.graphics.Bitmap.createBitmap(v.width.coerceAtLeast(1), v.height.coerceAtLeast(1), android.graphics.Bitmap.Config.ARGB_8888)
            v.draw(android.graphics.Canvas(bmp!!))
        }
        val dir = File("build/board-shots").apply { mkdirs() }
        File(dir, "notify-card-replica-${stage.name.lowercase()}.png").outputStream().use { bmp!!.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
        val seen = HashSet<Int>()
        for (x in 0 until bmp!!.width step 7) for (y in 0 until bmp!!.height step 7) seen += bmp!!.getPixel(x, y)
        assertTrue("notify-card-replica-${stage.name} is blank (${seen.size} colours)", seen.size > 8)
    }

    @Test fun `R1 collapsed is the notification's one row`() {
        val got = drawn(CardStage.COLLAPSED)
        assertEquals(emptyList<String>(), differences(expected(android(), CardStage.COLLAPSED), got))
        assertEquals(NotifyCardModel.COLLAPSED_ROWS, got.rows.size)
    }

    @Test fun `R2 expanded-1 is the notification's 13 rows and every action`() {
        val got = drawn(CardStage.EXPANDED_1)
        assertEquals(emptyList<String>(), differences(expected(android(), CardStage.EXPANDED_1), got))
        assertEquals(NotifyCardModel.EXPANDED_1_ROWS, got.rows.size)
        assertEquals(buttons, got.actions)
    }

    @Test fun `R3 expanded-2 keeps every row of the card`() {
        val got = drawn(CardStage.EXPANDED_2)
        assertEquals(emptyList<String>(), differences(expected(android(), CardStage.EXPANDED_2), got))
        assertEquals(lines, got.rows)
    }

    @Test fun `R4 each state is written as a picture`() {
        for (s in CardStage.values()) { drawn(s); shoot(s) }
    }

    @Test fun `R5 a notification that bypasses the model differs from the card`() {
        val fourteen = (1..14).map { "folder $it: $it unread" }
        fun bypass(text: String, big: String, actions: List<String>) = NotificationCompat.Builder(ctx, "bypass")
            .setSmallIcon(android.R.drawable.ic_dialog_info).setContentTitle(title).setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(big))
            .apply { actions.forEach { addAction(0, it, pi(it)) } }
            .addExtras(android.os.Bundle().apply { putBundle(BackgroundApps.X_MARK, android().extras.getBundle(BackgroundApps.X_MARK)) }).build()
        val c1 = drawn(CardStage.COLLAPSED); val c2 = drawn(CardStage.EXPANDED_1)
        // planted: a two-row collapsed text, a 14-row expanded-1, a dropped action: each red
        assertTrue(differences(expected(bypass("row 1\nrow 2", "x", emptyList()), CardStage.COLLAPSED), c1).isNotEmpty())
        assertTrue(differences(expected(bypass(lines.first(), fourteen.joinToString("\n"), buttons), CardStage.EXPANDED_1), c2).isNotEmpty())
        assertTrue(differences(expected(bypass(lines.first(), lines.take(13).joinToString("\n"), buttons.take(1)), CardStage.EXPANDED_1), c2).isNotEmpty())
    }
}
