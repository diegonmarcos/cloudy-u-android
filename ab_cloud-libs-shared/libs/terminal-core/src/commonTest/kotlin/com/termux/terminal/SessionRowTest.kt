package com.termux.terminal

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** #2490 the drawer rows read as the Java adapters composed them before they shared [SessionRow]. */
class SessionRowTest {
    @Test fun labels() {
        assertEquals("[1] ", SessionRow(1, null, null, true, 0).text)
        assertEquals("[2] ~/x", SessionRow(2, "", "~/x", true, 0).text)
        assertEquals("[3] build\n~/x", SessionRow(3, "build", "~/x", true, 0).text)
        assertEquals("[3] build".length, SessionRow(3, "build", "~/x", true, 0).boldLength)
        assertEquals("[4] ssh", SessionRow(4, "ssh", "", true, 0).text)
    }

    @Test fun state() {
        assertFalse(SessionRow(1, "", "", true, 1).failed)
        assertFalse(SessionRow(1, "", "", false, 0).failed)
        assertTrue(SessionRow(1, "", "", false, 2).failed)
    }
}
