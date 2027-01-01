package com.diegonmarcos.cloudme

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import com.diegonmarcos.fleet.platform.AppPlatform
import com.diegonmarcos.fleet.platform.FleetClock
import com.diegonmarcos.superapp.vcard.VCards
import com.diegonmarcos.superapp.wallet.WalletPrefs
import com.diegonmarcos.superapp.wallet.WalletScrollPage
import com.diegonmarcos.superapp.wallet.WalletWebEnv

@JsFun("(cb) => { const i = document.createElement('input'); i.type = 'file'; i.accept = '.json,application/json,text/plain'; i.onchange = () => { const f = i.files[0]; if (f) f.text().then((t) => cb(t), () => cb(null)); }; i.click(); }")
private external fun jsPick(cb: (String?) -> Unit)

@JsFun("(name, text) => { const a = document.createElement('a'); a.href = URL.createObjectURL(new Blob([text], { type: 'application/json' })); a.download = name; a.click(); URL.revokeObjectURL(a.href); }")
private external fun jsSave(name: String, text: String)

internal actual val webFiles: WebFiles? = WebFiles(::jsPick, ::jsSave)

/** #2529 the Wallet's own cards over its public declaration: the browser has no private data to add. */
@Composable
internal actual fun WebWalletScroll(platform: AppPlatform, page: String) {
    val env = remember {
        val store = platform.kv("wallet_store")
        val prefs = object : WalletPrefs {
            override fun getString(key: String) = store.getString(key)
            override fun putString(key: String, value: String) = store.putString(key, value)
            override fun getInt(key: String) = store.getInt(key, 0)
            override fun putInt(key: String, value: Int) = store.putInt(key, value)
            override fun clear() = store.keys().forEach { store.remove(it) }
        }
        WalletWebEnv(prefs, platform.docs.require("wallet.json"), platform.docs.require(VCards.ASSET), openMeApp = {})
    }
    WalletScrollPage(env, page, Modifier.fillMaxSize())
}

@JsFun("""(rows, name) => { const m = rows.split('\n'), c = document.createElement('canvas'), k = 16; c.width = c.height = (m.length + 8) * k;
  const g = c.getContext('2d'); g.fillStyle = '#fff'; g.fillRect(0, 0, c.width, c.height); g.fillStyle = '#000';
  m.forEach((r, y) => { for (let x = 0; x < r.length; x++) if (r[x] === '1') g.fillRect((x + 4) * k, (y + 4) * k, k, k); });
  const a = document.createElement('a'); a.href = c.toDataURL('image/png'); a.download = name; a.click(); }""")
private external fun jsSavePng(rows: String, name: String)

@JsFun("(ms) => -new Date(ms).getTimezoneOffset() * 60000")
private external fun jsOffsetMs(ms: Double): Double

internal actual fun installLocalZone() {
    FleetClock.offsetMs = { jsOffsetMs(it.toDouble()).toLong() }
}

internal actual fun webSavePng(matrix: Array<BooleanArray>, name: String): String? {
    jsSavePng(matrix.joinToString("\n") { row -> row.joinToString("") { if (it) "1" else "0" } }, name)
    return "Downloaded $name"
}
