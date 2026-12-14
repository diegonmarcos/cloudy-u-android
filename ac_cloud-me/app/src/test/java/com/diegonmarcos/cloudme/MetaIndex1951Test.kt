package com.diegonmarcos.cloudme

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/**
 * #1951 the store's in-memory index (MetaIndex): a lookup answers from memory only while the file on disk is the same one, so a replaced,
 * re-marked or removed entry and a changed page are always seen at once. Pure JVM.
 */
class MetaIndex1951Test {
    @get:Rule val tmp = TemporaryFolder()
    private var now = 1_000_000_000_000L
    private val page = "https://site.example/p/"
    private fun html(css: String) = "<html><head><link rel=\"stylesheet\" href=\"$css\"></head><body>x</body></html>".toByteArray()

    @Test fun `a replaced entry is read again, never the remembered one`() {
        MetaIndex.clear()
        val s = LnktreeCacheStore(tmp.newFolder(), { now })
        val u = "https://site.example/p/a.png"
        s.put("p", u, "image/png", null, 404, ByteArray(0))
        assertEquals(404, s.get("p", u)!!.status); assertEquals(404, s.get("p", u)!!.status)   // the second lookup comes from memory
        now += 1000
        s.put("p", u, "image/png", null, 200, ByteArray(7))
        assertEquals(200, s.get("p", u)!!.status); assertEquals(now, s.get("p", u)!!.fetchedAt); assertEquals(7L, s.get("p", u)!!.body.length())
    }

    @Test fun `a removed entry is absent at once`() {
        MetaIndex.clear()
        val s = LnktreeCacheStore(tmp.newFolder(), { now })
        val u = "https://site.example/p/b.css"
        s.put("p", u, "text/css", null, 200, "b{}".toByteArray())
        assertEquals(200, s.get("p", u)!!.status)
        s.metaFile("p", u).delete()
        assertNull(s.get("p", u))
        s.put("p", u, "text/css", null, 200, "b{}".toByteArray())
        s.bodyFile("p", u).delete()
        assertNull("a meta without its body is no entry, as before the index", s.get("p", u))
        s.put("p", u, "text/css", null, 200, "b{}".toByteArray()); s.clearPage("p")
        assertNull(s.get("p", u))
    }

    @Test fun `paintable follows a changed page and its stylesheets`() {
        MetaIndex.clear()
        val s = LnktreeCacheStore(tmp.newFolder(), { now })
        s.put("p", page, "text/html", null, 200, html("one.css"))
        s.put("p", "${page}one.css", "text/css", null, 200, "a{}".toByteArray())
        assertTrue(s.paintable("p", page)); assertTrue(s.paintable("p", page))
        s.put("p", page, "text/html", null, 200, html("two.css"))   // the page now names a stylesheet that is not stored
        assertFalse(s.paintable("p", page))
        s.put("p", "${page}two.css", "text/css", null, 200, "b{}".toByteArray())
        assertTrue(s.paintable("p", page))
        s.metaFile("p", "${page}two.css").delete(); s.bodyFile("p", "${page}two.css").delete()
        assertFalse(s.paintable("p", page))
    }
}
