package app.sterna.ui.message

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * #2195 the reader overflow's Export section: directly below Text tools, holding what More held (Export..., Save as .eml,
 * Print) plus one Save and one Share row per export format and the two copy rows. Parity: nothing the menu offered is gone.
 */
class ExportMenuSection2195Test {
    private fun source(name: String): String {
        var dir: File? = File(System.getProperty("user.dir")).absoluteFile
        val rels = listOf("app/src/main/kotlin/app/sterna/ui/message/$name", "src/main/kotlin/app/sterna/ui/message/$name")
        while (dir != null) {
            for (r in rels) File(dir, r).takeIf { it.isFile }?.let { return it.readText() }
            dir = dir.parentFile
        }
        error("$name not found")
    }

    private val menu get() = source("MessageScreen.kt")

    @Test fun `the sections keep their order with Export directly below Text tools`() {
        val order = listOf("reply", "triage", "text_tools", "export", "sender", "more")
        val at = order.map { menu.indexOf("MenuSectionTitle(R.string.menu_section_$it)") }
        assertTrue("every section is drawn: $at", at.all { it >= 0 })
        assertEquals("sections are in order", at.sorted(), at)
    }

    @Test fun `every export path is still in the menu, now inside the Export section`() {
        val export = menu.indexOf("MenuSectionTitle(R.string.menu_section_export)")
        val sender = menu.indexOf("MenuSectionTitle(R.string.menu_section_sender)")
        val more = menu.indexOf("MenuSectionTitle(R.string.menu_section_more)")
        for (needle in listOf(
            "ExportMenuItem {",
            "R.string.message_export_eml",
            "exportLauncher.launch(exportName)",
            "R.string.message_print",
            "viewModel.print()",
            "exportMenuSaveTag(f)",
            "exportMenuShareTag(f)",
            "EXPORT_COPY_MARKDOWN_TAG",
            "EXPORT_COPY_HTML_TAG",
        )) {
            val i = menu.indexOf(needle)
            assertTrue("$needle is in the menu", i >= 0)
            assertTrue("$needle is inside Export (not More)", i in export until sender)
        }
        val moreBody = menu.substring(more, menu.indexOf("// The label surface", more))
        for (gone in listOf("ExportMenuItem", "message_export_eml", "message_print")) {
            assertTrue("More no longer holds $gone", gone !in moreBody)
        }
        assertTrue("View headers stays in More", "message_view_headers" in moreBody)
    }

    @Test fun `one Save and one Share row per export format`() {
        val formats = EXPORT_FORMATS.map { it.name }
        assertEquals(6, formats.size)
        assertEquals(formats.size, formats.map { exportMenuSaveTag(app.sterna.export.ExportFormat.valueOf(it)) }.toSet().size)
        assertTrue("rows are generated from EXPORT_FORMATS", "EXPORT_FORMATS.forEach { f ->" in menu)
    }

    @Test fun `copy rows use the text builders and the clipboard`() {
        assertTrue("copyExportText(app.sterna.export.ExportFormat.MARKDOWN" in menu)
        assertTrue("copyExportText(app.sterna.export.ExportFormat.HTML" in menu)
        assertTrue("clipboard.setText(AnnotatedString(it))" in menu)
        val exporter = source("MessageExporter.kt")
        assertTrue("buildMarkdown(exportMsg, labels)" in exporter)
        assertTrue("buildSelfContainedHtml(exportMsg, labels, selfContained.inlineImages)" in exporter)
    }
}
