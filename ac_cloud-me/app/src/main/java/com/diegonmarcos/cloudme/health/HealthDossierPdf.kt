package com.diegonmarcos.cloudme.health

import android.content.Context
import android.content.Intent
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import androidx.core.content.FileProvider
import java.io.File

/**
 * The dossier as a PDF. It is WRITTEN with the platform's PdfDocument (no renderer) and OPENED through the manifest by the fleet's one PDF
 * engine, Cloud Drive's reader (one-pdf-engine guard): this app ships no PDF renderer.
 */
private const val AUTHORITY_SUFFIX = ".health.files"

/** Writes [sections] as an A4 PDF to [file]; returns the page count. */
fun HealthDossier.writePdf(file: File, heading: String, sections: List<DossierSection>): Int {
    val w = 595; val h = 842; val margin = 48f
    val title = Paint().apply { textSize = 18f; typeface = Typeface.DEFAULT_BOLD }
    val sub = Paint().apply { textSize = 12f; typeface = Typeface.DEFAULT_BOLD }
    val body = Paint().apply { textSize = 10f }
    val doc = PdfDocument()
    var pageNo = 0
    var page: PdfDocument.Page? = null
    var y = 0f
    fun newPage() {
        page?.let { doc.finishPage(it) }
        pageNo++
        page = doc.startPage(PdfDocument.PageInfo.Builder(w, h, pageNo).create())
        y = margin
    }
    fun line(text: String, p: Paint, step: Float) {
        if (page == null || y + step > h - margin) newPage()
        page!!.canvas.drawText(text, margin, y + step - 3f, p)
        y += step
    }
    newPage()
    line(heading, title, 26f)
    for (s in sections) {
        y += 8f
        line(s.title, sub, 18f)
        for (l in s.lines) for (part in wrap(l, 95)) line(part, body, 14f)
    }
    page?.let { doc.finishPage(it) }
    file.parentFile?.mkdirs()
    file.outputStream().use { doc.writeTo(it) }
    doc.close()
    return pageNo
}

/** Writes the PDF into the app cache and hands it to whichever app answers VIEW application/pdf (Cloud Drive's reader). */
fun HealthDossier.export(ctx: Context, heading: String, sections: List<DossierSection>, fileName: String = "dossier.pdf"): Boolean {
    val file = File(File(ctx.cacheDir, "health"), fileName)
    writePdf(file, heading, sections)
    val uri = FileProvider.getUriForFile(ctx, ctx.packageName + AUTHORITY_SUFFIX, file)
    val view = Intent(Intent.ACTION_VIEW).setDataAndType(uri, "application/pdf").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    return runCatching {
        ctx.startActivity(Intent.createChooser(view, heading).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
    }.isSuccess
}
