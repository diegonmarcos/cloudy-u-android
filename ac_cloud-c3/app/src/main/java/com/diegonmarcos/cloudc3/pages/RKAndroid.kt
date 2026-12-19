package com.diegonmarcos.cloudc3.pages

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast

/** #2207 stage B: the Android half of [RK] (the clipboard); RoutingKit.kt is shared with the wasm page. */
internal object RKAndroid {
    fun copy(ctx: Context, label: String, text: String) {
        runCatching {
            (ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText(label, text))
            Toast.makeText(ctx, "$label copied", Toast.LENGTH_SHORT).show()
        }
    }
}
