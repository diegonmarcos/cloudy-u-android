package com.diegonmarcos.hardtechbiomed

import java.io.File
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test

/** #2463 field parity of the Kotlin Multiplatform port: every declared nav entry and page entry reaches the shared code. */
class KmpParityTest {
    private val ui = JSONObject(File("../build.json").readText()).getJSONObject("ui")

    @Test fun theBakedNavigationIsTheDeclaredOne() {
        val sections = ui.getJSONArray("sections").let { a -> (0 until a.length()).map { a.getJSONObject(it) } }
        assertEquals(sections.map { it.getString("id") to it.optString("label") }, Decl.nav.sections.map { it.id to it.label })
        assertEquals(ui.getJSONArray("bottom_nav").let { a -> (0 until a.length()).map { a.getString(it) } }, Decl.nav.bottomNav)
        assertEquals(ui.getString("default_section"), Decl.nav.defaultSection)
    }

    @Test fun everyFieldOfEveryDeclaredEntryIsDrawn() {
        val stacks = ui.getJSONObject("stacks")
        for (id in stacks.keys()) {
            val declared = stacks.getJSONArray(id).let { a -> (0 until a.length()).map { a.getJSONObject(it) } }
            assertEquals(
                id,
                declared.map {
                    Entry(
                        it.optString("kind", Pages.KIND_ENTRY), it.optString("title"), it.optString("subtitle"), it.optString("site"), it.optString("registry"),
                        it.optString("repo"), it.optString("path"), it.optBoolean("planned", false), it.optString("note"), it.optString("scene"),
                    )
                },
                Pages.entries(Decl.stacks, id),
            )
            for (e in Pages.entries(Decl.stacks, id).filter { it.site.isNotEmpty() || it.registry.isNotEmpty() || it.repo.isNotEmpty() }.filterNot { it.planned }) {
                assertNotNull(e.title, Pages.resolve(e, Decl.targets))
            }
        }
    }
}
