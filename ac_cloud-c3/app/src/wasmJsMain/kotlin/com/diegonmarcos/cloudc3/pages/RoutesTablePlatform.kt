package com.diegonmarcos.cloudc3.pages

import androidx.compose.runtime.Composable

@JsFun("(text) => { if (navigator.clipboard) navigator.clipboard.writeText(text); }")
private external fun writeClipboard(text: String)

@JsFun("(name, mime, text) => { const a = document.createElement('a'); a.href = URL.createObjectURL(new Blob([text], { type: mime })); a.download = name; a.click(); URL.revokeObjectURL(a.href); }")
internal external fun download(name: String, mime: String, text: String)

/** The browser [RoutesTableIo]: the clipboard, a download for CSV and for a shared text. */
@Composable
actual fun platformRoutesTableIo(): RoutesTableIo = object : RoutesTableIo {
    override fun copy(text: String, toast: String) = writeClipboard(text)
    override fun share(text: String, mime: String) = download("containers.md", mime, text)
    override fun saveCsv(name: String, csv: String) = download(name, "text/csv", csv)
    /** The browser has no system Back inside the page: the page's own back arrow leaves it. */
    @Composable
    override fun Back(onBack: () -> Unit) {}
}
