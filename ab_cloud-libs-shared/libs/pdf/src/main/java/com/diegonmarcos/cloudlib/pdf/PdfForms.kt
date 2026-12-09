package com.diegonmarcos.cloudlib.pdf

/**
 * #2059 the form screen's rules as plain Kotlin: which fields a person can fill, what a checkbox writes, which required fields are
 * still empty, and the values that actually changed (only those are written back, so an untouched field keeps its appearance).
 */
object PdfForms {
    const val ON = "Yes"
    const val OFF = "Off"

    /** Text, checkbox, radio group and choice fields that are not read-only. Push buttons and signatures are not filled here. */
    fun editable(f: PdfFormField): Boolean =
        !f.readOnly && f.kind in setOf(PdfFormField.Kind.Text, PdfFormField.Kind.Checkbox, PdfFormField.Kind.Radio, PdfFormField.Kind.Choice)

    fun isOn(value: String): Boolean = value.isNotEmpty() && value != OFF

    fun checkbox(on: Boolean): String = if (on) ON else OFF

    /** Names of required, fillable fields whose value is empty (or Off for a button), in form order. */
    fun missingRequired(fields: List<PdfFormField>, values: Map<String, String>): List<String> =
        fields.filter { it.required && editable(it) && !filled(it, values[it.name] ?: it.value) }.map { it.title }

    /** A text or choice is filled when it is not blank; a checkbox or radio group when it is on. */
    fun filled(f: PdfFormField, value: String): Boolean = when (f.kind) {
        PdfFormField.Kind.Checkbox, PdfFormField.Kind.Radio -> isOn(value)
        else -> value.isNotBlank()
    }

    /** The fillable fields whose value differs from what the document holds, in form order. */
    fun changes(fields: List<PdfFormField>, values: Map<String, String>): Map<String, String> =
        fields.filter { editable(it) }.mapNotNull { f -> values[f.name]?.takeIf { it != f.value }?.let { f.name to it } }.toMap()
}
