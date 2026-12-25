package com.diegonmarcos.cloudc3

import android.content.ComponentName
import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import com.diegonmarcos.cloudc3.cloud.C3Reply
import com.diegonmarcos.cloudc3.pages.StoresAgents
import com.diegonmarcos.cloudc3.pages.StoresBoard
import com.diegonmarcos.cloudc3.pages.StoresBoardScreen
import com.diegonmarcos.cloudc3.pages.StoresBoardTags
import com.diegonmarcos.cloudc3.pages.StoresTickets
import com.diegonmarcos.cloudc3.pages.StoresUi
import com.diegonmarcos.cloudc3.pages.TicketSources
import com.diegonmarcos.cloudc3.pages.c3KitPalette
import com.diegonmarcos.superapp.uikit.CloudKitTheme
import java.io.File
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.rules.TestRule
import org.junit.runner.RunWith
import org.junit.runners.model.Statement
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * #2435 THE SCREENSHOTS of Stores > Tickets > Open and Stores > Agents > Active, at phone size, written to app/build/c3-2435 (a Ship artifact). The tickets come through
 * the real chain ([TicketSources.read]) from a seeded clone answered the way Cloud Drive's `repo/read` answers it (the free text of the fixture is replaced); the
 * agents from a seeded `/agents/sessions` answer.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w411dp-h891dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class StoresShots2435Test {
    private val compose = createAndroidComposeRule<ComponentActivity>()

    @get:Rule
    val rules: RuleChain = RuleChain.outerRule(TestRule { base, _ ->
        object : Statement() {
            override fun evaluate() {
                val app = RuntimeEnvironment.getApplication()
                shadowOf(app.packageManager).addActivityIfNotPresent(ComponentName(app, ComponentActivity::class.java))
                base.evaluate()
            }
        }
    }).around(compose)

    private val dir = FleetFixtures.moduleDir()
    private val now = 1_800_000_000_000L
    private val state = """{"ok":true,"cloned":true,"commit":"90d3e55b0c1d2e3f","synced_ms":${now - 300_000}}"""

    /** What `repo/read` answers for a path of the seeded clone: the manifest and the shards it names. */
    private fun clone(rel: String): C3Reply {
        val f = File(dir, "test/fixtures/tickets-index-real/" + if (rel.endsWith("tickets-index.json")) "tickets-index.json" else rel.substringAfterLast('/'))
        return C3Reply(200, """{"type":"file","encoding":"base64","content":"${java.util.Base64.getEncoder().encodeToString(f.readBytes())}"}""", emptyMap())
    }

    private fun cloneReads(): Map<String, StoresBoard.Read> {
        val env = TicketSources.Env(null, null, { "" }, { "" to "no token" }, { _, _, _, _ -> error("the network was asked") }, { clone(it) })
        fun read(key: String) = runBlocking { TicketSources.read(env, key.removePrefix("gp:"), null, "", "") }.let { StoresBoard.keep(null, it.body, null, now, it.source, it.etag, it.tried) }
        val manifest = read(StoresTickets.MANIFEST)
        return mapOf(StoresTickets.MANIFEST to manifest, TicketSources.DRIVE_STATE to StoresBoard.Read(state, now)) +
            StoresTickets.shards(manifest.body).associate { StoresTickets.shardKey(it.file) to read(StoresTickets.shardKey(it.file)) }
    }

    private fun shoot(name: String, board: StoresBoard.Board) {
        val palette = c3KitPalette(RuntimeEnvironment.getApplication())
        compose.setContent { CloudKitTheme(palette) { Box(Modifier.fillMaxSize().background(palette.surface)) { StoresBoardScreen(StoresUi(board, now), onRefresh = {}) } } }
        compose.waitForIdle()
        val out = File(dir, "app/build/c3-2435").apply { mkdirs() }
        // the window drawn into a bitmap, as NetViewerComposeTest does: captureToImage hangs under Robolectric
        compose.runOnUiThread {
            val view = compose.activity.window.decorView
            val img = android.graphics.Bitmap.createBitmap(view.width, view.height, android.graphics.Bitmap.Config.ARGB_8888)
            view.draw(android.graphics.Canvas(img))
            java.io.FileOutputStream(File(out, name)).use { img.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
        }
        assertTrue(name, File(out, name).length() > 10_000)
    }

    @Test
    fun `tickets open, read from Cloud Drive's clone`() {
        val board = StoresTickets.board("open", cloneReads(), now)
        assertEquals("Open tickets (22 of 52)", board.headline)
        shoot("tickets-open-clone.png", board)
        compose.onNodeWithTag(StoresBoardTags.HEADLINE).assertExists()
        compose.onNodeWithText("source: Cloud Drive").assertExists()
        compose.onNodeWithText("source: clone commit 90d3e55b", substring = true).assertExists()
    }

    @Test
    fun `tickets open, the kept copy when every source is down`() {
        val failed = listOf("Cloud Drive: not installed", "mesh: unreachable (SocketTimeoutException)", "public: no fleet bearer", "GitHub: no token entered")
        val kept = cloneReads().filterKeys { it != TicketSources.DRIVE_STATE }.mapValues { StoresBoard.keep(it.value, null, failed.joinToString("; "), now + 7_200_000, tried = failed) }
        val board = StoresTickets.board("open", kept, now + 7_200_000)
        assertEquals("Open tickets (22 of 52)", board.headline)
        shoot("tickets-open-cached.png", board)
    }

    @Test
    fun `tickets open, Cloud Drive not signed in`() {
        val board = StoresTickets.board("open", mapOf(TicketSources.DRIVE_STATE to StoresBoard.Read("""{"cloned":false,"signed_in":false}""", now)), now)
        shoot("tickets-open-sign-in.png", board)
        compose.onNodeWithTag(StoresBoardTags.BUTTON).assertExists()
    }

    @Test
    fun `agents active, the running ones and only them`() {
        val s = now / 1000
        fun sub(id: String, name: String, status: String, state: String, quiet: Int) =
            """{"agent_id":"$id","agent_type":"build","name":"$name","status":"$status","tool":"Bash","started_at":${s - 3600},"last_activity":${s - quiet},"state":"$state","ended":${state == "history"}}"""
        val subs = listOf(
            sub("a1", "#101 superapp pop-up", "working", "active", 40), sub("a2", "#102 edge redeploys", "working", "active", 960),
            sub("a3", "#103 money sample", "waiting", "active", 700), sub("a4", "#104 camera strip", "working", "active", 120),
            sub("a5", "#105 media dedupe", "completed", "history", 2400),
        )
        val body = """{"sessions":[{"session_id":"seeded-session","kind":"session","agent":"claude","host":"vm","repo":"git-repos-master","first_seen":${s - 7200},"last_activity":${s - 10},"state":"active","ended":false,"subagents":[${subs.joinToString(",")}]}]}"""
        val board = StoresAgents.board("active", mapOf(StoresAgents.SOURCE to StoresBoard.Read(body, now)), now)
        assertEquals("Active 5 (1 session \u00B7 4 subagents)", board.headline)
        shoot("agents-active.png", board)
    }
}
