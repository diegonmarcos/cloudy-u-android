package com.diegonmarcos.cloudc3

import com.diegonmarcos.cloudc3.cloud.Services
import org.json.JSONArray
import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.File

/** #2207 stage B: Services reads its two documents with kotlinx instead of org.json; every row and field of the declared files is still there, sorted by name. */
class ServicesParityTest {
    private fun file(n: String): String = listOf("data/$n", "../data/$n", "ac_cloud-c3/data/$n").map { File(it) }.first { it.exists() }.readText()

    @Test
    fun `public services keep every row and field`() {
        val arr = JSONArray(file("services_public.json"))
        val want = (0 until arr.length()).map { arr.getJSONObject(it) }.map { o ->
            Services.PublicService(o.optString("name", ""), o.optString("service", ""), o.optString("vm", ""), o.optString("public_url", ""), o.optString("auth", ""), o.optString("private_dns", ""), o.optString("category", ""))
        }.sortedBy { it.name }
        assertEquals(want, Services.publicServices())
    }

    @Test
    fun `private services keep every row and field`() {
        val arr = JSONArray(file("services_private.json"))
        val want = (0 until arr.length()).map { arr.getJSONObject(it) }.map { o ->
            Services.PrivateService(o.optString("name", ""), o.optString("service", ""), o.optString("vm", ""), o.optString("private_dns", ""), o.optString("protocol", "tcp"), o.optString("category", ""), o.optString("db_engine", ""))
        }.sortedBy { it.name }
        assertEquals(want, Services.privateServices())
    }
}
