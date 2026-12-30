package com.diegonmarcos.cloudc3

import com.diegonmarcos.cloudc3.pages.CategoryTree
import com.diegonmarcos.cloudc3.pages.ContainerProjects
import com.diegonmarcos.cloudc3.pages.ContainersModel
import com.diegonmarcos.cloudc3.pages.DeployMapModel
import com.diegonmarcos.cloudc3.pages.DeployMapModel.Metric
import com.diegonmarcos.cloudc3.pages.DeploysModel
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** #2482 the one category tree: parity with the old two levels, and the map drilling every level (mutants: a level skipped, a wrong parent, a lost item). */
class Category2482Test {
    private fun data(name: String) = File(FleetFixtures.moduleDir(), "data/$name").readText()
    private val text = data("category_tree.json")
    private val tree = CategoryTree.parse(text)
    private val catalog = ContainersModel.parse(data("containers_declared.json"))!!

    /** The containers whose tree path does not keep the project and the group they were drawn under. */
    private fun lost(t: CategoryTree): List<String> {
        val decl = Declarations.containerProjects
        return ContainerProjects.full(decl, catalog).entries.filter { it.role != "repo" && decl.projectOf(it)?.repoGroup.orEmpty().isNotBlank() }.filter { e ->
            val p = t.path(e.name, e.category)
            p.size < 3 || p[0] != decl.projectOf(e)!!.label || p[1] != e.group
        }.map { it.name }
    }

    @Test
    fun `every container keeps its old top and second level above its new leaf`() {
        assertEquals(emptyList<String>(), lost(tree))
        assertEquals(listOf("Unix_Cloudy-C3", "Infra Apps", "Network", "Mesh", "VPN"), tree.path("wireguard-mesh", "Net-Mesh"))
        // mutant: a wrong parent loses the second level
        assertNotEquals(emptyList<String>(), lost(CategoryTree.parse(text.replace("\"id\": \"ops\", \"label\": \"Ops\", \"parent\": \"infra\"", "\"id\": \"ops\", \"label\": \"Ops\", \"parent\": \"cloud\""))))
        assertEquals(CategoryTree.current.categoriesUnder("Infra Apps"), tree.categoriesUnder("Infra Apps"))
    }

    private fun item(name: String, path: List<String>, disk: Double) = DeploysModel.Item(
        name, name, DeploysModel.Kind.CONTAINER, "oci-apps", "ALWAYS", path, emptyMap(), emptySet(), com.diegonmarcos.cloudc3.pages.StoresBoard.Tone.OK,
        com.diegonmarcos.cloudc3.pages.StoresBoard.Row(name, "", "", com.diegonmarcos.cloudc3.pages.StoresBoard.Tone.OK, name, ""), name, metrics = mapOf("disk" to disk),
    )

    @Test
    fun `the map drills down every level of the path`() {
        val vpn = tree.path("wireguard-mesh", "Net-Mesh")
        val items = listOf(item("wireguard-mesh", vpn, 3.0), item("hickory-dns", tree.path("hickory-dns", "Net-Mesh"), 1.0))
        val root = DeployMapModel.tree(items, "category", Metric.DISK)
        assertEquals(vpn + "wireguard-mesh", DeployMapModel.walk(root, vpn).drop(1).map { it.name } + "wireguard-mesh")
        assertEquals(1.0, DeployMapModel.walk(root, vpn.dropLast(1)).last().kids.single { it.name == "DNS" }.value, 0.0)
        fun leaves(levels: Int) = DeployMapModel.legend(root, levels)
        // depth control, and nothing skipped: each level of the path is one legend level, with the full path and the share of the shown block
        assertEquals(2, leaves(2).maxOf { it.path.size })
        assertEquals(3, leaves(3).maxOf { it.path.size })
        val all = leaves(DeployMapModel.ALL)
        val deep = all.single { it.name == "wireguard-mesh" }
        assertEquals(vpn + "wireguard-mesh", deep.path)
        assertEquals("75.0%", deep.share)
        for (i in 1..vpn.size) assertNotNull("level $i skipped", all.firstOrNull { it.path == vpn.take(i) })
        // mutants: a level skipped and a lost item are each seen
        assertNull(DeployMapModel.tree(listOf(item("wireguard-mesh", vpn - "Network", 3.0)), "category", Metric.DISK).let { r -> DeployMapModel.legend(r).firstOrNull { it.path == vpn.take(3) } })
        assertNotEquals(root.value, DeployMapModel.tree(items.drop(1), "category", Metric.DISK).value)
    }

    @Test
    fun `external containers and throwaway jobs are placed, a stray is not`() {
        val host = setOf("oci-apps")
        // the declared list may be empty, so the external rule is proven on the real tree plus one entry
        val fixture = text.replace("\"external\": []", "\"external\": [{\"name\": \"board-api\", \"host\": \"oci-apps\", \"node\": \"productivity\"}]")
        assertNotEquals(text, fixture)
        val extended = CategoryTree.parse(fixture)
        assertNotNull(extended.undeclared("board-api", host, "example/board-api:latest"))
        assertNull(extended.undeclared("board-api", setOf("oci-mail"), "example/board-api:latest"))
        assertNull(tree.undeclared("board-api", host, "example/board-api:latest"))
        // #839 paca is removed from the fleet: a container of that name is a stray again
        assertNull(tree.undeclared("paca-api", host, "pacaai/paca-api:latest"))
        assertNotNull(tree.undeclared("elastic_jackson", host, "alpine/git:latest"))
        assertNotNull(tree.undeclared("cloud-builder-ship-1-1-oci-apps", host, "x"))
        assertNull(tree.undeclared("my-service", host, "alpine/git:latest"))
        assertNull(tree.undeclared("elastic_jackson", host, "postgres:16"))
    }
}
