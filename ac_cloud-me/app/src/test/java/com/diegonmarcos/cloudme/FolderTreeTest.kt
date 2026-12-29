package com.diegonmarcos.cloudme

import android.app.Application
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** #1350 RoadMap: a SYNTHETIC vault folder tree (#2475: the real one is private) and the rows the screen draws from it. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class FolderTreeTest {
    private val sections = FolderTree.parse(BuroLlcTestData.text("test/fixtures/vault/repos-roadmap-tree.json"))
    private fun all(f: Folder): List<Folder> = listOf(f) + f.children.flatMap(::all)
    private val folders = sections.flatMap { s -> s.folders.flatMap(::all) }

    @Test fun `Tasks is a bar section whose RoadMaps page draws the vault tree`() {
        val s = JSONObject(BuroLlcTestData.text("build.json")).getJSONObject("ui").getJSONArray("sections")
            .let { a -> (0 until a.length()).map { a.getJSONObject(it) } }.single { it.getString("id") == "tasks" }
        assertEquals("Tasks", s.getString("label"))
        assertEquals("roadmaps", s.getJSONArray("pages").getJSONObject(0).getString("id"))
        val page = JSONArray(BuroLlcTestData.text("data/ui/tasks/roadmaps.json")).getJSONObject(0)
        assertEquals("folder_tree", page.getString("id")); assertEquals("roadmap-tree.json", page.getString("asset"))
    }

    @Test fun `the vault's top separators are section titles, never folders, and own their folders`() {
        assertEquals(listOf("Tray", "Work Flows", "Shelves", "Other"), sections.map { it.title })
        assertTrue(folders.none { Regex("""^\d+___.*___$""").matches(it.name) })
        assertTrue(sections[0].folders.isNotEmpty() && sections[0].folders.all { it.path.startsWith("0.") })
        assertEquals(listOf("1.0_Queues___", "1.1_Plans___"), sections[1].folders.map { it.name })
        val backlogs = sections[1].folders.first().children.map { it.name }
        assertEquals("1.9 sorts before 1.10", listOf("1.9_Area-Green", "1.10_Area-Blue"), backlogs.filter { it.startsWith("1.9_") || it.startsWith("1.10_") })
        assertTrue("a sub-separator stays a nested node", sections[2].folders.any { it.name.endsWith("___") && it.children.isNotEmpty() })
    }

    @Test fun `tooling folders and dot folders are hidden at every depth`() {
        val hidden = setOf("0_docs", "0_hub", "1_workflows", "_dotfiles", "a_docs")
        assertTrue(folders.none { it.name in hidden || it.path.split('/').any { p -> p.startsWith(".") } })
        assertTrue(folders.size > 20)
    }

    @Test fun `rows start collapsed, open one folder, and Expand all opens every container`() {
        val closed = FolderTree.rows(sections, emptySet())
        assertEquals(sections.size + sections.sumOf { it.folders.size }, closed.size)
        val inbox = sections[0].folders.first { it.children.isNotEmpty() }
        assertTrue(inbox.children.isNotEmpty())
        val opened = FolderTree.rows(sections, setOf(inbox.path))
        assertEquals(closed.size + inbox.children.size, opened.size)
        assertTrue(opened.any { it is FolderRow.Item && it.depth == 1 && it.folder == inbox.children.first() })
        val every = FolderTree.rows(sections, FolderTree.containers(sections))
        assertEquals(sections.size + folders.size, every.size)
        assertFalse(FolderTree.parse("""{"_schema":"other"}""").isNotEmpty())
        assertTrue(FolderTree.parse("not json").isEmpty())
    }
}
