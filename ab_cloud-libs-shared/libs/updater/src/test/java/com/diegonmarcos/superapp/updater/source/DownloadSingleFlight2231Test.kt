package com.diegonmarcos.superapp.updater.source

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.File
import java.io.IOException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors

/**
 * #2231: "cloud-drive could not update ... the source file does not exist (.part)". Two passes on one target: the first renamed
 * the .part into place, the second's finish() then copied a .part that was gone. finish() now tolerates a completed target and
 * says plainly when nothing exists; toFile is single-flight per target and returns an already finished artifact untouched.
 */
class DownloadSingleFlight2231Test {
    private fun tmp(): File = java.nio.file.Files.createTempDirectory("dl2231").toFile().apply { deleteOnExit() }

    @Test fun finishWithVanishedPartReturnsTheCompletedTarget() {
        val d = tmp()
        val target = File(d, "a.apk").apply { writeBytes(ByteArray(10)) }
        assertEquals(10L, Download.finish(File(d, "a.apk.part"), target))
    }

    @Test fun finishWithNothingOnDiskIsAClearIoException() {
        val d = tmp()
        try {
            Download.finish(File(d, "b.apk.part"), File(d, "b.apk"))
            fail("expected IOException")
        } catch (e: IOException) {
            assertTrue(e.message!!.contains("vanished"))
        }
    }

    @Test fun finishMovesAPartIntoPlace() {
        val d = tmp()
        val part = File(d, "c.apk.part").apply { writeBytes(ByteArray(7)) }
        val target = File(d, "c.apk")
        assertEquals(7L, Download.finish(part, target))
        assertTrue(target.isFile && !part.exists())
    }

    @Test fun aSecondPassOnAFinishedTargetNeverTouchesTheNetwork() {
        val d = tmp()
        val target = File(d, "e.apk").apply { writeBytes(ByteArray(64)) }
        val pool = Executors.newFixedThreadPool(4)
        val go = CountDownLatch(1)
        val results = (1..4).map {
            pool.submit<Long> { go.await(); Download.toFile("http://127.0.0.1:1/never", target, expectedBytes = 64) }
        }
        go.countDown()
        results.forEach { assertEquals(64L, it.get()) }
        pool.shutdown()
    }
}
