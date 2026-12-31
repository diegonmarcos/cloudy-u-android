package com.diegonmarcos.cloudc3

import com.diegonmarcos.cloudc3.pages.ContainerProjects
import com.diegonmarcos.cloudc3.pages.ProjectsNav
import com.diegonmarcos.superapp.bottomnav.NavDecl
import java.io.File
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Test

/** #2276 Projects > Unix: the five projects in order, the three former ones with every sub entry, the two new ones on their repos. */
class Unix2276Test {
    private fun appDir(): File {
        var dir = File("").absoluteFile
        while (dir.parentFile != null && !File(dir, "build.json").isFile) dir = dir.parentFile
        return dir
    }
    private val ui by lazy { Json.parseToJsonElement(File(appDir(), "build.json").readText()).jsonObject["ui"]!!.jsonObject }
    private val nav by lazy { NavDecl.parse(ui["sections"]!!.toString(), ui["bottom_nav"]!!.jsonArray.joinToString(",") { it.jsonPrimitive.content }, ui["default_section"]!!.jsonPrimitive.content) }
    private val index by lazy { ProjectsNav.index(ui["sections"]!!.jsonArray) }

    @Test
    fun `the Unix row holds the five projects, each with its Docs and its former sub entries`() {
        val unix = nav.section("projects")!!.groups.first { it.id == "prj-unix" }.pages
        assertEquals(listOf("prj-unix-webapps", "prj-unix-superapp", "prj-unix-linux", "prj-unix-cloudy", "prj-unix-cloudme"), unix.map { it.id })
        assertEquals(listOf("🌐 Cloudy-WebApps", "📱 Cloudy-Android", "🐧 Cloudy-Linux", "☁️ Cloudy-C3", "🙋 Cloud Me"), unix.map { it.label })
        val kids = unix.associate { p -> p.id to p.pages.map { it.id } }
        assertEquals(listOf("prj-unix-webapps_docs"), kids["prj-unix-webapps"])
        assertEquals(listOf("prj-unix-linux_docs"), kids["prj-unix-linux"])
        assertEquals(listOf("prj-unix-superapp_docs", "prj-unix-superapp_apks", "prj-unix-superapp_svc_infra-api-cloud-superapp-mcp"), kids["prj-unix-superapp"])
        assertEquals(listOf("prj-unix-cloudy_docs", "svc_network", "svc_agi", "svc_stores", "svc_obsv"), kids["prj-unix-cloudy"])
        assertEquals(listOf("prj-unix-cloudme_docs", "prj-unix-cloudme_apks", "prj-unix-cloudme_svc_infra-api-cloud-me-api"), kids["prj-unix-cloudme"])
    }

    @Test
    fun `the new projects open their repositories`() {
        val cp = ContainerProjects.parse(File(appDir(), "data/container_projects.json").readText(), File(appDir(), "data/repos_declared.json").readText())
        for ((id, repos) in listOf("webapps" to listOf("cloudy-h-webapps-mob", "cloudy-h-webapps-desk"), "linux" to listOf("cloudy-u-linux", "cloud-me-pub-stack"))) {
            val readme = ProjectsNav.obj(index["prj-unix-${id}_readme"], "readme")
            assertEquals("https://github.com/diegonmarcos/" + repos.first(), ProjectsNav.str(readme, "repo"))
            assertEquals(repos.sorted(), cp.repos.filter { r -> r.attached.any { it.project == "pj-unix-$id" } }.map { it.name }.sorted())
        }
    }
}
