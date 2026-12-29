package com.diegonmarcos.cloudc3

import com.diegonmarcos.cloudc3.pages.FleetModel
import com.diegonmarcos.cloudc3.pages.InfraSections
import com.diegonmarcos.cloudc3.pages.StorageDecl
import com.diegonmarcos.superapp.bottomnav.SecondRowMode
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** #2469 Infra reorganised into Providers, Hosts, Storage and Diagrams: nothing of Bare, Services and Diagrams is lost, old ids still open. */
class Infra2469Test {
    private val nav = Declarations.nav
    private val infra = nav.section("infra")!!
    private val before = Json.parseToJsonElement(javaClass.classLoader!!.getResource("nav/nav2250_before.json")!!.readText()).jsonObject

    @Test
    fun `every page of the previous Infra is still declared, under a row of one of the four menus, with a left side menu`() {
        val now = infra.groups.flatMap { g -> g.pages.map { it.id } }
        before["pages"]!!.jsonArray.map { it.jsonObject }.filter { it["section"]!!.jsonPrimitive.content == "infra" }
            .map { it["id"]!!.jsonPrimitive.content }.filter { it != "projects" }.forEach { assertTrue("$it is gone", it in now) }
        assertEquals("every page is in exactly one row", now.sorted(), infra.pages.map { it.id }.sorted())
        assertEquals(SecondRowMode.SideMenu, infra.rows)
        assertEquals(listOf("Providers", "Hosts", "Storage", "Diagrams"), Declarations.hierarchy.parentsOf("infra").map { it.label })
    }

    @Test
    fun `old row, parent and page ids open the new places`() {
        val want = mapOf("bare" to "providers", "personal" to "desktop", "apis" to "api_ai", "domains_row" to "domains",
            "infra_bare" to "providers", "infra_services" to "api_ai", "storage" to "storage", "stack" to "providers")
        want.forEach { (old, page) -> assertEquals(old, C3Nav.Target("infra", page), C3Nav.resolve(nav, Declarations.aliases, old)) }
        assertEquals("Object Buckets", infra.pages.first { it.id == "storage" }.label)
    }

    @Test
    fun `the storage pages hold every row of the former page once, and every declared unit has a page`() {
        val rows = FleetModel.storageRows(Declarations.fleet, thisPhone = "x")
        val kinds = listOf("S3 bucket", "Cloud drive", "VM disk", "Device storage")
        assertEquals(rows.size, kinds.sumOf { k -> rows.count { it.kind == k } })
        val units = Declarations.storageDecl.units
        assertEquals("every declared group is a page", StorageDecl.PAGE_GROUP.values.toSet(), units.map { it.group }.toSet())
        assertEquals(units.size, units.map { it.id }.distinct().size)
        assertTrue(units.any { it.group == StorageDecl.PAGE_GROUP[InfraSections.ST_NAS] && it.status == "planned" })
        assertTrue(Declarations.storageDecl.volumes.all { it.container.isNotBlank() && it.target.isNotBlank() })
    }
}
