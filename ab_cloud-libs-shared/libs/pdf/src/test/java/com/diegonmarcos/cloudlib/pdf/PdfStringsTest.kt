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
            "pdf_tool_highlight" to d.highlight, "pdf_tool_underline" to d.underline, "pdf_tool_strike" to d.strikeOut,
            "pdf_mark_none" to d.markNone, "pdf_mark_failed" to d.markFailed,
            "pdf_form_required" to d.formRequired, "pdf_form_filled" to d.formFilled, "pdf_form_unchanged" to d.formUnchanged,
            "pdf_choose" to d.choose,
            "pdf_merge" to d.merge,
            "pdf_split" to d.split,
            "pdf_split_title" to d.splitTitle,
            "pdf_split_hint" to d.splitHint,
            "pdf_split_one" to d.splitOne,
            "pdf_split_each" to d.splitEach,
            "pdf_split_every" to d.splitEvery,
            "pdf_ranges_bad" to d.rangesBad,
            "pdf_merged" to d.merged,
            "pdf_merge_failed" to d.mergeFailed,
            "pdf_split_saved" to d.splitSaved,
            "pdf_split_failed" to d.splitFailed,
            "pdf_cancelled" to d.cancelled,
            "pdf_unreadable" to d.unreadable,
            "pdf_unwritable" to d.unwritable,
            "pdf_sign" to d.sign,
            "pdf_sign_title" to d.signTitle,
            "pdf_sign_clear" to d.signClear,
            "pdf_sign_place" to d.signPlace,
            "pdf_sign_empty" to d.signEmpty,
            "pdf_signed" to d.signed,
            "pdf_sign_failed" to d.signFailed,
            "pdf_sign_image" to d.signImage,
            "pdf_sign_image_failed" to d.signImageFailed,
            "pdf_digital" to d.digital,
            "pdf_digital_title" to d.digitalTitle,
            "pdf_digital_password" to d.digitalPassword,
            "pdf_digital_note" to d.digitalNote,
            "pdf_digital_done" to d.digitalDone,
            "pdf_digital_failed" to d.digitalFailed,
            "pdf_verify" to d.verify,
            "pdf_verify_title" to d.verifyTitle,
            "pdf_verify_none" to d.verifyNone,
            "pdf_verify_intact" to d.verifyIntact,
            "pdf_verify_broken" to d.verifyBroken,
            "pdf_verify_appended" to d.verifyAppended,
            "pdf_verify_expired" to d.verifyExpired,
            "pdf_verify_self" to d.verifySelf,
            "pdf_verify_unreadable" to d.verifyUnreadable,
            "pdf_verify_signed_at" to d.verifySignedAt,
            "pdf_verify_trusted" to d.verifyTrusted,
            "pdf_verify_not_trusted" to d.verifyNotTrusted,
            "pdf_verify_timestamped" to d.verifyTimestamped,
            "pdf_verify_timestamp_bad" to d.verifyTimestampBad,
            "pdf_digital_visible" to d.digitalVisible,
            "pdf_digital_timestamp" to d.digitalTimestamp,
            "pdf_digital_signed_by" to d.digitalSignedBy,
            "pdf_tool_select" to d.select,
        )
        byKey.forEach { (k, v) -> assertEquals(k, en[k], v) }
        val viewer = File(src, "PdfViewer.kt").readText()
        byKey.keys.forEach { k -> assertTrue("rememberPdfLabels reads $k", viewer.contains("stringResource(R.string.$k)")) }
        assertTrue("the viewer's default labels come from resources", viewer.contains("labels: PdfLabels = rememberPdfLabels()"))
    }
}
