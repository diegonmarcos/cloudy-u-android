package com.diegonmarcos.cloudc3

import com.diegonmarcos.cloudc3.pages.ContainersModel
import com.diegonmarcos.cloudc3.pages.HealthBoard
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * #2208 parity: what left Stores is still one tap away. The Containers page left Pipeline: every declared container it listed is a row on Obsv > Health > Containers (and its
 * build state is a service-build row on Pipeline > Builds); the Topology page left Releases: its view is Topology > Infra > Release, and both old page ids resolve there.
 */
class Stores2208ParityTest {
    private val dir = FleetFixtures.moduleDir()
    private val vms = FleetFixtures.slice().vms.filter { it.wgIp != null }
    private val entries = ContainersModel.parse(File(dir, "data/containers_declared.json").readText())!!.entries

    @Test fun everyContainerOfTheRemovedPageIsARowOnHealthContainers() {
        val rows = HealthBoard.containerRows(HealthBoard.In(vms, entries, emptyMap(), 1_800_000_000_000L)).map { it.id }.toSet()
        val vmNames = vms.flatMap { listOf(it.alias, it.id) }.toSet()
        val listed = entries.filter { it.role != "repo" && it.host in vmNames }
        assertTrue("the Containers page listed declared containers", listed.isNotEmpty())
        val missing = listed.filter { e -> rows.none { it.endsWith("/${e.name}") } }.map { it.name }
        assertEquals("declared containers with no Health > Containers row", emptyList<String>(), missing)
    }

    @Test fun theRemovedPagesResolveToWhereTheirContentIs() {
        val src = File(dir, "build.json").readText()
        assertTrue(src.contains("\"stores_containers\": \"ops/ops_health_containers\""))
        assertTrue(src.contains("\"stores_release_topology\": \"topology/topo_infra_release\""))
        assertTrue("the release topology view is declared under Topology", src.contains("\"id\": \"topo_infra_release\""))
    }
}
