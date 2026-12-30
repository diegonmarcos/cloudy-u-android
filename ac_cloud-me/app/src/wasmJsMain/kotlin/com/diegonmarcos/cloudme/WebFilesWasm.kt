package com.diegonmarcos.cloudme

@JsFun("(cb) => { const i = document.createElement('input'); i.type = 'file'; i.accept = '.json,application/json,text/plain'; i.onchange = () => { const f = i.files[0]; if (f) f.text().then((t) => cb(t), () => cb(null)); }; i.click(); }")
private external fun jsPick(cb: (String?) -> Unit)

@JsFun("(name, text) => { const a = document.createElement('a'); a.href = URL.createObjectURL(new Blob([text], { type: 'application/json' })); a.download = name; a.click(); URL.revokeObjectURL(a.href); }")
private external fun jsSave(name: String, text: String)

internal actual val webFiles: WebFiles? = WebFiles(::jsPick, ::jsSave)
