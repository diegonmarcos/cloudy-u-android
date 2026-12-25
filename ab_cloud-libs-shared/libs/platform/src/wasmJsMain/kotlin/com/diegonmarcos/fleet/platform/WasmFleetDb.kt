package com.diegonmarcos.fleet.platform

import kotlin.js.JsString
import kotlin.js.Promise
import kotlinx.coroutines.await
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonPrimitive

/** One IndexedDB call, one transaction. Answers a JSON array: [] or [value] for get, [[key, value], ...] for rows. A failure rejects. */
@JsFun("""(name, op, table, arg) => new Promise((res, rej) => {
  const open = indexedDB.open('fleetdb-' + name, 1);
  open.onupgradeneeded = () => open.result.createObjectStore('r');
  open.onerror = () => rej(open.error);
  open.onsuccess = () => {
    const db = open.result;
    const tx = db.transaction('r', (op === 'get' || op === 'rows') ? 'readonly' : 'readwrite');
    const s = tx.objectStore('r');
    const all = IDBKeyRange.bound([table], [table, []]);
    let out = () => [];
    if (op === 'get') { const q = s.get([table, arg]); out = () => q.result === undefined ? [] : [q.result]; }
    if (op === 'rows') { const k = s.getAllKeys(all), v = s.getAll(all); out = () => k.result.map((key, i) => [key[1], v.result[i]]); }
    if (op === 'put') { for (const [key, value] of Object.entries(JSON.parse(arg))) s.put(value, [table, key]); }
    if (op === 'delete') { s.delete([table, arg]); }
    if (op === 'clear') { s.delete(all); }
    tx.oncomplete = () => { db.close(); res(JSON.stringify(out())); };
    tx.onabort = () => { db.close(); rej(tx.error); };
  };
})""")
private external fun jsDb(name: String, op: String, table: String, arg: String): Promise<JsString>

/** #2279 [FleetDb] in the browser: IndexedDB, rows keyed by [table, key]. */
internal class WasmFleetDb(private val name: String) : FleetDb {
    private suspend fun call(op: String, table: String, arg: String = ""): JsonArray =
        Json.parseToJsonElement(jsDb(name, op, table, arg).await<JsString>().toString()).jsonArray

    override suspend fun get(table: String, key: String): String? = call("get", table, key).firstOrNull()?.jsonPrimitive?.content

    override suspend fun rows(table: String, prefix: String): List<Pair<String, String>> =
        call("rows", table).map { it.jsonArray[0].jsonPrimitive.content to it.jsonArray[1].jsonPrimitive.content }
            .filter { it.first.startsWith(prefix) }.sortedBy { it.first }

    override suspend fun put(table: String, rows: Map<String, String>) {
        call("put", table, JsonObject(rows.mapValues { JsonPrimitive(it.value) }).toString())
    }

    override suspend fun delete(table: String, key: String) { call("delete", table, key) }

    override suspend fun clear(table: String) { call("clear", table) }
}
