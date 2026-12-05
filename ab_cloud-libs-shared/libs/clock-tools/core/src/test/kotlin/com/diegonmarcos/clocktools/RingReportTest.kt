package com.diegonmarcos.clocktools

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * #2036 (reopened) the ring report's rules: the first failing step in the phone's order, what the user could see, the
 * stored list (newest first, one entry per ring, at most KEEP), when the ring screen is started directly, and which ring a
 * Volume Down stops. test-clock-1970.yml plants a mutant for each rule and this suite must turn red on every one.
 */
class RingReportTest {
    private val ok = RingReport(at = 1000, key = "alarm:1", label = "Wake up", host = "com.diegonmarcos.cloudagenda", version = "0.3.1",
        notificationsEnabled = true, channelImportance = AlarmAlert.IMPORTANCE_HIGH, canFullScreen = true, fullScreenAttached = true,
        posted = true, checked = true, screenOn = false, locked = true, activityLaunched = true)

    @Test fun `every grant and the ring screen opened is OK and full screen`() {
        assertEquals(RingReport.Step.OK, ok.step())
        assertEquals(AlarmAlert.Shows.FULL_SCREEN, ok.shows())
    }

    @Test fun `the steps fail in the phone's order`() {
        assertEquals(RingReport.Step.NOTIFICATIONS_OFF, ok.copy(notificationsEnabled = false, channelImportance = 0, canFullScreen = false).step())
        assertEquals(RingReport.Step.CHANNEL_OFF, ok.copy(channelImportance = 0, canFullScreen = false).step())
        assertEquals(RingReport.Step.CHANNEL_LOW, ok.copy(channelImportance = 3).step())
        assertEquals(RingReport.Step.PENDING, ok.copy(checked = false, posted = false).step())
        assertEquals(RingReport.Step.NOT_POSTED, ok.copy(posted = false, canFullScreen = false).step())
        assertEquals(RingReport.Step.FULL_SCREEN_DENIED, ok.copy(canFullScreen = false, activityLaunched = false).step())
        assertEquals(RingReport.Step.RING_SCREEN_NOT_OPENED, ok.copy(activityLaunched = false).step())
    }

    @Test fun `an unlocked screen with the card popping up is not a failure, nor an alarm with full screen switched off`() {
        assertEquals(RingReport.Step.OK, ok.copy(screenOn = true, locked = false, activityLaunched = false).step())
        assertEquals(RingReport.Step.OK, ok.copy(fullScreenAttached = false, activityLaunched = false, canFullScreen = false).step())
        // a direct start that never opened is
        assertEquals(RingReport.Step.RING_SCREEN_NOT_OPENED, ok.copy(screenOn = true, locked = false, activityTried = true, activityLaunched = false).step())
    }

    @Test fun `what the user saw follows the card really posted`() {
        assertEquals(AlarmAlert.Shows.NOTHING, ok.copy(posted = false, activityLaunched = false).shows())
        assertEquals(AlarmAlert.Shows.HEADS_UP, ok.copy(canFullScreen = false, activityLaunched = false).shows())
        assertEquals(AlarmAlert.Shows.SHADE_ONLY, ok.copy(channelImportance = 3, activityLaunched = false).shows())
        assertEquals(AlarmAlert.Shows.NOTHING, ok.copy(notificationsEnabled = false, posted = false, activityLaunched = false).shows())
        assertEquals("a ring screen started directly is seen without a card", AlarmAlert.Shows.FULL_SCREEN,
            ok.copy(notificationsEnabled = false, posted = false, activityLaunched = true).shows())
    }

    @Test fun `the report survives the store with every field`() {
        val r = ok.copy(versionCode = 32_000_000, sdk = 36, device = "samsung SM-A376B", exactAlarms = false, batteryUnrestricted = false,
            activityTried = true, stoppedBy = RingReport.BY_VOLUME_DOWN, stoppedAt = 2000)
        assertEquals(listOf(r), RingReport.decode(RingReport.encode(listOf(r))))
        val o = r.toJson()
        assertEquals("OK", o.getString("step"))
        assertEquals("FULL_SCREEN", o.getString("shows"))
        assertEquals("com.diegonmarcos.cloudagenda", o.getString("host"))
        assertEquals(AlarmAlert.IMPORTANCE_HIGH, o.getInt("channel_importance"))
        assertTrue(o.getBoolean("notifications_enabled") && o.getBoolean("can_full_screen") && o.getBoolean("posted") && o.getBoolean("activity_launched"))
        assertEquals(emptyList<RingReport>(), RingReport.decode(null))
        assertEquals(emptyList<RingReport>(), RingReport.decode("not json"))
    }

    @Test fun `the list keeps the newest first, one entry per ring, at most KEEP`() {
        var list = emptyList<RingReport>()
        for (i in 1..12) list = RingReport.put(list, ok.copy(at = i.toLong()))
        assertEquals(RingReport.KEEP, list.size)
        assertEquals(12L, list.first().at)
        list = RingReport.put(list, list[3].copy(posted = false))
        assertEquals(RingReport.KEEP, list.size)
        assertEquals("an update replaces its ring's entry and comes first", 9L, list.first().at)
        assertFalse(list.first().posted)
        assertEquals(1, list.count { it.at == 9L })
    }

    @Test fun `the open report of a ring is the newest not ended`() {
        val a = ok.copy(at = 1, stoppedBy = RingReport.BY_STOP)
        val b = ok.copy(at = 2)
        assertEquals(b, RingReport.open(listOf(b, a), "alarm:1"))
        assertNull(RingReport.open(listOf(a), "alarm:1"))
        assertNull(RingReport.open(listOf(b), "alarm:2"))
        // an older ring of the same alarm left open is not the ring that ends now
        val older = ok.copy(at = 1)
        assertEquals(older, RingReport.open(listOf(b, older), "alarm:1", since = 1))
        assertNull(RingReport.open(listOf(b, older), "alarm:1", since = 3))
    }

    @Test fun `the ring screen is started directly when the card cannot open it or the app is in front`() {
        assertFalse(RingReport.startDirectly(ok, inFront = false))
        assertTrue(RingReport.startDirectly(ok, inFront = true))
        assertTrue(RingReport.startDirectly(ok.copy(notificationsEnabled = false), inFront = false))
        assertTrue(RingReport.startDirectly(ok.copy(channelImportance = 3), inFront = false))
        assertTrue(RingReport.startDirectly(ok.copy(canFullScreen = false), inFront = false))
        assertFalse("an alarm with full screen off never opens it", RingReport.startDirectly(ok.copy(fullScreenAttached = false, canFullScreen = false), inFront = true))
    }

    @Test fun `Volume Down stops the newest ring and only a step down counts`() {
        val d = ClockData(ringing = listOf(Ring("timer:2", "", 1), Ring("alarm:1", "Wake up", 2)))
        assertEquals("alarm:1", RingReport.volumeDownKey(d))
        assertNull(RingReport.volumeDownKey(ClockData()))
        assertTrue(RingReport.isVolumeDown(5, 4))
        assertFalse(RingReport.isVolumeDown(5, 5))
        assertFalse(RingReport.isVolumeDown(4, 5))
    }
}
