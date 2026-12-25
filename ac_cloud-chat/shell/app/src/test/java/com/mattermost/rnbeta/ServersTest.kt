package com.mattermost.rnbeta

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** #2405 the server records and their routes. */
class ServersTest {
    private val declared = Server("c", "Chat", "https://chat.mesh.example.com", "https://chat.example.com")

    @Test
    fun meshIsTriedFirstAndPublicIsTheFallback() {
        assertEquals(listOf(declared.mesh, declared.public), declared.urls())
        assertEquals(listOf(declared.public), declared.copy(route = "public").urls())
        assertEquals(listOf(declared.mesh), declared.copy(route = "mesh").urls())
        assertEquals("public", declared.routeOf(declared.public))
    }

    @Test
    fun anEditKeepsEveryField() {
        val edited = declared.copy(name = "Mine", route = "public", notify = false, login = "me")
        assertEquals(edited, Server.parse(edited.json()))
        assertEquals(listOf(edited), Server.merge(listOf(declared), listOf(edited), emptySet()))
    }

    @Test
    fun aRouteWithoutItsUrlIsAutomatic() {
        assertEquals("auto", Server.parse(JSONObject().put("public", "x.example.com").put("route", "mesh"))?.route)
        assertNull(Server.parse(JSONObject().put("name", "nothing")))
    }

    @Test
    fun addedAndRemovedServers() {
        val other = Server("o", "Other", public = "https://o.example.com")
        assertEquals(listOf("c", "o"), Server.merge(listOf(declared), listOf(other), emptySet()).map { it.id })
        assertEquals(listOf("o"), Server.merge(listOf(declared), listOf(other), setOf("c")).map { it.id })
        assertEquals(listOf("c"), Server.merge(listOf(declared), emptyList(), setOf("c")).map { it.id })
    }
}
