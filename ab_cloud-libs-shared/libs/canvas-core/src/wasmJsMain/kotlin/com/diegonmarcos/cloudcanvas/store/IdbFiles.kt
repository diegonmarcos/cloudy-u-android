@file:OptIn(ExperimentalWasmJsInterop::class)

package com.diegonmarcos.cloudcanvas.store

import com.diegonmarcos.cloudcanvas.json.jsonObjectOf
import com.diegonmarcos.cloudcanvas.json.str
import kotlin.js.Promise
import kotlinx.coroutines.await

/**
 * [CanvasFiles] in the browser's IndexedDB (database [db], one object store "files"). The stores are read synchronously by shared code, so the
 * whole database is loaded once by [open] and every write goes through to it; where IndexedDB is refused the files live for the page only.
 */
class IdbFiles private constructor(private val db: String, private val files: HashMap<String, String>) : CanvasFiles {
    override fun read(name: String): String? = files[name]

    override fun write(name: String, text: String) {
        files[name] = text
        idbPut(db, name, text)
    }

    override fun delete(name: String) {
        files.remove(name)
        idbDelete(db, name)
    }

    companion object {
        suspend fun open(db: String): IdbFiles {
            val all = jsonObjectOf(idbLoad(db).await<JsString>().toString())
            return IdbFiles(db, HashMap(all.keys.associateWith { all.str(it) }))
        }
    }
}

@JsFun("""(db) => new Promise(res => {
  try {
    const o = indexedDB.open(db, 1);
    o.onupgradeneeded = () => o.result.createObjectStore('files');
    o.onerror = () => res('{}');
    o.onsuccess = () => {
      const t = o.result.transaction('files'); const s = t.objectStore('files'); const k = s.getAllKeys(); const v = s.getAll();
      t.oncomplete = () => { const a = {}; k.result.forEach((n, i) => { a[n] = v.result[i]; }); o.result.close(); res(JSON.stringify(a)); };
      t.onerror = () => res('{}');
    };
  } catch (e) { res('{}'); }
})""")
private external fun idbLoad(db: String): Promise<JsString>

@JsFun("""(db, name, text) => { const o = indexedDB.open(db, 1); o.onupgradeneeded = () => o.result.createObjectStore('files');
  o.onsuccess = () => { const t = o.result.transaction('files', 'readwrite'); t.objectStore('files').put(text, name); t.oncomplete = () => o.result.close(); }; }""")
private external fun idbPut(db: String, name: String, text: String)

@JsFun("""(db, name) => { const o = indexedDB.open(db, 1); o.onupgradeneeded = () => o.result.createObjectStore('files');
  o.onsuccess = () => { const t = o.result.transaction('files', 'readwrite'); t.objectStore('files').delete(name); t.oncomplete = () => o.result.close(); }; }""")
private external fun idbDelete(db: String, name: String)
