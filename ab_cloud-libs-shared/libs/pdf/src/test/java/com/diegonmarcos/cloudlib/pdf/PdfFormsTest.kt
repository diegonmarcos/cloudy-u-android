package com.diegonmarcos.cloudlib.pdf

import com.tom_roush.pdfbox.cos.COSDictionary
import com.tom_roush.pdfbox.cos.COSName
import com.tom_roush.pdfbox.cos.COSStream
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle
import com.tom_roush.pdfbox.pdmodel.interactive.annotation.PDAnnotationWidget
import com.tom_roush.pdfbox.pdmodel.interactive.annotation.PDAppearanceDictionary
import com.tom_roush.pdfbox.pdmodel.interactive.form.PDAcroForm
import com.tom_roush.pdfbox.pdmodel.interactive.form.PDCheckBox
import com.tom_roush.pdfbox.pdmodel.interactive.form.PDComboBox
import com.tom_roush.pdfbox.pdmodel.interactive.form.PDField
import com.tom_roush.pdfbox.pdmodel.interactive.form.PDPushButton
import com.tom_roush.pdfbox.pdmodel.interactive.form.PDRadioButton
import com.tom_roush.pdfbox.pdmodel.interactive.form.PDTextField
import java.io.ByteArrayOutputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** #2059 the form screen: field kinds, labels, options and flags read from a PDF, the fill rules, and radio and choice filling. */
class PdfFormsTest {

    private fun ap(vararg states: String): PDAppearanceDictionary {
        val n = COSDictionary()
        states.forEach { n.setItem(COSName.getPDFName(it), COSStream()) }
        val d = COSDictionary()
        d.setItem(COSName.N, n)
        return PDAppearanceDictionary(d)
    }

    private fun widget(page: PDPage, y: Float, vararg states: String): PDAnnotationWidget = PDAnnotationWidget().also { w ->
        w.rectangle = PDRectangle(20f, y, 150f, 20f)
        w.page = page
        if (states.isNotEmpty()) w.appearance = ap(*states)
        page.annotations = page.annotations.also { it.add(w) }
    }

    /** name (required, labelled), notes (multi-line), id (read-only), agree (checkbox), size (radio S/L), colour (combo), go (push). */
    private fun fixture(): ByteArray {
        val doc = PDDocument()
        val page = PDPage(PDRectangle(300f, 600f))
        doc.addPage(page)
        val form = PDAcroForm(doc)
        doc.documentCatalog.acroForm = form
        val fields = ArrayList<PDField>()
        fields += PDTextField(form).apply { partialName = "name"; alternateFieldName = "Your name"; isRequired = true; widgets = listOf(widget(page, 550f)) }
        fields += PDTextField(form).apply { partialName = "notes"; isMultiline = true; widgets = listOf(widget(page, 500f)) }
        fields += PDTextField(form).apply { partialName = "id"; isReadOnly = true; cosObject.setString(COSName.V, "X1"); widgets = listOf(widget(page, 450f)) }
        fields += PDCheckBox(form).apply { partialName = "agree"; widgets = listOf(widget(page, 400f, "Yes", "Off")) }
        fields += PDRadioButton(form).apply { partialName = "size"; widgets = listOf(widget(page, 350f, "S", "Off"), widget(page, 320f, "L", "Off")) }
        fields += PDComboBox(form).apply { partialName = "colour"; setOptions(listOf("Red", "Green", "Blue")); widgets = listOf(widget(page, 280f)) }
        fields += PDPushButton(form).apply { partialName = "go"; widgets = listOf(widget(page, 240f)) }
        form.fields = fields
        return ByteArrayOutputStream().also { doc.save(it); doc.close() }.toByteArray()
    }

    private fun fill(src: ByteArray, values: Map<String, String>): Pair<List<String>, ByteArray> =
        PdfEditSession.open(src).use { s -> s.fillForm(values) to s.save() }

    private fun fields(bytes: ByteArray) = PdfEditSession.open(bytes).use { it.formFields() }.associateBy { it.name }

    @Test fun `every field is read with its kind, label, options and flags`() {
        val all = PdfEditSession.open(fixture()).use { it.formFields() }
        assertEquals(listOf("name", "notes", "id", "agree", "size", "colour", "go"), all.map { it.name })
        assertEquals(
            listOf(PdfFormField.Kind.Text, PdfFormField.Kind.Text, PdfFormField.Kind.Text, PdfFormField.Kind.Checkbox, PdfFormField.Kind.Radio, PdfFormField.Kind.Choice, PdfFormField.Kind.Other),
            all.map { it.kind },
        )
        val f = all.associateBy { it.name }
        assertEquals("Your name", f.getValue("name").title)
        assertTrue(f.getValue("name").required)
        assertEquals("notes", f.getValue("notes").title)
        assertTrue(f.getValue("notes").multiline)
        assertFalse(f.getValue("name").multiline)
        assertTrue(f.getValue("id").readOnly)
        assertEquals("X1", f.getValue("id").value)
        assertEquals(listOf("S", "L"), f.getValue("size").options)
        assertEquals(listOf("Red", "Green", "Blue"), f.getValue("colour").options)
    }

    @Test fun `the screen lists the fillable fields only`() {
        val all = PdfEditSession.open(fixture()).use { it.formFields() }
        assertEquals(listOf("name", "notes", "agree", "size", "colour"), all.filter { PdfForms.editable(it) }.map { it.name })
    }

    @Test fun `a radio group and a combo box are filled and read back`() {
        val (set, out) = fill(fixture(), mapOf("size" to "L", "colour" to "Green", "agree" to PdfForms.checkbox(true)))
        assertEquals(setOf("size", "colour", "agree"), set.toSet())
        val f = fields(out)
        assertEquals("L", f.getValue("size").value)
        assertEquals("Green", f.getValue("colour").value)
        assertEquals("Yes", f.getValue("agree").value)
        PDDocument.load(out).use { d ->
            val radio = d.documentCatalog.getAcroForm(null as com.tom_roush.pdfbox.pdmodel.fixup.PDDocumentFixup?).getField("size") as PDRadioButton  // no fixup: it loads fonts
            assertEquals(listOf("Off", "L"), radio.widgets.map { it.cosObject.getNameAsString(COSName.AS) })
        }
    }

    @Test fun `an unknown radio or choice option sets nothing, and buttons and read-only fields stay as they are`() {
        val (set, out) = fill(fixture(), mapOf("size" to "XL", "colour" to "Purple", "go" to "x"))
        assertEquals(emptyList<String>(), set)
        val f = fields(out)
        assertTrue("an unset radio group reads empty or Off", f.getValue("size").value in setOf("", "Off"))
        assertEquals("", f.getValue("colour").value)
    }

    @Test fun `only changed fillable values are written`() {
        val all = PdfEditSession.open(fixture()).use { it.formFields() }
        val values = all.associate { it.name to it.value }.toMutableMap()
        assertEquals(emptyMap<String, String>(), PdfForms.changes(all, values))
        values["name"] = "Ada"; values["id"] = "changed"; values["go"] = "x"
        assertEquals(mapOf("name" to "Ada"), PdfForms.changes(all, values))
    }

    @Test fun `required fields block until filled, by kind`() {
        val text = PdfFormField("n", PdfFormField.Kind.Text, "", label = "Name", required = true)
        val box = PdfFormField("b", PdfFormField.Kind.Checkbox, "Off", required = true)
        val locked = PdfFormField("r", PdfFormField.Kind.Text, "", required = true, readOnly = true)
        val all = listOf(text, box, locked)
        assertEquals(listOf("Name", "b"), PdfForms.missingRequired(all, emptyMap()))
        assertEquals(listOf("b"), PdfForms.missingRequired(all, mapOf("n" to "Off")))
        assertEquals(listOf("Name"), PdfForms.missingRequired(all, mapOf("n" to "  ", "b" to "Yes")))
        assertEquals(emptyList<String>(), PdfForms.missingRequired(all, mapOf("n" to "Ada", "b" to "Yes")))
    }

    @Test fun `a checkbox writes Yes or Off and reads any on state as on`() {
        assertEquals("Yes", PdfForms.checkbox(true)); assertEquals("Off", PdfForms.checkbox(false))
        assertTrue(PdfForms.isOn("On")); assertFalse(PdfForms.isOn("Off")); assertFalse(PdfForms.isOn(""))
    }
}
