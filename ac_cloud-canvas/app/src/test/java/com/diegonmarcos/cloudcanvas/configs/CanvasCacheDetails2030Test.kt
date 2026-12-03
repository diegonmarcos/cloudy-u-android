package com.diegonmarcos.cloudcanvas.configs

import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/** #2030 Cloud Canvas' Cache & Data drawings section: one line per board and painting file; a mutant counting other files fails. */
class CanvasCacheDetails2030Test {
    @get:Rule val tmp = TemporaryFolder()

    @Test fun each_board_and_painting_file_is_a_line() {
        val files = tmp.newFolder("files")
        File(files, "boards").mkdirs(); File(files, "boards/boards.json").writeBytes(ByteArray(60)); File(files, "boards/b1.json").writeBytes(ByteArray(700))
        File(files, "painter").mkdirs(); File(files, "painter/painter.json").writeBytes(ByteArray(300))
        File(files, "audio-latency.txt").writeBytes(ByteArray(8000))          // not a drawing
        val r = CanvasCacheDetails.drawings(files)
        assertEquals(listOf("Board · b1.json", "Painting · painter.json", "Board · boards.json"), r.children.map { it.name })
        assertEquals(1060L, r.bytes)                                           // mutant: the latency file counted adds 8000
        assertEquals(3L, r.files)
        assertEquals(0L, CanvasCacheDetails.drawings(File(files, "absent")).bytes)
    }
}
