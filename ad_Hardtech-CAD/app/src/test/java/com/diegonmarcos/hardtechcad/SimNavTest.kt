package com.diegonmarcos.hardtechcad

import com.diegonmarcos.superapp.bottomnav.SecondRowMode
import com.diegonmarcos.superapp.cad.ModelManifest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** #2511 the shape of the two-row navigation, the model counts on its tabs and the views of a page. */
class SimNavTest {
    private val app = listOf(File("."), File("app")).first { File(it, "src/main/assets/cad/models.json").isFile }
    private val categories = ModelManifest.parse(File(app, "src/main/assets/cad/models.json").readText()).map { it.category }

    private fun rows(id: String) = Decl.nav.section(id)!!.rowGroups().associate { g -> g.label to g.pages.map { it.id } }

    @Test fun modelsAndSim2RealDrawTheDeclaredRows() {
        assertEquals(SecondRowMode.ManyRows, Decl.nav.section("models")!!.rows)
        assertEquals(SecondRowMode.ManyRows, Decl.nav.section("sim2real")!!.rows)
        assertEquals(mapOf(
            "Models" to listOf("all", "boats", "civil", "mechanics"),
            "Libraries" to listOf("lib-boats", "lib-architecture"),
            "Tools" to listOf("freecad", "autocad", "solidworks", "rhino", "sketchup", "bim", "blender-mcp"),
        ), rows("models"))
        assertEquals(mapOf(
            "Marine" to listOf("sailytics"),
            "Robotics" to listOf("mujoco", "gazebo"),
            "Structures" to listOf("sap2000", "ansys", "freecad-fem"),
            "Fluids" to listOf("openfoam", "ansys-fluids"),
            "Reality" to listOf("measurements", "matlab", "sim-vs-real", "calibration"),
        ), rows("sim2real"))
    }

    @Test fun modelTabsCarryTheCountsOfModelsJson() {
        val s = Pages.counted(Decl.nav.section("models")!!, Decl.stacks, categories)
        val labels = s.rowGroups().first().pages.map { it.label }
        fun n(c: String) = categories.count { it == c }
        assertEquals(listOf("All (${categories.size})", "Boats (${n("boats")})", "Civil Engineering (${n("civil")})", "Mechanics (${n("mechanics")})"), labels)
        assertEquals(categories.size, n("boats") + n("civil") + n("mechanics"))
        assertEquals("Boats", s.pages.first { it.id == "lib-boats" }.label)
    }

    @Test fun thePagesWithViewsDeclareThem() {
        assertEquals(listOf("Table", "3D", "Info"), Pages.tabs(Pages.entries(Decl.stacks, "all")))
        assertEquals(listOf("Sim", "Data", "Info"), Pages.tabs(Pages.entries(Decl.stacks, "sailytics")))
        assertTrue(Pages.resolve(Pages.entries(Decl.stacks, "sailytics").first(), Decl.targets)!!.endsWith("/sailytics"))
    }
}
