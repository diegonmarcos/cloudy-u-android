package com.diegonmarcos.superapp.core

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** #2119 an app's crash and alert posts to its alert channel: no secret and no personal data leave, frames stay; de-dup and rate. */
class AlertChannelTest {

    private val crash = """
        java.lang.IllegalStateException: sync of owner@example.org failed with Authorization: Bearer abcdefghijklmnopqrstuvwxyz
        	at com.diegonmarcos.drive.Sync.run(Sync.kt:42)
        	at android.os.Handler.dispatchMessage(Handler.java:99)
        Caused by: java.io.IOException: POST https://api.example.io/x?access_token=abc123&page=2 from 81.2.69.160 (mesh 10.0.0.6)
        password=hunter2 api_key: "k-123" token tk_AAAAAAAAAAAAAAAAAAAA ghp_0123456789abcdefghijABCDEFGHIJ0123
        jwt eyJhbGciOiJIUzI1NiJ9.eyJzdWIiOiIxMjM0NTY3ODkwIn0.c2lnbmF0dXJlc2lnbmF0dXJl wifi aa:bb:cc:dd:ee:ff
        file /storage/emulated/0/Documents/diego.pdf call +34 612 345 678 uri content://com.android.contacts/contacts/42
        -----BEGIN RSA PRIVATE KEY-----
        MIIEsecret
        -----END RSA PRIVATE KEY-----
        version 1.2.3 at 12:30:45 build 20261214
    """.trimIndent()

    @Test fun crashPostCarriesNoSecretAndNoPersonalData() {
        val out = AlertChannelCore.redact(crash)
        for (leak in listOf("owner@example.org", "abcdefghijklmnopqrstuvwxyz", "access_token=abc123", "81.2.69.160", "hunter2", "k-123", "tk_AAAA",
            "ghp_0123", "eyJhbGci", "aa:bb:cc:dd:ee:ff", "Documents/diego.pdf", "612 345 678", "contacts/42", "MIIEsecret")) {
            assertFalse("leaked $leak in:\n$out", out.contains(leak))
        }
    }

    @Test fun crashPostKeepsWhatExplainsTheCrash() {
        val out = AlertChannelCore.redact(crash)
        for (keep in listOf("java.lang.IllegalStateException", "at com.diegonmarcos.drive.Sync.run(Sync.kt:42)", "Handler.java:99", "page=2", "mesh 10.0.0.6", "version 1.2.3 at 12:30:45", "build 20261214")) {
            assertTrue("lost $keep in:\n$out", out.contains(keep))
        }
    }

    @Test fun redactionIsIdempotentCappedAndStripsControlCharacters() {
        val once = AlertChannelCore.redact(crash)
        assertEquals(once, AlertChannelCore.redact(once))
        val big = AlertChannelCore.redact("x ".repeat(10_000), 300)
        assertTrue(big.length <= 300 && big.endsWith("(truncated)"))
        assertEquals("a b", AlertChannelCore.redact("a\u0001b"))
    }

    @Test fun sameTitleInsideTheWindowPostsOnceAndTheCountRidesOnTheNext() {
        val g = AlertChannelCore.Gate
        val st = AlertChannelCore.Gate.State()
        val t0 = 1_765_000_000_000L
        assertTrue(g.decide(st, "Sync failed: 3 files", t0).post)
        assertFalse("digits are folded", g.decide(st, "Sync failed: 4 files", t0 + 1_000).post)
        assertFalse(g.decide(st, "Sync failed: 5 files", t0 + 2_000).post)
        val next = g.decide(st, "Sync failed: 6 files", t0 + g.WINDOW_MS + 1)
        assertEquals(AlertChannelCore.Gate.Decision(true, 2), next)
    }

    @Test fun ratePerHourHoldsTheRestBack() {
        val g = AlertChannelCore.Gate
        val st = AlertChannelCore.Gate.State()
        val t0 = 1_765_000_000_000L
        val posted = (0 until g.PER_HOUR + 3).count { g.decide(st, "distinct alert ${('a' + it)}", t0 + it).post }
        assertEquals(g.PER_HOUR, posted)
        assertTrue(g.decide(st, "another one z", t0 + 3_600_001).post)
    }

    @Test fun gateStateSurvivesARestart() {
        val g = AlertChannelCore.Gate
        val st = AlertChannelCore.Gate.State()
        val t0 = 1_765_000_000_000L
        g.decide(st, "Service error", t0)
        val back = g.load(g.save(st))
        assertFalse("a restart does not re-open the window", g.decide(back, "Service error", t0 + 10).post)
        assertTrue(g.load("garbage\nt\tx\nf\t1\tz\tq").last.isEmpty())
    }

    @Test fun anAlertWaitsInTheOfflineQueueLikeACrash() {
        val dir = File(System.getProperty("java.io.tmpdir"), "alert-q-${System.nanoTime()}")
        val f = TelemetryQueue.enqueue(dir, """{"kind":"alert","title":"Sync failed"}""")
        assertTrue(f != null && f.exists())
        var sent = 0
        TelemetryQueue.drain(dir) { sent++; true }
        assertEquals(1, sent)
        dir.deleteRecursively()
    }
}
