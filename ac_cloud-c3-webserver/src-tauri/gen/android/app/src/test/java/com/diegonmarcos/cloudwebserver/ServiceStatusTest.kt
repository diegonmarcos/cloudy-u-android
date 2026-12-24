package com.diegonmarcos.cloudwebserver

import com.diegonmarcos.superapp.core.BackgroundCards
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** #2156 the Webserver card's dots: five real probes (CardProbe), one coloured dot each, grey only while unread, refreshed on a cadence. */
class ServiceStatusTest {
    private fun io(admin: Pair<Int, String>? = 200 to """{"server":true,"running":true}""", root: Pair<Int, String>? = 200 to "x", diag: Pair<Int, String>? = 200 to "x",
               health: Pair<Int, String>? = 200 to """{"ok":true}""", sshd: Pair<Int, String>? = 200 to """{"doors":[{"port":8025},{"port":null}]}""",
               banner: Set<Int> = setOf(8025), adb: Boolean? = true) = object : CardProbe.Io {
        override fun get(port: Int, path: String): Pair<Int, String>? = when {
            port == 8002 && path == "/__app__/api/power" -> admin
            port == 8002 && path == "/__app__/api/sshd" -> sshd
            port == 8002 -> root
            port == 8003 && path == "/__diag__" -> diag
            port == 8003 -> health
            else -> null
        }
        override fun sshBanner(port: Int) = port in banner
        override fun adbRoundTrip() = adb
    }

    @Test fun `all five services up read up and draw five green dots`() {
        val w = CardProbe.run(io())
        assertEquals(BackgroundCards.Webserver.SERVICES.toSet(), w.keys)
        assertTrue(w.toString(), CardProbe.allUp(w))
        val dots = BackgroundCards.statusDots(w)
        assertEquals(5, dots.split(BackgroundCards.Webserver.DOT_UP).size - 1)
        assertTrue(dots, dots.contains("ADB Shell") && dots.contains("SSHd") && dots.contains("API"))
    }

    @Test fun `each service goes red from its own real probe and from nothing else`() {
        assertTrue(CardProbe.run(io(admin = null)).getValue("Server").startsWith("down"))
        assertTrue(CardProbe.run(io(admin = 200 to """{"server":false}""")).getValue("Server").contains("OFF"))
        assertTrue(CardProbe.run(io(diag = 503 to "stopped")).getValue("Pages").startsWith("down"))
        assertTrue(CardProbe.run(io(root = null)).getValue("Pages").startsWith("down"))
        assertTrue(CardProbe.run(io(health = 200 to """{"ok":false}""")).getValue("Api").startsWith("down"))
        assertTrue(CardProbe.run(io(banner = emptySet())).getValue("Sshd").startsWith("down"))
        assertTrue("a port that accepts but sends no banner is not sshd", CardProbe.run(io(banner = emptySet())).getValue("Sshd").contains("no SSH banner"))
        assertTrue(CardProbe.run(io(adb = false)).getValue("Adb-shell").contains("no echo"))
        assertTrue(CardProbe.run(io(adb = null)).getValue("Adb-shell").startsWith("down"))
        val one = CardProbe.run(io(adb = false))
        assertEquals("only the ADB dot is red", 4, BackgroundCards.statusDots(one).split(BackgroundCards.Webserver.DOT_UP).size - 1)
    }

    @Test fun `a probe that hangs is its own red dot and never holds the card back`() {
        val hang = object : CardProbe.Io by io() {
            override fun adbRoundTrip(): Boolean? { Thread.sleep(60_000); return true }
        }
        val t0 = System.currentTimeMillis()
        val w = CardProbe.run(hang, timeoutMs = 300)
        assertTrue("the round ends at the timeout, not at the hang", System.currentTimeMillis() - t0 < 5_000)
        assertTrue(w.getValue("Adb-shell"), w.getValue("Adb-shell").contains("timed out"))
        assertEquals("up", w.getValue("Server"))
    }

    @Test fun `grey is only the unread state, a word never goes grey`() {
        val unread = BackgroundCards.statusDots(emptyMap())
        assertEquals(5, unread.split(BackgroundCards.Webserver.DOT_UNKNOWN).size - 1)
        val read = BackgroundCards.statusDots(CardProbe.run(io(adb = null)))
        assertFalse("after a probe round no dot is grey: $read", read.contains(BackgroundCards.Webserver.DOT_UNKNOWN))
    }

    @Test fun `the card refreshes fast at first and then on a sane cadence`() {
        assertTrue(CardProbe.nextDelayMs(0, false) <= 2_000)
        assertTrue((0..2).all { CardProbe.nextDelayMs(it, true) <= 6_000 })
        assertEquals(10_000L, CardProbe.nextDelayMs(9, false))
        assertEquals(30_000L, CardProbe.nextDelayMs(9, true))
    }

    @Test fun `the sshd doors come from the route and fall back to the declared ports`() {
        assertEquals(listOf(8025, 8024), CardProbe.sshPorts(200 to """{"doors":[{"port":8025},{"port":8024},{"port":null}]}"""))
        assertEquals(CardProbe.SSH_FALLBACK, CardProbe.sshPorts(null))
        assertEquals(CardProbe.SSH_FALLBACK, CardProbe.sshPorts(200 to """{"doors":[]}"""))
    }

    @Test fun `merge puts the dots on the Status line and keeps every other field`() {
        val base = listOf("State" to "serving", "Status" to "old", "Uptime" to "1m")
        val m = ServiceStatus.merge(base, mapOf("Server" to "up"))
        assertEquals("State", m[0].first); assertEquals("Uptime", m[2].first)
        assertTrue(m[1].second.startsWith(BackgroundCards.Webserver.DOT_UP))
        assertEquals("nothing read keeps the card as it is", base, ServiceStatus.merge(base, emptyMap()))
        assertEquals("Status", ServiceStatus.merge(listOf("State" to "x"), mapOf("Server" to "up"))[0].first)
    }

    @Test fun `#2272 the card draws ADB off by design and SSHD switched off as amber, not red`() {
        assertTrue(CardProbe.adbByDesign(200 to """{"expected":"off"}""", wanted = false))
        assertTrue(!CardProbe.adbByDesign(200 to """{"expected":"off"}""", wanted = true))
        assertTrue(!CardProbe.adbByDesign(null, wanted = false))
        assertTrue(CardProbe.sshOffByChoice(200 to """{"doors":[{"switched_off":true}]}"""))
        assertTrue(!CardProbe.sshOffByChoice(200 to """{"doors":[{"switched_off":false}]}"""))
        val w = mapOf("Adb-shell" to "off: by design")
        assertTrue(BackgroundCards.statusDots(w).contains(BackgroundCards.Webserver.DOT_OFF + " ADB Shell"))
    }
}
