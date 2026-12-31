package com.diegonmarcos.cgomniverse

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.net.ServerSocket
import java.util.concurrent.ConcurrentHashMap
import kotlin.concurrent.thread

/** #2510 the one offline store against a local server: a recorded world answers with the server gone, and its size is what is on disk. */
class WorldStoreTest {
    @get:Rule val tmp = TemporaryFolder()

    /** path -> body; `Location:` as the body's prefix is a redirect. */
    private val files = ConcurrentHashMap<String, String>()
    private val hits = ConcurrentHashMap<String, Int>()
    private val server = ServerSocket(0)
    private val base = "http://127.0.0.1:${server.localPort}"

    init {
        thread(isDaemon = true) {
            while (!server.isClosed) runCatching {
                server.accept().use { s ->
                    val input = s.getInputStream().bufferedReader()
                    val path = input.readLine().split(' ')[1]
                    while (input.readLine().orEmpty().isNotEmpty()) Unit
                    hits.merge(path, 1, Int::plus)
                    val body = files[path]
                    val head = when {
                        body == null -> "404 Not Found"
                        body.startsWith("Location:") -> "302 Found\r\n$body"
                        else -> "200 OK\r\nContent-Type: " + (if (path.endsWith(".js")) "text/javascript" else "text/html; charset=utf-8")
                    }
                    val bytes = body.orEmpty().takeUnless { it.startsWith("Location:") }.orEmpty().toByteArray()
                    s.getOutputStream().write("HTTP/1.1 $head\r\nContent-Length: ${bytes.size}\r\nConnection: close\r\n\r\n".toByteArray() + bytes)
                    s.getOutputStream().flush()
                }
            }
        }
    }

    @After fun stop() = server.close()

    private fun store() = WorldStore(tmp.root, background = { it() })
    private fun get(path: String, mainFrame: Boolean = false) = WorldStore.Request("$base$path", mainFrame = mainFrame)
    private fun WorldStore.text(path: String, online: Boolean = true, id: String = "floor796", mainFrame: Boolean = false) =
        answer(id, get(path, mainFrame), online)?.body?.use { it.readBytes().decodeToString() }

    @Test fun aRecordedWorldLoadsWithTheNetworkOff() {
        files["/"] = "<script src='a.js'></script>"; files["/a.js"] = "go()"; files["/d?r=0.1"] = "data"
        val s = store()
        assertEquals("<script src='a.js'></script>", s.text("/", mainFrame = true))
        assertEquals("go()", s.text("/a.js")); assertEquals("data", s.text("/d?r=0.1"))
        assertEquals("fetched once", 1, hits["/a.js"])
        server.close()
        val again = store()
        assertEquals("<script src='a.js'></script>", again.text("/", online = false, mainFrame = true))
        assertEquals("go()", again.text("/a.js", online = false))
        assertEquals("a query never stored gets the newest of its path", "data", again.text("/d?r=0.9", online = false))
        assertNull(again.text("/never.js", online = false))
        assertNull("another world holds nothing of this one", again.text("/a.js", online = false, id = "messenger"))
    }

    @Test fun theStoreAnswersFirstAndRefreshesBehind() {
        files["/a.js"] = "one"
        val s = store(); s.text("/a.js")
        files["/a.js"] = "two"
        assertEquals("one", s.text("/a.js"))
        assertEquals("two", s.text("/a.js"))
        assertEquals("refreshed once per run", 2, hits["/a.js"])
    }

    @Test fun aChangedPageIsKeptOnlyWithTheFilesItNames() {
        files["/"] = "<script src='old.js'></script>"; files["/old.js"] = "o"
        val s = store(); s.text("/", mainFrame = true); s.text("/old.js")
        files["/"] = "<script src='new.js'></script>"; files["/new.js"] = "n"
        s.text("/", mainFrame = true)
        server.close()
        assertEquals("<script src='new.js'></script>", s.text("/", online = false, mainFrame = true))
        assertEquals("n", s.text("/new.js", online = false))
    }

    @Test fun aRedirectedPageLoadsAtItsRealAddress() {
        files["/go"] = "Location: /there/"; files["/there/"] = "here"
        val s = store()
        assertTrue(s.text("/go", mainFrame = true)!!.contains("location.replace(\"$base/there/\")"))
        assertTrue(s.text("/go", online = false, mainFrame = true)!!.contains("$base/there/"))
    }

    @Test fun liveCallsAreNeverAnsweredByTheStore() {
        val s = store()
        assertNull(s.answer("floor796", WorldStore.Request("$base/chat", method = "POST"), true))
        assertNull(s.answer("floor796", WorldStore.Request("ws://127.0.0.1/live"), true))
        assertNull(s.answer("floor796", WorldStore.Request("$base/events", headers = mapOf("Accept" to "text/event-stream")), true))
        assertNull(s.answer("../x", get("/a.js"), true))
    }

    @Test fun sizeIsWhatIsOnDiskAndClearFreesIt() {
        files["/a.js"] = "x".repeat(5000)
        val s = store(); s.text("/a.js")
        File(tmp.root, "site/galaxy").apply { mkdirs() }.resolve("index.html").writeText("12345")
        val disk = File(tmp.root, "recorded/floor796").walkTopDown().filter { it.isFile }.sumOf { it.length() }
        assertTrue(disk >= 5000)
        assertEquals(disk, s.bytes("floor796"))
        assertEquals(5L, s.bytes("galaxy"))
        assertEquals(listOf("floor796", "galaxy"), s.worlds())
        s.clear("floor796")
        assertEquals(0L, s.bytes("floor796")); assertEquals(5L, s.bytes("galaxy"))
        s.clear("galaxy")
        assertTrue(s.worlds().isEmpty())
    }

    /** The WebView's HTTP cache can never stand in for the store; each mutant turns this guard red. */
    @Test fun theWebViewCacheIsNotReliedOn() {
        val page = listOf(File("src/main/java"), File("app/src/main/java")).first { it.isDirectory }
            .resolve("com/diegonmarcos/cgomniverse/ui/GalaxyPage.kt").readText()
        val needed = listOf(
            "wv.settings.cacheMode = WebSettings.LOAD_NO_CACHE", "serviceWorkerWebSettings.cacheMode = WebSettings.LOAD_NO_CACHE",
            "local?.intercept(request) ?: Pinned.intercept(c, w.id, request, refreshing, fromCopy) ?: super",
        )
        fun missing(src: String) = needed.filterNot { src.contains(it) }
        assertTrue(missing(page).toString(), missing(page).isEmpty())
        needed.forEach { assertFalse(it, missing(page.replace(it, it.replace("LOAD_NO_CACHE", "LOAD_DEFAULT").replace("w.id", "null"))).isEmpty()) }
    }
}
