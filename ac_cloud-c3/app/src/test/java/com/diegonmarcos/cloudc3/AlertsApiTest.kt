package com.diegonmarcos.cloudc3

import com.diegonmarcos.cloudc3.pages.AlertsApi
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** #2490 the browser's channel reader: c3-infra-api's two answers become the cache the APK's screens draw. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class AlertsApiTest {
    @Test fun `the list answer gives every row its post times and the newest its title`() {
        val body = """{"read_error":null,"rows":[{"topic":"a","times":[10,30,20],"last_title":"down","last_priority":5},{"topic":null,"times":[1]},{"topic":"b","times":[]}]}"""
        val c = AlertsApi.listCache(body, 99)
        assertEquals(setOf("a"), c.posts.keys)
        assertEquals(listOf(30L, 20L, 10L), c.posts.getValue("a").map { it.time })
        assertEquals(listOf("down", null, null), c.posts.getValue("a").map { it.title })
        assertEquals(listOf(5, 3, 3), c.posts.getValue("a").map { it.priority })
        assertEquals(99L, c.asOfS)
        assertNull(c.lastError)
    }

    @Test fun `the messages answer keeps every field, newest first`() {
        val got = AlertsApi.messages("""{"messages":[{"id":"1","time":5,"title":null,"message":"m","priority":4,"tags":["x"]},{"id":"2","time":9,"title":"t","message":"n"}]}""", "a")!!
        assertEquals(listOf("2", "1"), got.map { it.id })
        assertEquals("t", got[0].title)
        assertEquals(listOf("x"), got[1].tags)
        assertEquals(4, got[1].priority)
        assertNull(AlertsApi.messages("<html>sign in</html>", "a"))
    }

    @Test fun `the read state survives the browser's store`() {
        val m = mapOf("app:cloud-c3" to 12L, "infra" to 7L)
        assertEquals(m, AlertsApi.decodeReads(AlertsApi.encodeReads(m)))
        assertEquals(emptyMap<String, Long>(), AlertsApi.decodeReads(null))
    }
}
