package com.diegonmarcos.cloudlib.pdf

import java.io.File
import javax.xml.parsers.DocumentBuilderFactory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * #2059 the reader and editor speak through resources only: values/ and values-es/ hold the same keys with the same
 * placeholders, every R.string the code names exists, no toast or status line is an English literal, and the English
 * defaults of [PdfLabels] are the values/ text of the key [rememberPdfLabels] reads. Runs from the module directory.
 */
class PdfStringsTest {

    private val res = File("src/main/res")
    private val src = File("src/main/java/com/diegonmarcos/cloudlib/pdf")

    private fun strings(dir: String): Map<String, String> {
        val doc = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(File(res, "$dir/strings.xml"))
        val nodes = doc.getElementsByTagName("string")
        return (0 until nodes.length).associate { i ->
            val e = nodes.item(i) as org.w3c.dom.Element
            e.getAttribute("name") to e.textContent
        }
    }

    private fun placeholders(s: String): List<String> = Regex("%(\\d+\\$)?[sd]").findAll(s).map { it.value }.sorted().toList()

    private val en by lazy { strings("values") }
    private val es by lazy { strings("values-es") }

    @Test
    fun spanishHasEveryKeyAndNoOther() {
        assertEquals("keys missing from values-es", emptySet<String>(), en.keys - es.keys)
        assertEquals("keys only in values-es", emptySet<String>(), es.keys - en.keys)
    }

    @Test
    fun spanishKeepsThePlaceholders() {
        val wrong = en.filter { (k, v) -> placeholders(v) != placeholders(es[k].orEmpty()) }.keys
        assertEquals("placeholders differ", emptySet<String>(), wrong)
    }

    @Test
    fun noTranslationIsBlank() {
        assertEquals("blank Spanish", emptySet<String>(), es.filterValues { it.isBlank() }.keys)
    }

    @Test
    fun everyReferencedStringExists() {
        val used = src.listFiles { f -> f.name.endsWith(".kt") }!!.flatMap { f ->
            Regex("R\\.string\\.(\\w+)").findAll(f.readText()).map { it.groupValues[1] }.toList()
        }.toSet()
        assertTrue("libs:pdf code names strings", used.size >= 40)
        assertEquals("R.string names with no values/ entry", emptySet<String>(), used - en.keys)
    }

    @Test
    fun readerMessagesAreNotLiterals() {
        val code = File(src, "PdfReaderActivityBase.kt").readText()
        val literal = Regex("(toast|showStatus)\\(\\s*\"|Toast\\.makeText\\(this,\\s*\"|ReaderDialog\\.Message\\([^)]*\\?:\\s*\"|if \\(done\\) \"[A-Za-z]")
        assertEquals("English literals left in the reader", emptyList<String>(), literal.findAll(code).map { it.value }.toList())
    }

    @Test
    fun labelDefaultsAreTheEnglishResources() {
        val d = PdfLabels()
        val byKey = mapOf(
            "pdf_cannot_open" to d.cannotOpen, "pdf_tool_ink" to d.ink, "pdf_tool_ink_done" to d.inkDone,
            "pdf_tool_note" to d.note, "pdf_tool_text" to d.text, "pdf_tool_delete" to d.delete, "pdf_tool_up" to d.up,
            "pdf_tool_down" to d.down, "pdf_tool_rotate" to d.rotate, "pdf_form" to d.form, "pdf_ok" to d.ok,
            "pdf_cancel" to d.cancel, "pdf_page_of" to d.pageOf, "pdf_no_form" to d.noForm,
        )
        byKey.forEach { (k, v) -> assertEquals(k, en[k], v) }
        val viewer = File(src, "PdfViewer.kt").readText()
        byKey.keys.forEach { k -> assertTrue("rememberPdfLabels reads $k", viewer.contains("stringResource(R.string.$k)")) }
        assertTrue("the viewer's default labels come from resources", viewer.contains("labels: PdfLabels = rememberPdfLabels()"))
    }
}
