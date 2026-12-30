package com.diegonmarcos.clocktools

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * #2490 what a phone already holds was written by Android's org.json (a "/" escaped as "\/", numbers as numbers): the
 * kotlinx.serialization reading must give the same values, and read loose types the way org.json did.
 */
class StoredJsonParityTest {
    @Test fun `a store written by org json decodes to the same values`() {
        val d = ClockCodec.decode(
            """{"alarms":[{"id":3,"minute":420,"label":"Gym","sound":"content:\/\/media\/1","enabled":"false","days":"5"}],""" +
                """"zones":["Europe\/Madrid","Asia\/Tokyo"],"home":"Asia\/Tokyo","interval":null,"wheel_presets":null,"seq":3}""",
        )
        val a = d.alarms.single()
        assertEquals("content://media/1", a.sound)
        assertEquals(false, a.enabled)
        assertEquals(5, a.days)
        assertEquals(listOf("Europe/Madrid", "Asia/Tokyo"), d.zones)
        assertEquals("Asia/Tokyo", d.home)
        assertNull(d.interval)
        assertNull(d.wheelPresets)
        assertEquals(3L, d.seq)
    }

    @Test fun `what is written reads back, and no default city stays none`() {
        val d = ClockData(alarms = listOf(Alarm(1, 60, label = "a \"quoted\" / label")), zones = listOf("UTC"), seq = 1)
        assertEquals(d, ClockCodec.decode(ClockCodec.encode(d)))
        assertTrue(""""home":null""" in ClockCodec.encode(d))
    }

    @Test fun `unreadable text is an empty clock`() {
        assertEquals(ClockData(), ClockCodec.decode("not json"))
        assertEquals(ClockData(), ClockCodec.decode(null))
    }
}
