package com.diegonmarcos.cloudstore

import com.diegonmarcos.superapp.appstore.StorePhoneReporter
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * #2149 P4 what Cloud Store reports to the c3 API: the declared dataset (mesh first with no bearer, the public base is the only one with the bearer, the path with
 * {host}, the model-to-host table), the host a phone reports as, and the rule for when a report goes out (a change, or the heartbeat).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class StorePhoneReporterTest {
    private val dataset: String by lazy {
        var dir = File("").absoluteFile
        while (dir.parentFile != null && !File(dir, "data/fleet/appstore-report.json").isFile) dir = dir.parentFile
        File(dir, "data/fleet/appstore-report.json").readText()
    }
    private val manifest: String by lazy {
        var dir = File("").absoluteFile
        while (dir.parentFile != null && !File(dir, "data/fleet/manifest.json").isFile) dir = dir.parentFile
        File(dir, "data/fleet/manifest.json").readText()
    }

    @Test fun `the served dataset is mesh first without a bearer, the public base is the only bearer leg`() {
        val d = StorePhoneReporter.parseDecl(dataset)
        assertEquals("/stores/phone/{host}/state", d.path)
        assertEquals(2, d.bases.size)
        assertFalse(d.bases[0].bearer); assertTrue(d.bases[0].url, d.bases[0].url.contains(".mesh."))
        assertTrue(d.bases[1].bearer); assertTrue(d.bases[1].url.startsWith("https://"))
        assertEquals(1, d.bases.count { it.bearer })
    }

    @Test fun `the dataset is declared in the fleet data manifest`() = assertTrue(manifest.contains("\"appstore-report\""))

    @Test fun `a phone reports as the declared host whose model prefix matches, else as its model slug`() {
        val h = StorePhoneReporter.parseDecl(dataset).hosts
        assertEquals("samsung-a37", StorePhoneReporter.hostFor("SM-A376B", h))
        assertEquals("samsung-s21plus", StorePhoneReporter.hostFor("SM-G996B", h))
        assertEquals("pixel-8-pro", StorePhoneReporter.hostFor("Pixel 8 Pro", h))
        assertEquals("android", StorePhoneReporter.hostFor("", h))
        assertTrue(StorePhoneReporter.hostFor("A very long model name that goes on and on and on", h).length <= 40)
    }

    @Test fun `a report goes out on a change or when the heartbeat is due, never twice unchanged`() {
        assertTrue(StorePhoneReporter.due("a", "b", 1_000, 1_001, 600))
        assertFalse(StorePhoneReporter.due("a", "a", 1_000, 1_000 + 599_000, 600))
        assertTrue(StorePhoneReporter.due("a", "a", 1_000, 1_000 + 600_000, 600))
        assertTrue(StorePhoneReporter.due("a", "", 0, 5, 600))
    }
}
