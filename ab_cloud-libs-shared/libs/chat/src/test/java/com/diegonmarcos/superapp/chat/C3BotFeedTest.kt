package com.diegonmarcos.superapp.chat

import com.sun.net.httpserver.HttpServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.net.InetSocketAddress

/** #2092 The C3 Bot feed client: parsing, mesh-first failover, the bearer, and what a 4xx means. A local JDK server stands in for c3-public-api. */
class C3BotFeedTest {
    private val servers = mutableListOf<HttpServer>()
    @After fun stop() { servers.forEach { it.stop(0) } }

    private class Seen { val calls = mutableListOf<Triple<String, String, String>>() }   // method, path+query, authorization

    private fun server(status: Int, body: String, seen: Seen = Seen()): Pair<String, Seen> {
        val s = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        s.createContext("/") { ex ->
            seen.calls += Triple(ex.requestMethod, ex.requestURI.toString(), ex.requestHeaders.getFirst("Authorization").orEmpty())
            val b = body.toByteArray(); ex.sendResponseHeaders(status, b.size.toLong()); ex.responseBody.use { it.write(b) }
        }
        s.start(); servers += s
        return "http://127.0.0.1:${s.address.port}/c3bot/feed" to seen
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

    @Test fun aFiveHundredFromTheMeshFallsThroughButAFourHundredStops() {
        val (mesh, meshSeen) = server(502, "{}"); val (pub, pubSeen) = server(200, page)
        C3BotFeedClient(listOf(mesh, pub)) { "t" }.read(0); assertEquals(1, meshSeen.calls.size); assertEquals(1, pubSeen.calls.size)
        val (refuse, _) = server(401, "{}"); val (pub2, pub2Seen) = server(200, page)
        try { C3BotFeedClient(listOf(refuse, pub2)) { "t" }.read(0); fail("a refused bearer is not retried elsewhere") } catch (e: FeedException) { assertEquals(401, e.code) }
        assertTrue(pub2Seen.calls.isEmpty())
    }

    @Test fun noBearerMeansNoRequestAtAll() {
        val (url, seen) = server(200, page)
        try { C3BotFeedClient(listOf(url)) { "" }.read(0); fail() } catch (e: FeedException) { assertEquals(401, e.code) }
        assertTrue(seen.calls.isEmpty())
    }

    @Test fun answerSendReactAndFileGoToTheirRoutes() {
        val (url, seen) = server(200, """{"ok":true,"id":"own-1"}""")
        val c = C3BotFeedClient(listOf(url)) { "t" }
        c.answer("p", listOf(0, 2)); assertEquals("/c3bot/feed/answer", seen.calls.last().second)
        assertEquals("own-1", c.send("hi", "questions", "a", "own-1")); assertEquals("/c3bot/feed/send", seen.calls.last().second)
        c.react("a", "tada", true); assertEquals("/c3bot/feed/react", seen.calls.last().second)
        c.file("f"); assertEquals(Triple("GET", "/c3bot/feed/file/f", "Bearer t"), seen.calls.last())
        assertTrue(seen.calls.all { it.third == "Bearer t" })
    }

    @Test fun mattermostPostsCarryRepliesReactionsAndFiles() {
        val p = MattermostJson.post(org.json.JSONObject("""{"id":"x","channel_id":"c","user_id":"u","message":"m","create_at":5,"root_id":"r0",
            "metadata":{"reactions":[{"user_id":"u1","emoji_name":"tada"},{"user_id":"u2","emoji_name":"tada"}],"files":[{"id":"f1","name":"a.pdf","size":10,"mime_type":"application/pdf"}]}}"""))
        assertEquals("r0", p.rootId); assertEquals(listOf("tada", "tada"), p.reactions.map { it.emoji }); assertEquals(MattermostFile("f1", "a.pdf", 10, "application/pdf"), p.files.single())
        val plain = MattermostJson.post(org.json.JSONObject("""{"id":"y","channel_id":"c","user_id":"u","message":"m","create_at":5}"""))
        assertEquals("", plain.rootId); assertTrue(plain.reactions.isEmpty() && plain.files.isEmpty())
    }
}
