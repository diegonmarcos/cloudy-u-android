package com.diegonmarcos.cloudc3

import com.diegonmarcos.cloudc3.pages.DeployMapModel
import com.diegonmarcos.cloudc3.pages.DeployMapModel.Metric
import com.diegonmarcos.cloudc3.pages.DeploysModel
import com.diegonmarcos.cloudc3.pages.StoresBoard
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

/** #2483 the Disk map counts an image several containers run from once, and loses no row. */
class DiskShared2483Test {
    private fun item(name: String, image: Double, writable: Double, ref: String, role: String = "runner") = DeploysModel.Item(
        name, name, DeploysModel.Kind.CONTAINER, "vm", "", listOf("P", "G"), mapOf("role" to DeploysModel.Cell(role)), emptySet(), StoresBoard.Tone.OK,
        StoresBoard.Row(name, "", "", StoresBoard.Tone.OK, name, ""), name, metrics = mapOf("disk" to image + writable, "image" to image), imageRef = ref,
    )

    private val items = listOf(item("ship-1", 100.0, 1.0, "vm|runner"), item("ship-2", 100.0, 2.0, "vm|runner"), item("web", 50.0, 3.0, "vm|web", "app"))

    private fun leaves(n: DeployMapModel.Node): List<DeployMapModel.Node> = if (n.kids.isEmpty()) listOf(n) else n.kids.flatMap(::leaves)

    @Test fun sharedImageIsCountedOnce() {
        for (view in listOf("category", "host", "repo")) assertEquals(view, 156.0, DeployMapModel.tree(items, view, Metric.DISK).value, 0.0)
        assertEquals(DeploysModel.bytes(156), DeploysModel.diskTotal(items))
        // mutant: the plain sum of the rows counts the shared image twice
        assertNotEquals(items.sumOf { it.metrics.getValue("disk") }, DeployMapModel.tree(items, "category", Metric.DISK).value, 0.0)
        // mutant: the same image on two hosts is two copies on disk
        val apart = items.map { if (it.key == "ship-2") item("ship-2", 100.0, 2.0, "other|runner") else it }
        assertEquals(256.0, DeployMapModel.tree(apart, "category", Metric.DISK).value, 0.0)
    }

    @Test fun noRowIsLostAndUsersSitUnderTheirImage() {
        val root = DeployMapModel.tree(items, "category", Metric.DISK)
        assertEquals(items.map { it.name }.sorted(), leaves(root).filter { it.role != "image" }.map { it.name }.sorted())
        val shared = DeployMapModel.walk(root, listOf("P", "G", "Image runner (shared by 2)")).last()
        assertEquals(listOf("image layers, counted once", "ship-2", "ship-1"), shared.kids.map { it.name })
        assertEquals(103.0, shared.value, 0.0)
        // mutant: a dropped row changes the total
        assertNotEquals(root.value, DeployMapModel.tree(items.drop(1), "category", Metric.DISK).value, 0.0)
    }

    @Test fun rolesAreRunnerDatabaseApp() {
        assertEquals("runner", DeploysModel.role("myoung34/github-runner:latest", "oci-apps-arm64-data"))
        assertEquals("database", DeploysModel.role("postgres:16", "paca-postgres"))
        assertEquals("app", DeploysModel.role("ghcr.io/x/web:latest", "web"))
    }
}
