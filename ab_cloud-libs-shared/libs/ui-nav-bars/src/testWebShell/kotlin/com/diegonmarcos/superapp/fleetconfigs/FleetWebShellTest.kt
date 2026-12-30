package com.diegonmarcos.superapp.fleetconfigs

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** #2484 #2497 the embedded web shell's files: compiled only where src/webShell is (the app links libs:web-core). */
class FleetWebShellTest {
    @Test fun `the web shell unpacks a published Html-Wasm or Html-Js build and refuses an entry outside it`() {
        fun zip(vararg names: String): java.io.InputStream {
            val out = java.io.ByteArrayOutputStream()
            java.util.zip.ZipOutputStream(out).use { z -> names.forEach { z.putNextEntry(java.util.zip.ZipEntry(it)); z.write(1); z.closeEntry() } }
            return out.toByteArray().inputStream()
        }
        val root = java.nio.file.Files.createTempDirectory("shell").toFile()
        val wasm = FleetWebView.unpack(zip("index.html", "app.js", "app.wasm"), java.io.File(root, "wasm"))
        assertTrue(java.io.File(wasm, "app.wasm").isFile)
        val js = FleetWebView.unpack(zip("dist/index.html", "dist/app.js"), java.io.File(root, "js"))
        assertEquals("dist", js.name)
        assertTrue(runCatching { FleetWebView.unpack(zip("../escape"), java.io.File(root, "bad")) }.isFailure)
        assertTrue(!java.io.File(root, "escape").exists())
        root.deleteRecursively()
    }

    @Test fun `Launch renders the local copy, offline after the first open, refreshed when newer`() {
        val home = java.nio.file.Files.createTempDirectory("launch").toFile()
        fun zip(text: String): java.io.InputStream {
            val out = java.io.ByteArrayOutputStream()
            java.util.zip.ZipOutputStream(out).use { z -> z.putNextEntry(java.util.zip.ZipEntry("index.html")); z.write(text.toByteArray()); z.closeEntry() }
            return out.toByteArray().inputStream()
        }
        val js = FleetBuildOption(FleetBuildKind.HtmlJs, null)
        val old = launchChoice(js, FleetPublished("a", "https://x/a.zip", "d1", "1".repeat(40)), null)!!
        val new = launchChoice(js, FleetPublished("a", "https://x/a.zip", "d2", "2".repeat(40)), old)!!
        assertEquals(old, launchChoice(js, null, old))
        fun page(c: FleetWebChoice, body: String?) =
            java.io.File(FleetWebView.fetch(home, c, open = { body?.let { zip(it) to {} } ?: error("offline") }), "index.html").readText()
        assertEquals("one", page(old, "one"))
        assertEquals("one", page(old, null))
        assertEquals("one", page(new, null))
        assertEquals("two", page(new, "two"))
        assertEquals(1, home.listFiles()!!.size)
        home.deleteRecursively()
    }
}
