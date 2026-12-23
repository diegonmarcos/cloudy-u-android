package com.diegonmarcos.superapp.updater.source

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.File
import java.io.IOException
import java.net.InetAddress
import java.net.ServerSocket
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors

/**
 * #2231: "cloud-drive could not update ... the source file does not exist (.part)". Two passes on one target: the first renamed
 * the .part into place, the second's finish() then copied a .part that was gone. finish() now tolerates a completed target and
 * says plainly when nothing exists; toFile is single-flight per target.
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

    @Test fun concurrentPassesOnOneTargetAllSucceedWithTheSameBytes() {
        val body = ByteArray(300_000) { (it % 251).toByte() }
        // Plain java.net.ServerSocket: com.sun.net.httpserver is not on the Android unit-test compile classpath.
        val server = ServerSocket(0, 16, InetAddress.getByName("127.0.0.1"))
        val accept = Thread {
            while (!server.isClosed) {
                val sock = try { server.accept() } catch (e: IOException) { break }
                Thread {
                    sock.use { s ->
                        val input = s.getInputStream().bufferedReader(Charsets.ISO_8859_1)
                        while (true) { val line = input.readLine() ?: break; if (line.isEmpty()) break }
                        val out = s.getOutputStream()
                        out.write(("HTTP/1.1 200 OK\r\nContent-Length: ${body.size}\r\n" +
                            "Content-Type: application/octet-stream\r\nConnection: close\r\n\r\n").toByteArray(Charsets.ISO_8859_1))
                        out.write(body)
                        out.flush()
                    }
                }.apply { isDaemon = true }.start()
            }
        }.apply { isDaemon = true; start() }
        try {
            val target = File(tmp(), "e.apk")
            val pool = Executors.newFixedThreadPool(4)
            val go = CountDownLatch(1)
            val url = "http://127.0.0.1:${server.localPort}/a"
            val results = (1..4).map {
                pool.submit<Long> { go.await(); Download.toFile(url, target, expectedBytes = body.size.toLong()) }
            }
            go.countDown()
            results.forEach { assertEquals(body.size.toLong(), it.get()) }
            pool.shutdown()
            assertTrue(body.contentEquals(target.readBytes()))
            assertTrue(!File(target.parentFile, "e.apk.part").exists())
        } finally {
            server.close()
            accept.join(2_000)
        }
    }
}
