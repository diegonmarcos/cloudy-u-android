package com.diegonmarcos.cloudnav.tracker

import org.junit.Assert.assertEquals
import org.junit.Test

class CorrectionStoreTest {
    @Test fun `corrections round-trip through the store encoding`() {
        val c = listOf(
            Correction(Correction.Type.EDIT_PLACE, 1L, 2L, place = Place(40.0, -3.0, "Dentist", city = "Madrid")),
            Correction(Correction.Type.EDIT_MODE, 3L, 4L, mode = Mode.TRAIN),
            Correction(Correction.Type.SPLIT, 5L, 9L, atMs = 7L),
        )
        val back = CorrectionStore.decode(CorrectionStore.encode(c).toString())
        assertEquals(c, back)
    }
}
