package com.diegonmarcos.superapp.fleetxray.export

import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.ZipInputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class XrayBundleTest {
    private fun unzip(bytes: ByteArray): Map<String, String> {
        val out = LinkedHashMap<String, String>()
        ZipInputStream(bytes.inputStream()).use { z ->
            while (true) { val e = z.nextEntry ?: break; out[e.name] = z.readBytes().toString(Charsets.UTF_8) }
        }
        return out
    }

    @Test fun all_is_every_other_part_in_the_declared_order() {
        assertEquals(listOf("All (one zip)", "Profile Data", "App Data", "App Cache", "Logs", "Device info"), XrayPart.entries.map { it.label })
        assertEquals(XrayPart.entries - XrayPart.ALL, XrayPart.ALL.parts())
        assertEquals(listOf(XrayPart.LOGS), XrayPart.LOGS.parts())
    }

    @Test fun a_tree_keeps_paths_skips_the_named_children_and_lists_what_it_could_not_read() {
        val root = File.createTempFile("xray", "").also { it.delete(); it.mkdirs() }
        try {
            File(root, "files/a.txt").also { it.parentFile.mkdirs() }.writeText("A")
            File(root, "cache/b.txt").also { it.parentFile.mkdirs() }.writeText("B")
            File(root, "files/cache/c.txt").also { it.parentFile.mkdirs() }.writeText("C")
            val out = ByteArrayOutputStream()
            val n = XrayBundle.write(out, "head", XrayBundle.tree(root, "app-data", setOf("cache")) + XrayEntry("gone") { File(root, "none").inputStream() })
            val z = unzip(out.toByteArray())
            assertEquals(2 to 1, n)
            assertEquals("A", z["app-data/files/a.txt"])
            assertEquals("C", z["app-data/files/cache/c.txt"])
            assertTrue("app-data/cache/b.txt" !in z)
            assertTrue(z.getValue(XrayBundle.INDEX).contains("unreadable: 1") && z.getValue(XrayBundle.INDEX).contains("gone"))
        } finally {
            root.deleteRecursively()
        }
    }
}
