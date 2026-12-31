package com.diegonmarcos.cloudme

import com.diegonmarcos.fleet.platform.FleetClock

@JsFun("(cb) => { const i = document.createElement('input'); i.type = 'file'; i.accept = '.json,application/json,text/plain'; i.onchange = () => { const f = i.files[0]; if (f) f.text().then((t) => cb(t), () => cb(null)); }; i.click(); }")
private external fun jsPick(cb: (String?) -> Unit)

@JsFun("(name, text) => { const a = document.createElement('a'); a.href = URL.createObjectURL(new Blob([text], { type: 'application/json' })); a.download = name; a.click(); URL.revokeObjectURL(a.href); }")
private external fun jsSave(name: String, text: String)

internal actual val webFiles: WebFiles? = WebFiles(::jsPick, ::jsSave)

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
