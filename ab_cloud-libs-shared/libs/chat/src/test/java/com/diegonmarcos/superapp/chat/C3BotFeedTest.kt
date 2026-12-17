package com.diegonmarcos.superapp.chat

import java.net.ServerSocket
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.net.InetSocketAddress

/** #2092 The C3 Bot feed client: parsing, mesh-first failover, the bearer, and what a 4xx means. A local JDK server stands in for c3-public-api. */
class C3BotFeedTest {
    private val servers = mutableListOf<ServerSocket>()
    @After fun stop() { servers.forEach { runCatching { it.close() } } }

    private class Seen { val calls = java.util.concurrent.CopyOnWriteArrayList<Triple<String, String, String>>() }   // method, path+query, authorization

    /** A one-thread HTTP/1.1 server on a loopback port (the JVM's own sockets: the Android test classpath has no HttpServer). */
    private fun server(status: Int, body: String, seen: Seen = Seen(), extra: String = ""): Pair<String, Seen> {
        val s = ServerSocket(0, 10, java.net.InetAddress.getByName("127.0.0.1")); servers += s
        Thread {
            while (!s.isClosed) {
                val c = try { s.accept() } catch (e: Exception) { break }
                c.use {
                    val r = it.getInputStream().bufferedReader(Charsets.ISO_8859_1)
                    val first = r.readLine().orEmpty().split(" ")
                    var auth = ""
                    while (true) { val h = r.readLine() ?: break; if (h.isEmpty()) break; if (h.startsWith("Authorization:", true)) auth = h.substringAfter(":").trim() }
                    seen.calls += Triple(first.getOrElse(0) { "" }, first.getOrElse(1) { "" }, auth)
                    val b = body.toByteArray()
                    it.getOutputStream().apply { write("HTTP/1.1 $status X\r\n${extra}Content-Type: application/json\r\nContent-Length: ${b.size}\r\nConnection: close\r\n\r\n".toByteArray()); write(b); flush() }
                }
            }
        }.also { it.isDaemon = true }.start()
        return "http://127.0.0.1:${s.localPort}/c3bot/feed" to seen
    }

    private val page = """{"ok":true,"head":9,"cursor":7,"items":[
        {"seq":5,"id":"a","ts":100,"rev":1,"kind":"text","surface":"group","chat_id":"-100","thread_id":6,"topic":"running","topic_label":"Running","from":"c3-bot","text":"[c3:abc123] go"},
        {"seq":7,"id":"p","ts":200,"rev":2,"kind":"poll","surface":"group","chat_id":"-100","thread_id":27,"topic":"approvals","topic_label":"Approvals","from":"c3-bot","text":"Deploy?",
         "poll":{"poll_id":"p","telegram_poll_id":"TG1","question":"Deploy?","options":["Approve","Deny"],"multiple":false,"chosen":[1]}},
        {"seq":8,"id":"f","ts":300,"rev":1,"kind":"file","surface":"dm","chat_id":"1","thread_id":null,"from":"c3-bot","text":"details","file":{"name":"d.md","size":6,"mime":"text/markdown","caption":"details"},"reactions":["tada"],"reply_to":"a"},
        {"bad":true}]}"""

    @Test fun thePageParsesEveryItemShapeAndSkipsAMalformedOne() {
        val p = C3BotFeedJson.page(page)
        assertEquals(listOf("a", "p", "f"), p.items.map { it.id }); assertEquals(7L, p.cursor); assertEquals(9L, p.head)
        val a = p.items[0]; assertEquals(listOf("group", "running", 6), listOf(a.surface, a.topic, a.threadId))
        val q = p.items[1].poll!!; assertEquals(listOf("Approve", "Deny"), q.options); assertEquals(listOf(1), q.chosen); assertEquals("TG1", q.telegramPollId); assertEquals(2, p.items[1].rev)
        val f = p.items[2]; assertNull(f.threadId); assertEquals("d.md", f.file!!.name); assertEquals(listOf("tada"), f.reactions); assertEquals("a", f.replyTo)
    }

    /** #2103 P6 the relay's edit, tombstone and multi-reactor fields parse, survive the durable copy, and an older relay's names-only reactions read as mine. */
    @Test fun editedDeletedAndMultiReactorItemsParseAndRoundTrip() {
        val j = """{"ok":true,"head":4,"cursor":4,"items":[
            {"seq":3,"id":"own1","ts":100,"rev":3,"kind":"owner","surface":"dm","chat_id":"1","thread_id":null,"from":"me","text":"third",
             "edited_at":300,"versions":[{"rev":1,"ts":100,"text":"first"},{"rev":2,"ts":200,"text":"second"}],
             "reactions":["eyes","tada"],"reactors":[{"emoji":"eyes","by":["me","c3:abc123"]},{"emoji":"tada","by":["c3-bot"]}]},
            {"seq":4,"id":"own2","ts":110,"rev":2,"kind":"owner","surface":"dm","chat_id":"1","thread_id":null,"from":"me","text":"",
             "versions":[{"rev":1,"ts":110,"text":"gone"}],"deleted":true,"deleted_at":400,"deleted_by":"me"},
            {"seq":2,"id":"old","ts":90,"rev":2,"kind":"text","surface":"dm","chat_id":"1","thread_id":null,"from":"c3-bot","text":"x","reactions":["heart"]}]}"""
        val p = C3BotFeedJson.page(j)
        val e = p.items[0]
        assertEquals(300L, e.editedAtMs); assertEquals(listOf("first", "second"), e.versions.map { it.text })
        assertEquals(listOf("me", "c3:abc123"), e.reactorsOf("eyes")); assertEquals(listOf("c3-bot"), e.reactorsOf("tada"))
        val d = p.items[1]
        assertTrue(d.deleted); assertEquals(400L, d.deletedAtMs); assertEquals("me", d.deletedBy); assertEquals("gone", d.versions.single().text)
        assertEquals(listOf("me"), p.items[2].reactorsOf("heart"))
        assertEquals(listOf(FeedReactor("heart", listOf("me"))), p.items[2].allReactors())
        for (i in p.items) assertEquals(i, C3BotFeedJson.item(C3BotFeedJson.toJson(i)))
        assertNull(p.items[2].editedAtMs); assertTrue(!p.items[2].deleted)
    }

    @Test fun editAndDeletePostToTheirRoutesWithTheBearer() {
        val (url, seen) = server(200, """{"ok":true,"changed":true}""")
        val c = C3BotFeedClient(listOf(url)) { "tok-e" }
        c.edit("own1", "fixed"); c.delete("own1")
        assertEquals(listOf(Triple("POST", "/c3bot/feed/edit", "Bearer tok-e"), Triple("POST", "/c3bot/feed/delete", "Bearer tok-e")), seen.calls.toList())
        // the relay refuses someone else's item: the refusal reaches the caller, never a silent success
        val (u403, _) = server(403, """{"ok":false,"error":"only the author may edit or delete this item"}""")
        try { C3BotFeedClient(listOf(u403)) { "tok-e" }.edit("bot1", "x"); fail("a refused edit passed") } catch (e: FeedException) { assertEquals(403, e.code) }
        // an api without the routes says so instead of pretending
        val bare = object : C3BotFeedApi {
            override fun read(after: Long, waitS: Int, limit: Int) = FeedPage(emptyList(), 0, 0)
            override fun answer(pollId: String, optionIds: List<Int>) {}
            override fun send(text: String, topic: String?, replyTo: String?, id: String) = id
            override fun file(id: String) = ByteArray(0)
            override fun sendFile(name: String, mime: String, bytes: ByteArray, caption: String, topic: String?, replyTo: String?, id: String) = id
            override fun react(id: String, emoji: String, on: Boolean) {}
        }
        try { bare.edit("x", "y"); fail("edit without a route") } catch (e: FeedException) { assertEquals(0, e.code) }
        try { bare.delete("x"); fail("delete without a route") } catch (e: FeedException) { assertEquals(0, e.code) }
    }

    @Test fun readAsksTheFirstBaseWithTheBearerAndTheCursor() {
        val (url, seen) = server(200, page)
        val r = C3BotFeedClient(listOf(url)) { "tok-1" }.read(5, 20, 100)
        assertEquals(3, r.items.size)
        assertEquals(Triple("GET", "/c3bot/feed?after=5&wait=20&limit=100", "Bearer tok-1"), seen.calls.single())
    }

    @Test fun aMeshThatDoesNotAnswerFallsThroughToThePublicRoute() {
        val dead = "http://127.0.0.1:1/c3bot/feed"
        val (pub, seen) = server(200, page)
        assertEquals(3, C3BotFeedClient(listOf(dead, pub)) { "t" }.read(0).items.size); assertEquals(1, seen.calls.size)
    }

    @Test fun aFiveHundredFromTheFirstBaseFallsThrough() {
        val (mesh, meshSeen) = server(502, "{}"); val (pub, pubSeen) = server(200, page)
        C3BotFeedClient(listOf(mesh, pub)) { "t" }.read(0); assertEquals(1, meshSeen.calls.size); assertEquals(1, pubSeen.calls.size)
    }

    /** #2103 RC2: a 4xx from the first base (the mesh name answered by something that is not the service, or its gate) no longer strands the client. */
    @Test fun aFourHundredFromTheFirstBaseFallsThroughButTheLastBasesRefusalIsFinal() {
        val (refuse, _) = server(401, "{}"); val (pub2, pub2Seen) = server(200, page)
        assertEquals(3, C3BotFeedClient(listOf(refuse, pub2)) { "t" }.read(0).items.size)
        assertEquals("the bearer rides the fallback too", "Bearer t", pub2Seen.calls.single().third)
        val (a, _) = server(503, "{}"); val (b, _) = server(401, """{"ok":false,"error":"unauthorized"}""")
        try { C3BotFeedClient(listOf(a, b)) { "t" }.read(0); fail("the last base refused") } catch (e: FeedException) { assertEquals(401, e.code); assertTrue(e.body.contains("unauthorized")) }
    }

    @Test fun whenTheLastBaseDoesNotAnswerTheEarlierRefusalIsTheError() {
        val (refuse, _) = server(401, """{"error":"unauthorized","detail":"fleet bearer required"}""")
        try { C3BotFeedClient(listOf(refuse, "http://127.0.0.1:1/c3bot/feed")) { "t" }.read(0); fail() } catch (e: FeedException) { assertEquals(401, e.code); assertTrue(e.body.contains("fleet bearer required")) }
    }

    /** #2103 RC3: a 302 to the sign-in page is never followed (it read as a feed that did not answer); it is the "bearer missing" signal. */
    @Test fun aRedirectToSignInIsNeverFollowedAndSaysSo() {
        val (signIn, signInSeen) = server(200, "<html>sign in</html>")
        val (edge, edgeSeen) = server(302, "", extra = "Location: $signIn\r\n")
        try { C3BotFeedClient(listOf(edge)) { "t" }.read(0); fail("a redirect is not the feed") } catch (e: FeedException) {
            assertEquals(302, e.code); assertTrue(e.signIn); assertEquals(signIn, e.location)
        }
        assertEquals(1, edgeSeen.calls.size); assertTrue("the sign-in page was never fetched", signInSeen.calls.isEmpty())
    }

    /** #2103 P1b: the client goes through the transport it is given (the fleet's shared one in the app), with the bearer on every exchange. */
    @Test fun theGivenTransportCarriesEveryCallWithTheBearer() {
        val seen = mutableListOf<Triple<String, String, String?>>()
        val t = FeedTransport { m, u, h, b, ct, _ -> seen += Triple(m, u, h["Authorization"]); assertEquals(b != null, ct != null); FeedReply(200, """{"ok":true,"id":"own-1","items":[]}""".toByteArray()) }
        val c = C3BotFeedClient(listOf("https://edge.invalid/c3-public-api/c3bot/feed"), t) { "tok-9" }
        c.read(4, 0, 10); c.send("hi", null, null, "own-1"); c.sendFile("a.txt", "text/plain", ByteArray(2), "", null, null, "own-2")
        assertEquals(listOf("GET", "POST", "POST"), seen.map { it.first })
        assertEquals("https://edge.invalid/c3-public-api/c3bot/feed?after=4&wait=0&limit=10", seen[0].second)
        assertTrue(seen.all { it.third == "Bearer tok-9" })
    }

    /** #2200 the private mesh is token-free: no bearer still makes the request, with no Authorization header, and a 200 is read. */
    @Test fun noBearerStillReadsTheMeshLegWithNoAuthorizationHeader() {
        var auth: String? = "unset"; var calls = 0
        val c = C3BotFeedClient(listOf("http://mesh/f"), FeedTransport { _, _, h, _, _, _ -> calls++; auth = h["Authorization"]; FeedReply(200, page.toByteArray()) }) { "" }
        c.read(0)
        assertEquals(1, calls); assertNull(auth)
    }

    /** planted defect guard: a refusal with no bearer (the public leg, or an old gate) is the missing-bearer sentence, never a server fault. */
    @Test fun noBearerAndARefusalIsTheMissingBearerState() {
        for (code in listOf(302, 401, 403)) {
            val c = C3BotFeedClient(listOf("http://mesh/f"), FeedTransport { _, _, _, _, _, _ -> FeedReply(code, ByteArray(0), "https://auth/") }) { "" }
            try { c.read(0); fail() } catch (e: FeedException) { assertEquals(code, e.code); assertTrue(e.missingBearer) }
        }
        val d = C3BotFeedClient(listOf("http://mesh/f"), FeedTransport { _, _, _, _, _, _ -> FeedReply(500, ByteArray(0)) }) { "" }
        try { d.read(0); fail() } catch (e: FeedException) { assertFalse(e.missingBearer) }
    }

    @Test fun answerSendReactAndFileGoToTheirRoutes() {
        val (url, seen) = server(200, """{"ok":true,"id":"own-1"}""")
        val c = C3BotFeedClient(listOf(url)) { "t" }
        c.answer("p", listOf(0, 2)); assertEquals("/c3bot/feed/answer", seen.calls.last().second)
        assertEquals("own-1", c.send("hi", "questions", "a", "own-1")); assertEquals("/c3bot/feed/send", seen.calls.last().second)
        assertEquals("own-1", c.sendFile("a b.png", "image/png", ByteArray(3), "hi there", "questions", "a", "own-2"))
        assertEquals(Triple("POST", "/c3bot/feed/send/file?id=own-2&filename=a+b.png&mime=image%2Fpng&topic=questions&reply_to=a&caption=aGkgdGhlcmU%3D", "Bearer t"), seen.calls.last())
        c.react("a", "tada", true); assertEquals("/c3bot/feed/react", seen.calls.last().second)
        c.file("f"); assertEquals(Triple("GET", "/c3bot/feed/file/f", "Bearer t"), seen.calls.last())
        assertTrue(seen.calls.all { it.third == "Bearer t" })
    }

    /** #2103 P3/P4/P8 the server halves: older history, search and the read mark go to their routes with the bearer. */
    @Test fun olderSearchAndReadMarkGoToTheirRoutes() {
        val (url, seen) = server(200, page)
        val c = C3BotFeedClient(listOf(url)) { "t" }
        assertEquals(listOf("a", "p", "f"), c.older(40, 25).items.map { it.id })
        assertEquals(Triple("GET", "/c3bot/feed?before=40&limit=25", "Bearer t"), seen.calls.last())
        assertEquals(listOf("a", "p", "f"), c.search("go now & ship", 10).map { it.id })
        assertEquals(Triple("GET", "/c3bot/feed/search?q=go+now+%26+ship&limit=10", "Bearer t"), seen.calls.last())
        c.markRead("-100", 6, 7); assertEquals(Triple("POST", "/c3bot/feed/read", "Bearer t"), seen.calls.last())
        c.markRead(null, null, 3); assertEquals("/c3bot/feed/read", seen.calls.last().second)
    }

    /** #2103 the server halves over the given transport: the bearer on the mesh leg AND the public fallback, the bodies carry only their fields. */
    @Test fun theServerHalvesKeepTheBearerOnBothLegsAndFallThrough() {
        val seen = mutableListOf<Triple<String, String, String?>>()
        val bodies = mutableListOf<String?>()
        var meshDown = true
        val t = FeedTransport { m, u, h, b, _, _ ->
            seen += Triple(m, u, h["Authorization"]); bodies += b?.toString(Charsets.UTF_8)
            if (u.startsWith("http://mesh") && meshDown) throw java.io.IOException("no route") else FeedReply(200, page.toByteArray())
        }
        val c = C3BotFeedClient(listOf("http://mesh/c3bot/feed", "http://edge/c3bot/feed/"), t) { "tok" }
        assertEquals(listOf("a", "p", "f"), c.older(40, 25).items.map { it.id })
        assertEquals(listOf("GET http://mesh/c3bot/feed?before=40&limit=25", "GET http://edge/c3bot/feed?before=40&limit=25"), seen.map { "${it.first} ${it.second}" })
        assertEquals(listOf("Bearer tok", "Bearer tok"), seen.map { it.third })
        meshDown = false; seen.clear()
        c.search("x", 1); assertEquals("http://mesh/c3bot/feed/search?q=x&limit=1", seen.single().second)
        c.markRead("-100", 6, 7)
        org.json.JSONObject(bodies.last()!!).let { assertEquals(listOf(7L, "-100", 6), listOf(it.getLong("seq"), it.getString("chat_id"), it.getInt("thread_id"))); assertEquals(3, it.length()) }
        c.markRead(null, null, 3); org.json.JSONObject(bodies.last()!!).let { assertEquals(3L, it.getLong("seq")); assertEquals(1, it.length()) }
        assertTrue(seen.all { it.third == "Bearer tok" })
    }

    /** #2103/#2200 no bearer = the request goes without the header (the mesh is token-free); a sign-in redirect from the last base is the error and is never followed. */
    @Test fun theServerHalvesSendNothingWithoutTheBearerAndNeverFollowASignIn() {
        var calls = 0
        val c = C3BotFeedClient(listOf("http://mesh/f"), FeedTransport { _, _, h, _, _, _ -> calls++; assertNull(h["Authorization"]); FeedReply(302, ByteArray(0), "https://auth/") }) { "" }
        try { c.older(1, 1); fail() } catch (e: FeedException) { assertTrue(e.missingBearer) }
        assertEquals(1, calls)
        val d = C3BotFeedClient(listOf("http://mesh/f"), FeedTransport { _, _, _, _, _, _ -> calls++; FeedReply(302, ByteArray(0), "https://auth/") }) { "tok" }
        try { d.search("x", 1); fail() } catch (e: FeedException) { assertTrue(e.signIn); assertEquals("https://auth/", e.location) }
        assertEquals(2, calls)
    }

    /** #2103 a reader without the new routes (a fake) keeps compiling: older history says it is not available, search is empty, a mark is a no-op. */
    @Test fun theNewRoutesHaveSafeDefaultsOnTheInterface() {
        val api = object : C3BotFeedApi {
            override fun read(after: Long, waitS: Int, limit: Int) = FeedPage(emptyList(), 0, 0)
            override fun answer(pollId: String, optionIds: List<Int>) {}
            override fun send(text: String, topic: String?, replyTo: String?, id: String) = id
            override fun file(id: String) = ByteArray(0)
            override fun sendFile(name: String, mime: String, bytes: ByteArray, caption: String, topic: String?, replyTo: String?, id: String) = id
            override fun react(id: String, emoji: String, on: Boolean) {}
        }
        try { api.older(5); fail("older must refuse") } catch (e: FeedException) { assertEquals(0, e.code) }
        assertTrue(api.search("x").isEmpty())
        api.markRead(null, null, 1)
    }

    @Test fun mattermostPostsCarryRepliesReactionsAndFiles() {
        val p = MattermostJson.post(org.json.JSONObject("""{"id":"x","channel_id":"c","user_id":"u","message":"m","create_at":5,"root_id":"r0",
            "metadata":{"reactions":[{"user_id":"u1","emoji_name":"tada"},{"user_id":"u2","emoji_name":"tada"}],"files":[{"id":"f1","name":"a.pdf","size":10,"mime_type":"application/pdf"}]}}"""))
        assertEquals("r0", p.rootId); assertEquals(listOf("tada", "tada"), p.reactions.map { it.emoji }); assertEquals(MattermostFile("f1", "a.pdf", 10, "application/pdf"), p.files.single())
        val plain = MattermostJson.post(org.json.JSONObject("""{"id":"y","channel_id":"c","user_id":"u","message":"m","create_at":5}"""))
        assertEquals("", plain.rootId); assertTrue(plain.reactions.isEmpty() && plain.files.isEmpty())
    }
}
