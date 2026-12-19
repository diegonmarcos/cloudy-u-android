package com.diegonmarcos.cloudc3

import com.diegonmarcos.cloudc3.cloud.Services
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.File

/** #2207 stage B: Services reads its two documents with kotlinx instead of org.json; every row and field of the declared files is still there (read here straight from the file), sorted by name. */
class ServicesParityTest {
    private fun rows(n: String): List<JsonObject> = (Json.parseToJsonElement(file(n)) as JsonArray).map { it as JsonObject }

    /** A JSON null is no value (""): org.json printed it as the word "null" (db_engine: null rows showed "null" as an engine), the one deliberate difference. */
    private fun JsonObject.s(k: String, d: String = ""): String = (this[k] as? JsonPrimitive)?.takeIf { it !is JsonNull }?.content ?: d

    private fun file(n: String): String = listOf("data/$n", "../data/$n", "ac_cloud-c3/data/$n").map { File(it) }.first { it.exists() }.readText()

    @Test
    fun `public services keep every row and field`() {
        val want = rows("services_public.json").map { o ->
            Services.PublicService(o.s("name", ""), o.s("service", ""), o.s("vm", ""), o.s("public_url", ""), o.s("auth", ""), o.s("private_dns", ""), o.s("category", ""))
        }.sortedBy { it.name }
        assertEquals(want, Services.publicServices())
    }

    @Test
    fun `private services keep every row and field`() {
        val want = rows("services_private.json").map { o ->
            Services.PrivateService(o.s("name", ""), o.s("service", ""), o.s("vm", ""), o.s("private_dns", ""), o.s("protocol", "tcp"), o.s("category", ""), o.s("db_engine", ""))
        }.sortedBy { it.name }
        assertEquals(want, Services.privateServices())
    }
}
