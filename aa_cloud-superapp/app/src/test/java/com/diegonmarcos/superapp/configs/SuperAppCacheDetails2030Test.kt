package com.diegonmarcos.superapp.configs

import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/**
 * #2030 the SuperApp's Cache & Data sections. Each assertion names the mutant it kills: the ledger read oldest first, a month's
 * mobile and Wi-Fi swapped, the app and SIM rows of another month counted, a malformed row shown, the section sized by traffic
 * instead of the ledger file, a board cache that does not exist shown, the boards not sorted.
 */
class SuperAppCacheDetails2030Test {
    @get:Rule val tmp = TemporaryFolder()
    private val labels = SuperAppCacheDetails.Labels("mobile", "Wi-Fi", "apps", "SIMs")

    @Test fun each_stored_month_is_a_line_newest_first() {
        val months = "2026-10|1048576|1048576|0|1073741824\n2026-11|524288|0|2048|0\nbroken|x\n"
        val apps = "2026-11|a.b|10\n2026-11|c.d|5\n2026-10|e.f|1\n"
        val subs = "2026-11|0|Carrier|1|1\n"
        val r = SuperAppCacheDetails.usage(months, apps, subs, 4321L, 99L, labels)
        assertEquals(
            listOf(
                "2026-11 · mobile 512.0 KB · Wi-Fi 2.0 KB · 2 apps · 1 SIMs",          // mutant: oldest first, or another month's rows
                "2026-10 · mobile 2.0 MB · Wi-Fi 1.0 GB · 1 apps · 0 SIMs",            // mutant: mobile and Wi-Fi swapped
            ),
            r.children.map { it.name },
        )
        assertEquals(2L, r.files)                                                       // mutant: the malformed row shown
        assertEquals(4321L, r.bytes)                                                    // mutant: sized by traffic, not by the ledger file
        assertEquals(99L, r.newest)
        assertEquals("2026-11|524288|0|2048|0".length + 1L, r.children[0].bytes)        // a line's size is its row in the ledger
        assertEquals(4L, r.children[0].files)                                           // the month row, two app rows, one SIM row
        assertEquals(0, SuperAppCacheDetails.usage("", "", "", 0L, 0L, labels).children.size)
    }

    @Test fun each_board_cache_that_exists_is_a_line_largest_first() {
        val a = File(tmp.root, "a.xml").apply { writeBytes(ByteArray(10)) }
        val b = File(tmp.root, "b.json").apply { writeBytes(ByteArray(300)) }
        val r = SuperAppCacheDetails.boards(listOf("A" to a, "B" to b, "missing" to File(tmp.root, "none.xml")))
        assertEquals(listOf("B", "A"), r.children.map { it.name })                     // mutant: unsorted, or the missing cache shown
        assertEquals(310L, r.bytes)
        assertEquals(2L, r.files)
    }

    @Test fun sizes_read_like_the_page() {
        assertEquals("999 B", SuperAppCacheDetails.size(999))
        assertEquals("1.5 KB", SuperAppCacheDetails.size(1536))
        assertEquals("1.0 GB", SuperAppCacheDetails.size(1L shl 30))
    }
}
