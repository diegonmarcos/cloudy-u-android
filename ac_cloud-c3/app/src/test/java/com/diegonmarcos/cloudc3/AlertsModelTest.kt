package com.diegonmarcos.cloudc3

import com.diegonmarcos.cloudc3.pages.Alerts
import java.io.File
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * #2119 Obsv > Alerts, the pure model over the repository's own declarations: the page and its three sub-pages as declared, the live
 * answer and the baked catalogue parsed, unread / age / per-day / split / per-group, and the declared-app guard (every app of the
 * constellation fleet manifest has a channel in the baked catalogue).
 */
class AlertsModelTest {
    private val dir = FleetFixtures.moduleDir()
    private val json = Json { ignoreUnknownKeys = true }
    private fun res(name: String) = File(dir, "app/src/test/resources/alerts/$name").readText()
    private val build = json.parseToJsonElement(File(dir, "build.json").readText()) as JsonObject
    private val sections = (build["ui"] as JsonObject)["sections"]
    private val now = 1_765_706_400L

    @Test fun thePageAndItsThreeSubPagesAreDeclaredInOrder() {
        val d = Alerts.decl(sections)
        assertEquals("/alerts/channels", d.source)
        assertEquals("/alerts/channels/{id}/messages", d.messages)
        assertEquals(listOf("Channels Apps", "Channels Websites", "Channels Infra", "Observability", "Alerts", "Notify"), d.pages.map { it.label })
        assertEquals("#2119 the three channel pages list a section; the Logs pages that moved here (ntfy centre, Alerts, Notify) list none", listOf("apps", "websites", "infra", "", "", ""), d.pages.map { it.section })
        assertEquals(listOf("alerts_apps", "alerts_websites", "alerts_infra", "alerts_stack", "alerts_alerts", "alerts_notify"), d.pages.map { it.id })
        assertEquals("/alerts/channels/app%3Acloud-c3/messages", Alerts.messagesPath(d, "app:cloud-c3"))
    }

    @Test fun obsvTabsAreHealthLogsAnalyticsAlertsInThatOrder() {
        val ops = (sections as JsonArray).map { it as JsonObject }.first { (it["id"] as JsonPrimitive).contentOrNull == "ops" }
        assertEquals(listOf("Health", "Logs", "Analytics", "Alerts"), (ops["pages"] as JsonArray).map { ((it as JsonObject)["label"] as JsonPrimitive).contentOrNull })
    }

    @Test fun theLiveAnswerIsReadWithEveryField() {
        val s = Alerts.parseLive(res("channels_live.json"))
        assertTrue(s.live); assertEquals(true, s.keyHeld)
        assertEquals(listOf(3, 3, 3), listOf("apps", "websites", "infra").map { Alerts.inSection(s, it).size })
        val c = s.channels.first { it.id == "app:cloud-c3" }
        assertEquals(Alerts.UP, c.status); assertEquals(84L, c.latencyMs); assertEquals(200L, c.http); assertEquals("2025-12-13T21:04:00Z", c.releaseAt)
        assertEquals(3, c.probes.size); assertEquals(3L, c.count7d); assertEquals(4L, c.lastPriority)
        assertEquals("backend:gitea http://gitea.mesh.example:3002/: HTTP 502", s.channels.first { it.id == "app:cloud-drive" }.statusReason)
        assertEquals("svc:redis", s.skipped.single().id)
    }

    @Test fun unreadCountsPostsNewerThanThisPhonesLastRead() {
        val c = Alerts.parseLive(res("channels_live.json")).channels.first { it.id == "app:cloud-c3" }
        assertEquals(3, Alerts.unread(c, null))
        assertEquals(1, Alerts.unread(c, now - 3600))
        assertEquals(0, Alerts.unread(c, now))
    }

    @Test fun ageSplitPerDayAndGroups() {
        assertEquals(listOf("now", "5m", "3h", "2d", "–"), listOf(now - 10, now - 300, now - 3 * 3600, now - 2 * 86_400, null).map { Alerts.age(now, it) })
        val s = Alerts.parseLive(res("channels_live.json"))
        assertEquals(Triple(1, 1, 1), Alerts.split(Alerts.inSection(s, "apps")))
        val days = Alerts.perDay(Alerts.inSection(s, "infra"), now)
        assertEquals(7, days.size); assertEquals(45.0, days.sumOf { it ?: 0.0 }, 0.0)
        assertEquals("health" to 45L, Alerts.byGroup(Alerts.inSection(s, "infra")).first())
        assertEquals(listOf(Alerts.DOWN, Alerts.UNKNOWN, Alerts.UP), listOf(Alerts.DOWN, Alerts.UNKNOWN, Alerts.UP).map { Alerts.statusName(Alerts.statusCode(it)) })
    }

    @Test fun messagesAreReadNewestFirstAsServed() {
        val m = Alerts.parseMessages(res("messages_cloud-c3.json"))
        assertEquals(listOf("m2", "m1"), m.map { it.id }); assertEquals(4L, m[0].priority); assertEquals(listOf("boom"), m[0].tags)
    }

    @Test fun theBakedCatalogueListsEveryChannelUnknownWithTheReason() {
        val cat = json.parseToJsonElement(File(dir, "data/alert_channels.json").readText()) as JsonObject
        val s = Alerts.parseBaked(cat, "HTTP 401")
        assertTrue(!s.live)
        assertEquals((cat["channels"] as JsonArray).size, s.channels.size)
        assertTrue(s.channels.all { it.status == Alerts.UNKNOWN && it.statusReason == "HTTP 401" })
        assertTrue(Alerts.inSection(s, "apps").isNotEmpty() && Alerts.inSection(s, "websites").isNotEmpty() && Alerts.inSection(s, "infra").isNotEmpty())
    }

    @Test fun guardEveryDeclaredFleetAppHasAChannel() {
        val fleet = json.parseToJsonElement(File(dir, "../aa_cloud-superapp/data/constellation-fleet.json").readText()) as JsonObject
        val apps = (fleet["apps"] as JsonArray).map { it as JsonObject }.mapNotNull { a ->
            val label = (a["label"] as? JsonPrimitive)?.contentOrNull; val pkg = (a["package"] as? JsonPrimitive)?.contentOrNull
            if (label.isNullOrEmpty() || pkg.isNullOrEmpty()) null else label
        }
        val cat = json.parseToJsonElement(File(dir, "data/alert_channels.json").readText()) as JsonObject
        val ids = Alerts.parseBaked(cat, "").channels.map { it.id }.toSet()
        val missing = apps.filter { "app:$it" !in ids }
        assertTrue("declared apps without an alert channel (regenerate cloudy-u-containers api/alert-channels.json): $missing", missing.isEmpty())
    }
}
