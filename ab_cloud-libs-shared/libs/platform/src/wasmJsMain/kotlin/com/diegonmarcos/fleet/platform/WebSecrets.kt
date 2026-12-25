package com.diegonmarcos.fleet.platform

import kotlin.js.JsString
import kotlin.js.Promise
import kotlinx.coroutines.await
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/**
 * #2361 the browser's [SecureStore]: values are AES-GCM encrypted by WebCrypto under a non-extractable key and kept in IndexedDB, per web app
 * (/apps/<slug>/). [SecureStore] is synchronous, so the host calls [load] once before AppRoot; writes go to memory at once and are persisted in order.
 * Where IndexedDB or WebCrypto is missing (or [load] was not called) a secret lives for the session only, as before. A value left in sessionStorage is
 * still read. All web apps of one origin can reach the same database and key: this protects a secret at rest, not from a script of that origin.
 */
@JsFun("""(scope) => (async () => {
  try {
    const req = r => new Promise((ok, ko) => { r.onsuccess = () => ok(r.result); r.onerror = () => ko(r.error); });
    const open = indexedDB.open('fleet-secrets', 1);
    open.onupgradeneeded = () => { open.result.createObjectStore('keys'); open.result.createObjectStore('values'); };
    const db = await req(open);
    const tx = (name, mode) => db.transaction(name, mode).objectStore(name);
    let key = await req(tx('keys', 'readonly').get('aes'));
    if (!key) {
      const made = await crypto.subtle.generateKey({ name: 'AES-GCM', length: 256 }, false, ['encrypt', 'decrypt']);
      try { await req(tx('keys', 'readwrite').add(made, 'aes')); } catch (e) {}
      key = await req(tx('keys', 'readonly').get('aes'));
    }
    const names = await req(tx('values', 'readonly').getAllKeys());
    const items = {};
    for (const n of names) {
      if (!n.startsWith(scope)) continue;
      const v = await req(tx('values', 'readonly').get(n));
      try { items[n] = new TextDecoder().decode(await crypto.subtle.decrypt({ name: 'AES-GCM', iv: v.iv }, key, v.data)); } catch (e) {}
    }
    globalThis.__fleetSecrets = { db, key, queue: Promise.resolve() };
    return JSON.stringify({ items });
  } catch (e) { return JSON.stringify({ err: String(e && e.name ? e.name : e) }); }
})()""")
private external fun jsSecretsLoad(scope: String): Promise<JsString>

@JsFun("""(name, value) => { const s = globalThis.__fleetSecrets; s.queue = s.queue.then(async () => {
  const store = () => s.db.transaction('values', 'readwrite').objectStore('values');
  if (value === null) { store().delete(name); return; }
  const iv = crypto.getRandomValues(new Uint8Array(12));
  const data = await crypto.subtle.encrypt({ name: 'AES-GCM', iv }, s.key, new TextEncoder().encode(value));
  await new Promise((ok, ko) => { const r = store().put({ iv, data }, name); r.onsuccess = ok; r.onerror = () => ko(r.error); });
}).catch(e => console.warn('fleet secrets: not persisted', e && e.name)); }""")
private external fun jsSecretsPut(name: String, value: String?)

@JsFun("() => globalThis.__fleetSecrets.queue.then(() => '')")
private external fun jsSecretsFlush(): Promise<JsString>

@JsFun("() => { const m = location.pathname.match(/\\/apps\\/([a-z0-9-]+)\\//); return m ? m[1] + '/' : ''; }")
private external fun jsSecretsScope(): String

@JsFun("(k) => window.sessionStorage.getItem(k)")
private external fun jsSessionGet(k: String): String?

@JsFun("(k, v) => { if (v === null) window.sessionStorage.removeItem(k); else window.sessionStorage.setItem(k, v); }")
private external fun jsSessionPut(k: String, v: String?)

object WebSecrets {
    private val memory = LinkedHashMap<String, String>()
    private var persistent = false

    /** Reads this app's secrets; false (and session-only secrets) when the browser cannot persist them. */
    suspend fun load(): Boolean {
        memory.clear()
        persistent = false
        val answer = Json.parseToJsonElement(jsSecretsLoad(jsSecretsScope()).await<JsString>().toString()).jsonObject
        val items = answer["items"]?.jsonObject ?: return false
        items.forEach { (k, v) -> memory[k] = v.jsonPrimitive.content }
        persistent = true
        return true
    }

    /** Waits until every write so far is in IndexedDB. */
    suspend fun flush() { if (persistent) jsSecretsFlush().await<JsString>() }

    fun store(name: String): SecureStore = object : SecureStore {
        private val scope = jsSecretsScope()
        private fun full(key: String) = "$scope$name/$key"
        override fun getString(key: String): String? = memory[full(key)] ?: jsSessionGet(full(key)) ?: jsSessionGet("$name/$key")
        override fun putString(key: String, value: String) {
            if (persistent) { memory[full(key)] = value; jsSecretsPut(full(key), value) } else jsSessionPut(full(key), value)
        }
        override fun remove(key: String) {
            memory.remove(full(key))
            if (persistent) jsSecretsPut(full(key), null)
            jsSessionPut(full(key), null)
            jsSessionPut("$name/$key", null)
        }
        override fun keys(): Set<String> = memory.keys.filter { it.startsWith("$scope$name/") }.map { it.removePrefix("$scope$name/") }.toSet()
    }
}
