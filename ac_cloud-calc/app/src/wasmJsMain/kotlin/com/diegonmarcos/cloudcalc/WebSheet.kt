package com.diegonmarcos.cloudcalc

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import com.diegonmarcos.cloudcalc.sheetui.CLIP_LABEL
import com.diegonmarcos.cloudcalc.sheetui.KvSheetFiles
import com.diegonmarcos.cloudcalc.sheetui.SheetClipboard
import com.diegonmarcos.cloudcalc.sheetui.SheetState
import com.diegonmarcos.cloudcalc.ui.SheetIo
import com.diegonmarcos.cloudcalc.ui.SheetPage
import com.diegonmarcos.fleet.platform.AppPlatform
import com.diegonmarcos.fleet.platform.LocalAppPlatform
import com.diegonmarcos.fleet.platform.PickedFile
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/** The browser's text, or null where the page may not read the clipboard. */
@JsFun("(f) => { if (!navigator.clipboard || !navigator.clipboard.readText) { f(null); return; } navigator.clipboard.readText().then(t => f(t), () => f(null)); }")
private external fun jsReadClipboard(f: (String?) -> Unit)

/** One workbook state for the browser session, as SheetHub is the APK's. */
private var webSheet: SheetState? = null

/** Tools > Sheet in the browser: the APK's page, over workbooks kept in this browser's storage. */
@Composable
fun WebSheet() {
    val platform = LocalAppPlatform.current
    val scope = rememberCoroutineScope()
    val st = remember { webSheet ?: SheetState(KvSheetFiles(platform.kv("sheets"))).also { webSheet = it } }
    SheetPage(st, remember { BrowserSheetClipboard(platform) }, remember { BrowserSheetIo(platform, scope) })
}

/** The browser clipboard carries text only: the raw cells of a copy stay in the page's own state. */
private class BrowserSheetClipboard(private val platform: AppPlatform) : SheetClipboard {
    override fun set(tsv: String, formulas: String) { platform.actions.copy(CLIP_LABEL, tsv) }
    override fun copyText(label: String, text: String) { platform.actions.copy(label, text) }
    override fun read(onResult: (String?, String?) -> Unit) = jsReadClipboard { onResult(it, null) }
}

private class BrowserSheetIo(private val platform: AppPlatform, private val scope: CoroutineScope) : SheetIo {
    @Composable
    override fun rememberImport(onText: (String) -> Unit): () -> Unit =
        { scope.launch { platform.files.pick()?.let { onText(it.bytes.decodeToString()) } } }

    @Composable
    override fun rememberExport(mime: String, text: () -> String): (String) -> Unit =
        { name -> scope.launch { platform.files.export(PickedFile(name, mime, text().encodeToByteArray())) } }
}
