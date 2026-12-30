package com.diegonmarcos.cloudnav.routes

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class DeviceAttitudeTest {
    @Test fun attitudeFollowsTheScreenRotation() {
        assertEquals(10f to 20f, attitudeOf(10.0, 20.0, 0))
        assertEquals(-20f to 10f, attitudeOf(10.0, 20.0, 90))
        assertEquals(-10f to -20f, attitudeOf(10.0, 20.0, 180))
        assertEquals(20f to -10f, attitudeOf(10.0, 20.0, 270))
    }

    @Test fun headingNeedsANorthReference() {
        assertEquals(270f, headingOf(90.0, true, null, 0))
        assertEquals(30f, headingOf(90.0, false, 30.0, 0))
        assertEquals(10f, headingOf(80.0, true, null, 90))
        assertNull(headingOf(90.0, false, null, 0))
        assertNull(headingOf(null, true, null, 0))
    }
}
