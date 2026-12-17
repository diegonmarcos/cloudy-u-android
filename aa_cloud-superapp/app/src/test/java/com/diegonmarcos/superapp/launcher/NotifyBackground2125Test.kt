package com.diegonmarcos.superapp.launcher

import com.diegonmarcos.superapp.core.BackgroundApps
import com.diegonmarcos.superapp.core.BackgroundCards
import com.diegonmarcos.superapp.devtools.BackgroundStatus
import com.diegonmarcos.superapp.notificationcenter.NotifyBackground
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

/**
 * #2125 the Webserver is a Background card like Mail and Store, and its card carries one line per service.
 *   B1 every card app of the hub (Mail, Store, Webserver) is declared in Notify > Cards > Background, in the three places the declaration
 *      lives (build.json, the cold-start seed, the served dataset), identical in ids and order
 *   B2 the card Notify draws for the Webserver has a row for each of Server, Pages, Api, Sshd, Adb-shell (the shade card's fields)
 *   B3 the card built for Android carries every declared Webserver field (a dropped line is red, rule 16)
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
class NotifyBackground2125Test {
    private fun ids(json: String, key: String?): List<String> {
        val o = JSONObject(json)
        val a = if (key == null) o.getJSONArray("cards") else o.getJSONObject("ui").getJSONArray(key)
        return (0 until a.length()).map { a.getJSONObject(it).getString("id") }
    }

    private fun read(vararg candidates: String) = candidates.map(::File).first { it.exists() }.readText()

    @Test fun `B1 the Webserver is declared in Background beside Mail and Store, identically everywhere`() {
        val build = ids(read("../build.json"), "notify_background")
        val seed = ids(read("src/main/assets/seed/notify-background.json"), null)
        val served = ids(read("../../data/fleet/notify-background.json"), null)
        for (id in listOf("cloud-mail", "cloud-c3-webserver", "cloud-store")) assertTrue("$id declared in build.json: $build", id in build)
        assertEquals("seed = build.json", build, seed)
        assertEquals("served dataset = build.json", build, served)
        assertTrue("the Webserver sits between Mail and Store", build.indexOf("cloud-mail") < build.indexOf("cloud-c3-webserver") &&
            build.indexOf("cloud-c3-webserver") < build.indexOf("cloud-store"))
    }

    private val pkg = "com.diegonmarcos.cloudwebserver"
    private val decl = NotifyBackground.Decl("cloud-c3-webserver", "Cloud C3 Webserver", "cloud-c3-webserver", NotifyBackground.SOURCE_SHADE,
        NotifyBackground.RUN_POSTED, NotifyBackground.IDLE_NOT_RUNNING, listOf(pkg))
    private val services = mapOf("Server" to "up", "Pages" to "up", "Api" to "down: not answering",
        "Sshd" to "up", "Adb-shell" to "down: no echo round trip")

    @Test fun `B2 the Notify card has one Status row of coloured dots, one per service`() {
        val fields = BackgroundCards.webserverFields(true, "http://127.0.0.1:8002", "Ports 8002 up", "mesh up", 0, 1_000, "10:00", services)
        val st = BackgroundStatus.Card("Cloud C3 WebServer", pkg, 8002, true, "serving", "Cloud C3 WebServer",
            fields.map { BackgroundStatus.Field(it.key, it.value) }, listOf(BackgroundStatus.Action("open", "open", "Open")), 1L)
        val card = NotifyBackground.fromStatus(decl, pkg, st, { "App not running" }, { _, _ -> emptyList() })
        assertTrue(card.running)
        val rows = listOf(card.text) + card.lines
        val status = rows.first { it.startsWith("Status:") }
        assertEquals("three green, two red", 3, status.split(BackgroundCards.Webserver.DOT_UP).size - 1)
        assertEquals(2, status.split(BackgroundCards.Webserver.DOT_DOWN).size - 1)
        for (n in BackgroundCards.Webserver.NAMES.values) assertTrue("$n on the dots row: $status", status.contains(n))
        assertEquals("no text line per service any more", 0, rows.count { r -> r.substringBefore(":") in BackgroundCards.Webserver.SERVICES })
    }

    @Test fun `B3 the Android card carries every declared Webserver field`() {
        val card = BackgroundApps.Card(pkg, 8002, BackgroundCards.WEBSERVER, "Cloud C3 WebServer", "Cloud C3 WebServer",
            BackgroundCards.webserverFields(true, "u", "p", "m", null, 0, "", services), emptyList())
        assertEquals(emptyList<String>(), BackgroundCards.missingFields(card))
        // a service not read yet is a grey dot (the Status field is never dropped)
        val bare = BackgroundApps.Card(pkg, 8002, BackgroundCards.WEBSERVER, "Cloud C3 WebServer", "Cloud C3 WebServer",
            BackgroundCards.webserverFields(null, "u", "p", "m", null, 0), emptyList())
        assertEquals(emptyList<String>(), BackgroundCards.missingFields(bare))
        assertTrue(bare.fields.first { it.key == "Status" }.value.contains(BackgroundCards.Webserver.DOT_UNKNOWN))
    }
}

/** #2126 P3 the Store card's bar: downloaded vs total of the running batch, one model for the shade and Notify. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
class StoreCardGraphic2126Test {
    private val decl = NotifyBackground.Decl("cloud-store", "Cloud Store", "cloud-store", NotifyBackground.SOURCE_SHADE, NotifyBackground.RUN_POSTED,
        NotifyBackground.IDLE_NOT_RUNNING, listOf("com.diegonmarcos.cloudstore"))

    private fun st(vararg f: Pair<String, String>) = BackgroundStatus.Card("Cloud Store", "com.diegonmarcos.cloudstore", 1, true, "working", "Cloud Store",
        f.map { BackgroundStatus.Field(it.first, it.second) }, emptyList(), 1L)

    @Test fun `the bar is downloaded over total, parsed from the Download field`() {
        val g = com.diegonmarcos.superapp.notificationcenter.CardGraphic.storeDownload("10 MB of 40 MB (10485760/41943040 B)")!!
        assertEquals(0.25f, g.segments.single().frac, 0.001f)
        assertEquals("store", g.tag)
        assertTrue(g.left, g.left.endsWith("downloaded"))
    }

    @Test fun `no total or no field means no bar`() {
        assertEquals(null, com.diegonmarcos.superapp.notificationcenter.CardGraphic.storeDownload(null))
        assertEquals(null, com.diegonmarcos.superapp.notificationcenter.CardGraphic.storeDownload("0 B of 0 B (0/0 B)"))
        assertEquals(null, com.diegonmarcos.superapp.notificationcenter.CardGraphic.storeDownload("idle"))
    }

    @Test fun `the Notify Store card carries the bar of the shade card, other cards none`() {
        val card = NotifyBackground.fromStatus(decl, "p", st("Progress" to "1 app", "Download" to "1 MB of 2 MB (1048576/2097152 B)"), { "x" }, { _, _ -> emptyList() })
        assertEquals(0.5f, (card.graphic as com.diegonmarcos.superapp.notificationcenter.CardGraphic.Bar).segments.single().frac, 0.001f)
        val mail = NotifyBackground.fromStatus(decl.copy(id = "cloud-mail"), "p", st("Download" to "1 MB of 2 MB (1048576/2097152 B)"), { "x" }, { _, _ -> emptyList() })
        assertEquals(null, mail.graphic)
        val idle = NotifyBackground.fromStatus(decl, "p", st("Progress" to "no updates running"), { "x" }, { _, _ -> emptyList() })
        assertEquals(null, idle.graphic)
    }
}
