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
        assertEquals(listOf("Channels Apps", "Channels Websites", "Channels Infra", "Channels Network", "Channels Stores", "Channels Obsv"), d.pages.map { it.label })
        assertEquals("#2206 Alerts is ONLY the six channel pages, each listing a section", listOf("apps", "websites", "infra", "network", "stores", "obsv"), d.pages.map { it.section })
        assertEquals(listOf("alerts_apps", "alerts_websites", "alerts_infra", "alerts_network", "alerts_stores", "alerts_obsv"), d.pages.map { it.id })
        assertEquals("/alerts/channels/app%3Acloud-c3/messages", Alerts.messagesPath(d, "app:cloud-c3"))
    }

    @Test fun obsvTabsAreAlertsHealthAnalyticsLogsInThatOrder() {
        val ops = (sections as JsonArray).map { it as JsonObject }.first { (it["id"] as JsonPrimitive).contentOrNull == "ops" }
        assertEquals(listOf("Alerts", "Health", "Self Healing System", "Analytics", "Logs"), (ops["pages"] as JsonArray).map { ((it as JsonObject)["label"] as JsonPrimitive).contentOrNull })
    }

    @Test fun theLiveAnswerIsReadAsChannelsWithTheirTopics() {
        val s = Alerts.parseLive(res("channels_live.json"))
        assertTrue(s.live)
        assertEquals(listOf(3, 3, 3), listOf("apps", "websites", "infra").map { Alerts.inSection(s, it).size })
        val c = s.channels.first { it.id == "app:cloud-c3" }
        assertEquals("tp-app-cloud-c3", c.topic); assertEquals("ac_cloud-c3", c.group); assertEquals("cloud-c3", c.label)
        assertEquals("svc:redis", s.skipped.single().id)
    }

    @Test fun theCatalogueReadAsksTheApiNotToReadNtfy() {
        val d = Alerts.decl(sections)
        assertEquals("/alerts/channels?posts=0", Alerts.sourcePath(d))
        assertEquals("/a?x=1&posts=0", Alerts.sourcePath(d.copy(source = "/a?x=1")))
    }

    @Test fun theChannelAndPostViewsAreDeclaredWithThePage() {
        assertEquals(listOf("channels", "channel", "post"), Alerts.decl(sections).views)
    }

    @Test fun ageAndPerDay() {
        assertEquals(listOf("now", "5m", "3h", "2d", "–"), listOf(now - 10, now - 300, now - 3 * 3600, now - 2 * 86_400, null).map { Alerts.age(now, it) })
        val days = Alerts.perDay(listOf(now - 10, now - 20, now - 2 * 86_400), now)
        assertEquals(7, days.size); assertEquals(3.0, days.sumOf { it ?: 0.0 }, 0.0); assertEquals(2.0, days.last()!!, 0.0)
    }

    /** The Channels pages are a reader: no uptime/health figure is a column, a field, a string or a chart of them any more (Obsv > Health owns those). */
    @Test fun theChannelsPagesExposeNoUptimeColumns() {
        assertEquals(listOf("name", "group", "unread", "last_time", "last_title"), Alerts.COLUMNS)
        assertTrue(Alerts.COLUMNS.none { it in Alerts.UPTIME_WORDS } && Alerts.ROW_FIELDS.none { it in Alerts.UPTIME_WORDS })
        val fields = Alerts.Channel::class.java.declaredFields.map { it.name.lowercase() }
        for (w in listOf("status", "latency", "http", "tls", "crash", "probe")) assertTrue("Channel still carries $w", fields.none { it.contains(w) })
        val src = File(dir, "app/src/main/java/com/diegonmarcos/cloudc3/pages/AlertsScreens.kt").src().readText().replace(Regex("/\\*.*?\\*/", RegexOption.DOT_MATCHES_ALL), "").replace(Regex("//[^\n]*"), "")
        for (w in listOf("OpsDonut", "OpsDataTable", "latency", "tls", "Crashes", "alerts_col_", "alerts_kpi_down", "alerts_split")) assertTrue("AlertsScreens still draws $w", !src.contains(w))
        val strings = File(dir, "app/src/main/res/values/strings.xml").readText()
        for (w in listOf("alerts_col_status", "alerts_col_latency", "alerts_col_http", "alerts_col_tls", "alerts_col_crashes", "alerts_split", "alerts_kpi_down", "alerts_kpi_unknown"))
            assertTrue("strings.xml still has $w", !strings.contains("name=\"$w\""))
    }

    @Test fun theBakedCatalogueListsEveryChannelAndHoldsNoKeyedTopic() {
        val cat = json.parseToJsonElement(File(dir, "data/alert_channels.json").readText()) as JsonObject
        val s = Alerts.parseBaked(cat, "HTTP 401")
        assertTrue(!s.live)
        assertEquals((cat["channels"] as JsonArray).size, s.channels.size)
        assertEquals("HTTP 401", s.why)
        assertTrue("the baked copy holds no keyed topic (those live only inside the API)", s.channels.none { it.topic?.startsWith("al-") == true })
        assertTrue("the infra channels keep their plain topics, so they stay readable with no API", Alerts.inSection(s, "infra").all { it.topic != null })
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

    private fun merged(): JsonObject {
        val cat = json.parseToJsonElement(File(dir, "data/alert_channels.json").readText()) as JsonObject
        val layout = json.parseToJsonElement(File(dir, "data/alert_layout.json").readText())
        return JsonObject(cat + ("layout" to layout))
    }

    /** #2206 every catalogue channel is listed on exactly one Channels page, and every page the declaration names lists only its own section. */
    @Test fun everyChannelLandsInExactlyOneDeclaredGroup() {
        val s = Alerts.parseBaked(merged(), "")
        val pages = Alerts.decl(sections).pages.map { it.section }
        assertEquals(listOf("apps", "websites", "infra", "network", "stores", "obsv"), pages)
        s.channels.forEach { c -> assertEquals("${c.id} is on ${pages.filter { it == c.section }.size} pages (section ${c.section})", 1, pages.count { it == c.section }) }
        assertEquals("the pages list every channel once", s.channels.size, pages.sumOf { p -> Alerts.inSection(s, p).size })
    }

    /** #2206 parity: a channel shown before the regrouping is still shown, now under the group the declared layout gives its topic. */
    @Test fun everyLegacyInfraChannelIsStillReachableUnderItsNewGroup() {
        val before = Alerts.parseBaked(json.parseToJsonElement(File(dir, "data/alert_channels.json").readText()) as JsonObject, "")
        val after = Alerts.parseBaked(merged(), "")
        assertEquals(before.channels.map { it.id }.toSet(), after.channels.map { it.id }.toSet())
        val layout = json.parseToJsonElement(File(dir, "data/alert_layout.json").readText()) as JsonObject
        val legacy = (layout["legacy"] as JsonObject).keys
        Alerts.inSection(before, "infra").forEach { c -> assertTrue("${c.name} has no owner in the layout", c.name in legacy) }
        assertEquals("Obsv > Health | Sec | Engines | Analytics | Checks are its groups", setOf("Health", "Sec", "Engines", "Analytics", "Checks"), Alerts.inSection(after, "obsv").map { it.group }.toSet())
        assertTrue("Network lists the dns, edge and mesh channels", Alerts.inSection(after, "network").map { it.name }.containsAll(listOf("health_dns", "health_endpoints", "health_mesh")))
        assertTrue("Infra lists only the c3-infra-* channels and the backups channel", Alerts.inSection(after, "infra").all { it.name.startsWith("c3-infra-") || it.name == "c3-obsv-engines-backups" || it.name == "ops_backups" })
        assertTrue("#2398 a c3 channel is read on the ntfy topic of its declared name", after.channels.filter { it.kind == "c3-channel" }.let { c3 -> c3.isNotEmpty() && c3.all { it.topic == it.name } })
    }
}
