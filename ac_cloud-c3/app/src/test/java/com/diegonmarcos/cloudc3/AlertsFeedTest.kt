package com.diegonmarcos.cloudc3

import com.diegonmarcos.cloudc3.pages.Alerts
import com.diegonmarcos.cloudc3.pages.AlertsFeed
import com.diegonmarcos.cloudc3.pages.AlertsFeed.Cache
import com.diegonmarcos.cloudc3.pages.AlertsFeed.Leg
import com.diegonmarcos.cloudc3.pages.AlertsFeed.Raw
import com.diegonmarcos.cloudc3.pages.AlertsReader
import java.io.File
import java.io.IOException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Obsv > Alerts reader, the pure core with no Android: ONE batched multi-topic request, the incremental cursor, the disk cache, the HTTP 429
 * back-off that honours Retry-After, the unread state, the order and the filters. A fake transport stands for ntfy; nothing here opens a socket.
 */
class AlertsFeedTest {
    private val dir = FleetFixtures.moduleDir()
    private val poll = File(dir, "app/src/test/resources/alerts/ntfy_poll.ndjson").readText()
    private val live = Alerts.parseLive(File(dir, "app/src/test/resources/alerts/channels_live.json").readText())
    private val now = 1_765_706_400L
    private val mesh = Leg("mesh 10.1.0.4:8090", "http://10.1.0.4:8090", false)
    private val mesh2 = Leg("mesh 10.0.0.6:8090", "http://10.0.0.6:8090", false)
    private val pub = Leg("public", "https://c3-pvt.example/ntfy", true)

    private class Fake(val answers: (Leg, String) -> Raw) : AlertsFeed.Transport {
        val urls = mutableListOf<String>()
        override fun get(leg: Leg, url: String): Raw { urls += url; return answers(leg, url) }
    }

    // ── batching and the cursor ──────────────────────────────────────────────────────────────────────────────────────

    @Test fun thirtyTopicsAreTwoRequestsNotThirty() {
        val topics = (1..30).map { "t$it" }
        val b = AlertsFeed.batches(topics)
        assertEquals(listOf(25, 5), b.map { it.size })
        val f = Fake { _, _ -> Raw(200, "") }
        val r = AlertsFeed.sync(Cache(), topics, listOf(mesh), f, now)
        assertEquals(2, r.requests); assertEquals(2, f.urls.size)
        assertTrue(f.urls[0].startsWith("http://10.1.0.4:8090/t1,t2,"))
        assertTrue(f.urls.all { it.contains("/json?poll=1&since=") })
    }

    @Test fun theFirstReadAsksForTheWeekThenOnlyForWhatIsNewer() {
        val topics = listOf("tp-app-cloud-c3", "tp-app-cloud-drive")
        val f = Fake { _, _ -> Raw(200, poll) }
        val first = AlertsFeed.sync(Cache(), topics, listOf(mesh), f, now)
        assertTrue(f.urls.single().endsWith("since=168h"))
        assertEquals(now, first.cache.asOfS)
        assertEquals(topics.associateWith { now }, first.cache.syncedAt)
        val later = now + 300
        val f2 = Fake { _, _ -> Raw(200, "") }
        AlertsFeed.sync(first.cache, topics, listOf(mesh), f2, later)
        assertTrue("the cursor is the last read minus the overlap", f2.urls.single().endsWith("since=${now - AlertsFeed.OVERLAP_S}"))
    }

    @Test fun aNewTopicInTheBatchReplaysTheWindowForThatBatch() {
        val c = Cache(syncedAt = mapOf("a" to now))
        assertEquals("168h", AlertsFeed.sinceFor(c, listOf("a", "b")))
        assertEquals("${now - AlertsFeed.OVERLAP_S}", AlertsFeed.sinceFor(c, listOf("a")))
    }

    @Test fun pollUrlJoinsTopicsWithCommas() {
        assertEquals("http://h:8090/a,b,c/json?poll=1&since=168h", AlertsFeed.pollUrl("http://h:8090/", listOf("a", "b", "c"), "168h"))
    }

    // ── parsing and the merge ────────────────────────────────────────────────────────────────────────────────────────

    @Test fun onlyMessageEventsAreReadWithTheirLinks() {
        val p = AlertsFeed.parsePosts(poll)
        assertEquals(listOf("m2", "m1", "d1"), p.map { it.id })
        assertEquals(4, p[0].priority); assertEquals(listOf("boom"), p[0].tags); assertEquals("https://example.org/crash/42", p[0].click)
        assertEquals(3, p[1].priority); assertEquals("https://example.org/f/log.txt", p[1].attachment); assertEquals("log.txt", p[1].attachmentName)
        assertNull(p[2].title)
    }

    @Test fun mergeDeduplicatesKeepsNewestFirstAndDropsWhatLeftTheWindow() {
        val a = AlertsFeed.merge(Cache(), AlertsFeed.parsePosts(poll), now)
        val b = AlertsFeed.merge(a, AlertsFeed.parsePosts(poll), now)
        assertEquals(a.posts, b.posts)
        assertEquals(listOf("m2", "m1"), b.posts["tp-app-cloud-c3"]!!.map { it.id })
        val old = AlertsFeed.Post("old", "tp-app-cloud-c3", now - AlertsFeed.WINDOW_S - 10, "x", "", 3, emptyList())
        assertFalse(AlertsFeed.merge(b, listOf(old), now).posts["tp-app-cloud-c3"]!!.any { it.id == "old" })
    }

    @Test fun theCacheSurvivesTheDisk() {
        val c = AlertsFeed.sync(Cache(), listOf("tp-app-cloud-c3", "tp-app-cloud-drive"), listOf(mesh), Fake { _, _ -> Raw(200, poll) }, now).cache
            .copy(notBeforeS = now + 99, failures = 2, lastError = "x")
        assertEquals(c, AlertsFeed.fromJson(AlertsFeed.toJson(c)))
        assertEquals(Cache(), AlertsFeed.fromJson("garbage")); assertEquals(Cache(), AlertsFeed.fromJson(null))
    }

    // ── routes ───────────────────────────────────────────────────────────────────────────────────────────────────────

    @Test fun theMeshIsTriedFirstAndAFailedLegHandsOverToTheNext() {
        val f = Fake { leg, _ -> when (leg.name) { mesh.name -> throw IOException("down"); mesh2.name -> Raw(503, ""); else -> Raw(200, poll) } }
        val r = AlertsFeed.sync(Cache(), listOf("tp-app-cloud-c3"), listOf(mesh, mesh2, pub), f, now)
        assertEquals(3, f.urls.size); assertTrue(f.urls[0].startsWith("http://10.1.0.4")); assertTrue(f.urls[2].startsWith("https://c3-pvt"))
        assertEquals("public", r.leg); assertEquals(now, r.cache.asOfS); assertNull(r.cache.lastError)
        val f2 = Fake { _, _ -> Raw(200, poll) }
        assertEquals(mesh.name, AlertsFeed.sync(Cache(), listOf("t"), listOf(mesh, pub), f2, now).leg)
        assertEquals("a mesh answer ends the sync: the public route is not asked", 1, f2.urls.size)
    }

    @Test fun whenEveryLegFailsTheCacheStaysAndTheErrorIsNamed() {
        val warm = AlertsFeed.sync(Cache(), listOf("tp-app-cloud-c3"), listOf(mesh), Fake { _, _ -> Raw(200, poll) }, now).cache
        val f = Fake { _, _ -> throw IOException("no route") }
        val r = AlertsFeed.sync(warm, (1..30).map { "t$it" } + "tp-app-cloud-c3", listOf(mesh, pub), f, now + 600)
        assertEquals("the second batch is not tried when the first failed on every leg", 2, f.urls.size)
        assertEquals(warm.posts, r.cache.posts); assertEquals(now, r.cache.asOfS); assertTrue(r.cache.lastError!!.contains("IOException"))
    }

    // ── 429 ──────────────────────────────────────────────────────────────────────────────────────────────────────────

    @Test fun a429StopsTheWholeSyncAndHonoursRetryAfter() {
        val f = Fake { _, _ -> Raw(429, "", "120") }
        val r = AlertsFeed.sync(Cache(), (1..30).map { "t$it" }, listOf(mesh, pub), f, now)
        assertEquals("no second leg, no second batch", 1, f.urls.size)
        assertTrue(r.rateLimited); assertEquals(now + 120, r.cache.notBeforeS); assertEquals(1, r.cache.failures)
        assertTrue(r.cache.lastError!!.contains("429"))
        // inside the back-off nothing is sent, even forced
        val f2 = Fake { _, _ -> Raw(200, poll) }
        AlertsFeed.sync(r.cache, listOf("t1"), listOf(mesh), f2, now + 60, force = true)
        assertTrue(f2.urls.isEmpty())
        AlertsFeed.sync(r.cache, listOf("t1"), listOf(mesh), f2, now + 121)
        assertEquals(1, f2.urls.size)
    }

    @Test fun withoutRetryAfterTheWaitDoublesAndIsCapped() {
        assertEquals(30L, AlertsFeed.backoffS(null, 0, now)); assertEquals(60L, AlertsFeed.backoffS(null, 1, now)); assertEquals(240L, AlertsFeed.backoffS("junk", 3, now))
        assertEquals(AlertsFeed.MAX_BACKOFF_S, AlertsFeed.backoffS(null, 20, now)); assertEquals(AlertsFeed.MAX_BACKOFF_S, AlertsFeed.backoffS("999999", 0, now))
        assertEquals(5L, AlertsFeed.backoffS("0", 0, now))
    }

    @Test fun retryAfterIsASecondsCountOrAnHttpDate() {
        assertEquals(45L, AlertsFeed.retryAfterS("45", now))
        val date = "Sun, 14 Dec 2025 10:02:00 GMT"   // 1765706520
        assertEquals(120L, AlertsFeed.retryAfterS(date, 1765706400L))
        assertNull(AlertsFeed.retryAfterS("soon", now)); assertNull(AlertsFeed.retryAfterS(null, now))
    }

    @Test fun aGoodReadClearsTheBackOffAndAFloorStopsAnImmediateRepeat() {
        val limited = Cache(notBeforeS = now + 10, failures = 3, lastError = "429")
        val ok = AlertsFeed.sync(limited, listOf("t1"), listOf(mesh), Fake { _, _ -> Raw(200, "") }, now + 11).cache
        assertEquals(0, ok.failures); assertEquals(0L, ok.notBeforeS); assertNull(ok.lastError)
        assertFalse(AlertsFeed.due(ok, now + 30, force = false)); assertTrue(AlertsFeed.due(ok, now + 30, force = true)); assertTrue(AlertsFeed.due(ok, now + 11 + AlertsFeed.MIN_INTERVAL_S, false))
        val f = Fake { _, _ -> Raw(200, "") }
        AlertsFeed.sync(ok, listOf("t1"), listOf(mesh), f, now + 30)
        assertTrue("a read 19 s after the last is skipped", f.urls.isEmpty())
    }

    // ── the reader: unread, order, filters ───────────────────────────────────────────────────────────────────────────

    private val cache = AlertsFeed.merge(Cache(asOfS = now), AlertsFeed.parsePosts(poll), now)
    private val apps = Alerts.inSection(live, "apps")

    @Test fun unreadCountsPostsNewerThanThisPhonesLastRead() {
        val c = apps.first { it.id == "app:cloud-c3" }
        val posts = AlertsReader.postsOf(c, cache)
        assertEquals(2, AlertsReader.unread(posts, null)); assertEquals(1, AlertsReader.unread(posts, 1765616400)); assertEquals(0, AlertsReader.unread(posts, 1765704600))
    }

    @Test fun rowsAreOrderedByLatestActivityAndChannelsWithoutPostsSinkLast() {
        val rows = AlertsReader.sorted(AlertsReader.rows(apps, cache, emptyMap(), now))
        assertEquals(listOf("app:cloud-c3", "app:cloud-drive", "app:cloud-camera"), rows.map { it.channel.id })
        assertEquals("[cloud-c3] crash: java.lang.IllegalStateException (v1.2.3)", rows[0].lastTitle)
        assertEquals("a post with no title previews its message", "no title here", rows[1].lastTitle)
        assertNull(rows[2].lastTime)
    }

    @Test fun openingAChannelMarksItReadAndMarkAllReadMarksEveryChannel() {
        val c = apps.first { it.id == "app:cloud-c3" }
        val one = AlertsReader.markRead(emptyMap(), c, cache, now)
        assertEquals(mapOf("app:cloud-c3" to 1765704600L), one)
        assertEquals(0, AlertsReader.totalUnread(AlertsReader.rows(listOf(c), cache, one, now)))
        assertEquals("never moves backwards", 1765704600L, AlertsReader.markRead(mapOf(c.id to 1765704600L + 50), c, cache, now)[c.id]!! - 50)
        val all = AlertsReader.markAllRead(one, live.channels, cache, now)
        assertEquals(live.channels.map { it.id }.toSet(), all.keys)
        assertEquals(0, AlertsReader.totalUnread(AlertsReader.rows(live.channels, cache, all, now)))
        assertEquals("a new post after the mark is unread again", 1, AlertsReader.unread(listOf(AlertsFeed.Post("n", "t", 1765704601, "t", "", 3, emptyList())), all["app:cloud-c3"]))
    }

    @Test fun searchAndGroupAreFiltersAndGroupStatsCountUnreadAndPosts() {
        val rows = AlertsReader.rows(live.channels, cache, emptyMap(), now)
        assertEquals(listOf("app:cloud-c3"), AlertsReader.filtered(rows, "crash", "").map { it.channel.id })
        assertEquals(listOf("app:cloud-c3"), AlertsReader.filtered(rows, "", "ac_cloud-c3").map { it.channel.id })
        assertEquals(rows.size, AlertsReader.filtered(rows, "  ", "").size)
        val g = AlertsReader.groupStats(rows).associateBy { it.group }
        assertEquals(2, g["ac_cloud-c3"]!!.posts); assertEquals(2, g["ac_cloud-c3"]!!.unread); assertEquals(1, g["ac_cloud-drive"]!!.posts)
        assertTrue(AlertsReader.groups(rows).containsAll(listOf("health", "dev")))
    }

    @Test fun loadMoreShowsThePageThenTheRest() {
        val posts = (1..70).map { AlertsFeed.Post("p$it", "t", it.toLong(), "t$it", "", 3, emptyList()) }
        val (first, more) = AlertsReader.page(posts, AlertsFeed.PAGE)
        assertEquals(30, first.size); assertTrue(more); assertEquals("p70", first[0].id)
        val (all, none) = AlertsReader.page(posts, AlertsFeed.PAGE * 3)
        assertEquals(70, all.size); assertFalse(none)
    }

    @Test fun asOfIsTheClockOfTheLastGoodRead() {
        assertEquals("10:00", AlertsReader.asOf(1765706400L, java.util.TimeZone.getTimeZone("UTC")))
        assertNull(AlertsReader.asOf(null))
    }
}
