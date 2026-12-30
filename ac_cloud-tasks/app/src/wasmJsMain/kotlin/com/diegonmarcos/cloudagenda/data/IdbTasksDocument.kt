@file:OptIn(ExperimentalWasmJsInterop::class)

package com.diegonmarcos.cloudagenda.data

import kotlin.js.Promise
import kotlinx.coroutines.await

/**
 * [TasksDocument] in the browser's IndexedDB (database [db], one object store "documents"). The shared store reads synchronously, so the
 * document is loaded once by [open] and every write goes through. [durable] is false where IndexedDB was refused or could not be read:
 * the tasks then live for the page only, and nothing is written over a document that was not read.
 */
class IdbTasksDocument private constructor(private val db: String, private var text: String?, val durable: Boolean) : TasksDocument {
    override fun read(): String? = text

    override fun write(text: String) {
        this.text = text
        if (durable) idbPut(db, text)
    }

    companion object {
        /** The answer of the load is the document after one marker character: "+" read (empty = none yet), "-" could not read. */
        suspend fun open(db: String = "cloud-tasks"): IdbTasksDocument {
            val answer = idbLoad(db).await<JsString>().toString()
            return IdbTasksDocument(db, answer.drop(1).takeIf { it.isNotEmpty() }, answer.startsWith("+"))
        }
    }
}

@JsFun("""(db) => new Promise(res => {
  try {
    const o = indexedDB.open(db, 1);
    o.onupgradeneeded = () => o.result.createObjectStore('documents');
    o.onerror = o.onblocked = () => res('-');
    o.onsuccess = () => {
      const t = o.result.transaction('documents'); const v = t.objectStore('documents').get('tasks');
      t.oncomplete = () => { o.result.close(); res('+' + (v.result === undefined ? '' : v.result)); };
      t.onerror = t.onabort = () => { o.result.close(); res('-'); };
    };
  } catch (e) { res('-'); }
})""")
private external fun idbLoad(db: String): Promise<JsString>

@JsFun("""(db, text) => { const o = indexedDB.open(db, 1); o.onupgradeneeded = () => o.result.createObjectStore('documents');
  o.onsuccess = () => { const t = o.result.transaction('documents', 'readwrite'); t.objectStore('documents').put(text, 'tasks'); t.oncomplete = t.onabort = () => o.result.close(); }; }""")
private external fun idbPut(db: String, text: String)
