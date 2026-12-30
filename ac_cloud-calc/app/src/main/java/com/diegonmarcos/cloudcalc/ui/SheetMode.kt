package com.diegonmarcos.cloudcalc.ui

import android.content.Context
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import com.diegonmarcos.cloudcalc.Declarations
import com.diegonmarcos.cloudcalc.sheetui.AndroidSheetClipboard
import com.diegonmarcos.cloudcalc.sheetui.SheetHub

/** Tools > Sheet on the phone: the shared [SheetPage] over the app's files, the system clipboard and the system file pickers. */
@Composable
fun SheetMode(@Suppress("UNUSED_PARAMETER") mode: Declarations.Mode) {
    val ctx = LocalContext.current
    val st = remember { SheetHub.get(ctx) }
    SheetPage(st, remember(ctx) { AndroidSheetClipboard(ctx) }, remember(ctx) { DocumentSheetIo(ctx) })
}

private class DocumentSheetIo(private val ctx: Context) : SheetIo {
    @Composable
    override fun rememberImport(onText: (String) -> Unit): () -> Unit {
        val launcher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            if (uri != null) runCatching { ctx.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() } }.getOrNull()?.let(onText)
        }
        return { launcher.launch(arrayOf("*/*")) }
    }

    @Composable
    override fun rememberExport(mime: String, text: () -> String): (String) -> Unit {
        val launcher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument(mime)) { uri ->
            if (uri != null) runCatching { ctx.contentResolver.openOutputStream(uri)?.bufferedWriter()?.use { it.write(text()) } }
        }
        return { name -> launcher.launch(name) }
    }
}
