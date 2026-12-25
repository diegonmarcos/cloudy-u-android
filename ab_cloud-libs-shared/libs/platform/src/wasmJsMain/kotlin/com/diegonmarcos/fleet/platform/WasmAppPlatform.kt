@file:OptIn(ExperimentalEncodingApi::class)

package com.diegonmarcos.fleet.platform

import kotlinx.coroutines.await
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.io.encoding.Base64
import kotlin.io.encoding.ExperimentalEncodingApi
import kotlin.js.JsString
import kotlin.js.Promise

// ── the browser APIs, one JS function each; every one answers a JSON string so no JS object crosses into Kotlin ──

/** #2359 the web app's own slug (/…/apps/<slug>/…), empty elsewhere: every web app shares one origin, so its stores carry this prefix. */
@JsFun("() => { const m = location.pathname.match(/\\/apps\\/([a-z0-9-]+)\\//); return m ? m[1] : ''; }")
private external fun jsAppSlug(): String

@JsFun("""(req) => { const r = JSON.parse(req); const h = Object.assign({}, r.headers || {}); if (r.bearer) h['Authorization'] = 'Bearer ' + r.bearer; if (r.accept) h['Accept'] = r.accept; if (r.contentType) h['Content-Type'] = r.contentType;
  return fetch(r.url, { method: r.method, headers: h, body: r.body == null ? undefined : r.body, credentials: r.anonymous ? 'omit' : 'include' })
    .then(x => x.text().then(t => { const hs = {}; x.headers.forEach((v, k) => { hs[k] = v; }); return JSON.stringify({ code: x.status, body: t, headers: hs }); }))
    .catch(e => JSON.stringify({ code: -1, body: String(e && e.name ? e.name : e), headers: {} })); }""")
private external fun jsFetch(req: String): Promise<JsString>

@JsFun("(session, k) => { const s = session ? window.sessionStorage : window.localStorage; const v = s.getItem(k); return v === null ? null : v; }")
private external fun jsStoreGet(session: Boolean, k: String): String?

@JsFun("(session, k, v) => { (session ? window.sessionStorage : window.localStorage).setItem(k, v); }")
private external fun jsStorePut(session: Boolean, k: String, v: String)

@JsFun("(session, k) => { (session ? window.sessionStorage : window.localStorage).removeItem(k); }")
private external fun jsStoreRemove(session: Boolean, k: String)

@JsFun("(session) => { const s = session ? window.sessionStorage : window.localStorage; const a = []; for (let i = 0; i < s.length; i++) a.push(s.key(i)); return JSON.stringify(a); }")
private external fun jsStoreKeys(session: Boolean): String

@JsFun("""(op, path, b64) => (async () => {
  if (!navigator.storage || !navigator.storage.getDirectory) return JSON.stringify({ err: 'this browser has no private file system' });
  const parts = path.split('/').filter(p => p.length);
  let dir = await navigator.storage.getDirectory();
  const leaf = op === 'list' ? null : parts.pop();
  try { for (const p of parts) dir = await dir.getDirectoryHandle(p, { create: op === 'write' }); } catch (e) { return JSON.stringify(op === 'list' ? { items: [] } : { none: true }); }
  if (op === 'list') { const items = []; for await (const [n, h] of dir.entries()) { const f = h.kind === 'file' ? await h.getFile() : null; items.push({ name: n, dir: h.kind === 'directory', size: f ? f.size : 0 }); } return JSON.stringify({ items }); }
  if (op === 'read') { try { const f = await (await dir.getFileHandle(leaf)).getFile(); const u = new Uint8Array(await f.arrayBuffer()); let s = ''; for (let i = 0; i < u.length; i++) s += String.fromCharCode(u[i]); return JSON.stringify({ b64: btoa(s) }); } catch (e) { return JSON.stringify({ none: true }); } }
  if (op === 'write') { const w = await (await dir.getFileHandle(leaf, { create: true })).createWritable(); const s = atob(b64); const u = new Uint8Array(s.length); for (let i = 0; i < s.length; i++) u[i] = s.charCodeAt(i); await w.write(u); await w.close(); return JSON.stringify({ ok: true }); }
  if (op === 'delete') { try { await dir.removeEntry(leaf, { recursive: true }); return JSON.stringify({ ok: true }); } catch (e) { return JSON.stringify({ ok: false }); } }
  return JSON.stringify({ err: 'unknown op ' + op });
})()""")
private external fun jsOpfs(op: String, path: String, b64: String): Promise<JsString>

@JsFun("""(accept) => new Promise(res => { const i = document.createElement('input'); i.type = 'file'; if (accept) i.accept = accept;
  i.onchange = () => { const f = i.files && i.files[0]; if (!f) { res(JSON.stringify({ none: true })); return; }
    f.arrayBuffer().then(b => { const u = new Uint8Array(b); let s = ''; for (let k = 0; k < u.length; k++) s += String.fromCharCode(u[k]); res(JSON.stringify({ name: f.name, mime: f.type || 'application/octet-stream', b64: btoa(s) })); }); };
  i.oncancel = () => res(JSON.stringify({ none: true })); i.click(); })""")
private external fun jsPick(accept: String): Promise<JsString>

@JsFun("""(name, mime, b64) => { const s = atob(b64); const u = new Uint8Array(s.length); for (let i = 0; i < s.length; i++) u[i] = s.charCodeAt(i);
  const url = URL.createObjectURL(new Blob([u], { type: mime })); const a = document.createElement('a'); a.href = url; a.download = name; document.body.appendChild(a); a.click(); a.remove(); setTimeout(() => URL.revokeObjectURL(url), 10000); return true; }""")
private external fun jsDownload(name: String, mime: String, b64: String): Boolean

@JsFun("(url) => { const w = window.open(url, '_blank', 'noopener'); return w !== null; }")
private external fun jsOpen(url: String): Boolean

@JsFun("(text, title) => { if (navigator.share) { navigator.share(title ? { title: title, text: text } : { text: text }).catch(() => {}); return 'share'; } if (navigator.clipboard) { navigator.clipboard.writeText(text).catch(() => {}); return 'copied'; } return ''; }")
private external fun jsShare(text: String, title: String): String

@JsFun("(text) => { if (!navigator.clipboard) return false; navigator.clipboard.writeText(text).catch(() => {}); return true; }")
private external fun jsCopy(text: String): Boolean

@JsFun("""() => new Promise(res => { if (!navigator.geolocation) { res(JSON.stringify({ err: 'this browser has no geolocation' })); return; }
  navigator.geolocation.getCurrentPosition(p => res(JSON.stringify({ lat: p.coords.latitude, lon: p.coords.longitude, acc: p.coords.accuracy, at: p.timestamp })),
    e => res(JSON.stringify({ err: e.code === 1 ? 'Missing permission Location' : (e.message || 'no location fix') })), { enableHighAccuracy: true, timeout: 15000 }); })""")
private external fun jsGeo(): Promise<JsString>

@JsFun("""(front) => (async () => {
  if (!navigator.mediaDevices || !navigator.mediaDevices.getUserMedia) return JSON.stringify({ err: 'this browser has no camera access' });
  let s; try { s = await navigator.mediaDevices.getUserMedia({ video: { facingMode: front ? 'user' : 'environment' } }); } catch (e) { return JSON.stringify({ err: e && e.name === 'NotAllowedError' ? 'Missing permission Camera' : 'no camera' }); }
  const v = document.createElement('video'); v.srcObject = s; v.muted = true; v.playsInline = true; await v.play();
  await new Promise(r => setTimeout(r, 300));
  const c = document.createElement('canvas'); c.width = v.videoWidth; c.height = v.videoHeight; c.getContext('2d').drawImage(v, 0, 0);
  s.getTracks().forEach(t => t.stop());
  const url = c.toDataURL('image/jpeg', 0.9); return JSON.stringify({ b64: url.substring(url.indexOf(',') + 1), w: c.width, h: c.height });
})()""")
private external fun jsStill(front: Boolean): Promise<JsString>

@JsFun("""(reason) => (async () => {
  if (!window.PublicKeyCredential || !(await PublicKeyCredential.isUserVerifyingPlatformAuthenticatorAvailable())) return JSON.stringify({ err: 'this browser has no platform authenticator' });
  const rnd = n => crypto.getRandomValues(new Uint8Array(n));
  try { await navigator.credentials.create({ publicKey: { challenge: rnd(32), rp: { name: location.hostname }, user: { id: rnd(16), name: reason, displayName: reason },
          pubKeyCredParams: [{ type: 'public-key', alg: -7 }, { type: 'public-key', alg: -257 }], authenticatorSelection: { authenticatorAttachment: 'platform', userVerification: 'required', residentKey: 'discouraged' }, timeout: 60000 } });
        return JSON.stringify({ ok: true }); } catch (e) { return JSON.stringify(e && e.name === 'NotAllowedError' ? { ok: false } : { err: String(e && e.name ? e.name : e) }); }
})()""")
private external fun jsVerify(reason: String): Promise<JsString>

@JsFun("""(title, text) => (async () => {
  if (!('Notification' in window)) return 'this browser has no notifications';
  let p = Notification.permission; if (p === 'default') p = await Notification.requestPermission();
  if (p !== 'granted') return 'Missing permission Notifications';
  new Notification(title, { body: text }); return '';
})()""")
private external fun jsNotify(title: String, text: String): Promise<JsString>

private suspend fun call(p: Promise<JsString>): JsonObject = Json.parseToJsonElement(p.await<JsString>().toString()).jsonObject

private fun JsonObject.str(k: String): String? = (this[k] as? JsonPrimitive)?.takeIf { it.isString }?.content

/**
 * #2216 S4 the browser implementation of every seam of [AppPlatform], built by the generated web host: `WasmAppPlatform(docs)`. Same contracts as
 * AndroidAppPlatform: requests go through fetch with the session (credentials: include), stores are localStorage (secrets: sessionStorage only), files are
 * the origin private file system, actions are a tab, the Web Share API and the clipboard, another fleet app opens at its WebApps URL ([webAppsBase]).
 */
class WasmAppPlatform(
    override val docs: AppDocs,
    private val webAppsBase: String = "https://diegonmarcos.github.io/cloudy-h-webapps-mob/",
) : AppPlatform {
    override val target = PlatformTarget.BROWSER

    override val http: FleetHttpEngine = object : FleetHttpEngine {
        override suspend fun send(request: FleetRequest): FleetReply {
            val req = JsonObject(buildMap {
                put("url", JsonPrimitive(request.url)); put("method", JsonPrimitive(request.method))
                request.bearer?.let { put("bearer", JsonPrimitive(it)) }; request.accept?.let { put("accept", JsonPrimitive(it)) }
                request.body?.let { put("body", JsonPrimitive(it)) }; request.contentType?.let { put("contentType", JsonPrimitive(it)) }
                put("headers", JsonObject(request.headers.mapValues { JsonPrimitive(it.value) }))
                if (request.anonymous) put("anonymous", JsonPrimitive(true))
            })
            val j = call(jsFetch(req.toString()))
            val hs = (j["headers"] as? JsonObject).orEmpty().mapValues { it.value.jsonPrimitive.content }
            return FleetReply(j.getValue("code").jsonPrimitive.content.toInt(), j.getValue("body").jsonPrimitive.content, hs)
        }
    }

    private class Storage(private val name: String, private val session: Boolean) : SecureStore {
        // #2359 keys live under '<app>/'; a value saved before the prefix is still read, and removed with it
        private val prefix = jsAppSlug().let { if (it.isEmpty()) "" else "$it/" }
        private fun k(key: String) = "$prefix$name/$key"
        private fun old(key: String) = "$name/$key"
        override fun getString(key: String): String? = jsStoreGet(session, k(key)) ?: jsStoreGet(session, old(key))
        override fun putString(key: String, value: String) = jsStorePut(session, k(key), value)
        override fun remove(key: String) { jsStoreRemove(session, k(key)); jsStoreRemove(session, old(key)) }
        override fun keys(): Set<String> = Json.parseToJsonElement(jsStoreKeys(session)).jsonArray.map { it.jsonPrimitive.content }
            .mapNotNull { stored -> stored.removePrefix(prefix).takeIf { it.startsWith("$name/") }?.removePrefix("$name/") }.toSet()
    }

    override fun kv(name: String): KvStore = Storage(name, session = false)

    /** Secrets live for the browser session only: a public page never persists a credential. */
    override fun secure(name: String): SecureStore = Storage("$name.secure", session = true)

    override fun db(name: String): FleetDb = WasmFleetDb(name)

    override val files: FleetFiles = object : FleetFiles {
        // #2359 files live under '<app>/' in the origin's private file system; ones written before the prefix stay readable
        private val prefix = jsAppSlug().let { if (it.isEmpty()) "" else "$it/" }

        private suspend fun readAt(path: String): ByteArray? {
            val j = call(jsOpfs("read", path, ""))
            j.str("err")?.let { error(it) }
            return j.str("b64")?.let { Base64.decode(it) }
        }
        override suspend fun read(path: String): ByteArray? =
            readAt(prefix + FleetPaths.safe(path)) ?: if (prefix.isEmpty()) null else readAt(FleetPaths.safe(path))
        override suspend fun write(path: String, bytes: ByteArray) {
            call(jsOpfs("write", prefix + FleetPaths.safe(path), Base64.encode(bytes))).str("err")?.let { error(it) }
        }
        private suspend fun deleteAt(path: String): Boolean = (call(jsOpfs("delete", path, ""))["ok"] as? JsonPrimitive)?.booleanOrNull == true
        override suspend fun delete(path: String): Boolean {
            val own = deleteAt(prefix + FleetPaths.safe(path))
            val legacy = prefix.isNotEmpty() && deleteAt(FleetPaths.safe(path))
            return own || legacy
        }
        override suspend fun list(dir: String): List<FleetFile> {
            val base = FleetPaths.safe(dir)
            val own = listAt(prefix + base, base)
            // the legacy root is shared by every app: only names inside an asked-for folder are listed from it
            val legacy = if (prefix.isEmpty() || base.isEmpty()) emptyList() else listAt(base, base)
            return (own + legacy.filter { l -> own.none { it.path == l.path } }).sortedBy { it.path }
        }
        private suspend fun listAt(at: String, base: String): List<FleetFile> {
            val j = call(jsOpfs("list", at.trimEnd('/'), ""))
            j.str("err")?.let { error(it) }
            return (j["items"] as? JsonArray).orEmpty().map { it.jsonObject }.map { o ->
                val n = o.getValue("name").jsonPrimitive.content
                FleetFile(if (base.isEmpty()) n else "$base/$n", o["size"]?.jsonPrimitive?.content?.toLongOrNull() ?: 0, o["dir"]?.jsonPrimitive?.booleanOrNull == true)
            }
        }
        override suspend fun pick(mimes: List<String>): PickedFile? {
            val j = call(jsPick(mimes.joinToString(",")))
            if (j.containsKey("none")) return null
            return PickedFile(j.str("name").orEmpty(), j.str("mime") ?: "application/octet-stream", Base64.decode(j.str("b64").orEmpty()))
        }
        override suspend fun export(file: PickedFile): Boolean = jsDownload(file.name, file.mime, Base64.encode(file.bytes))
    }

    override val actions: PlatformActions = object : PlatformActions {
        override fun openUrl(url: String): ActionResult = if (jsOpen(url)) ActionResult.Done else ActionResult.Unavailable("the browser blocked the new tab")
        override fun share(text: String, title: String?): ActionResult =
            if (jsShare(text, title.orEmpty()).isNotEmpty()) ActionResult.Done else ActionResult.Unavailable("this browser can neither share nor copy")
        override fun copy(label: String, text: String): ActionResult = if (jsCopy(text)) ActionResult.Done else ActionResult.Unavailable("this browser has no clipboard access")
        override fun openFleetApp(app: String, route: String?): ActionResult = openUrl(webAppsBase.trimEnd('/') + "/" + app + "/" + (route?.let { "#$it" } ?: ""))
    }

    override val media: MediaCapture = object : MediaCapture {
        override suspend fun still(front: Boolean): Availability<Capture> {
            val j = call(jsStill(front))
            j.str("err")?.let { return Availability.Unavailable(it) }
            return Availability.Available(Capture(Base64.decode(j.str("b64").orEmpty()), j["w"]?.jsonPrimitive?.intOrNull ?: 0, j["h"]?.jsonPrimitive?.intOrNull ?: 0))
        }
    }

    override val geo: Geo = object : Geo {
        override suspend fun current(): Availability<GeoFix> {
            val j = call(jsGeo())
            j.str("err")?.let { return Availability.Unavailable(it) }
            fun d(k: String) = j[k]?.jsonPrimitive?.doubleOrNull ?: 0.0
            return Availability.Available(GeoFix(d("lat"), d("lon"), d("acc"), d("at").toLong()))
        }
    }

    override val biometric: Biometric = object : Biometric {
        override suspend fun verify(reason: String): Availability<Boolean> {
            val j = call(jsVerify(reason))
            j.str("err")?.let { return Availability.Unavailable(it) }
            return Availability.Available(j["ok"]?.jsonPrimitive?.booleanOrNull == true)
        }
    }

    override val notifications: Notifications = object : Notifications {
        override suspend fun show(id: Int, title: String, text: String): Availability<Unit> {
            val why = jsNotify(title, text).await<JsString>().toString()
            return if (why.isEmpty()) Availability.Available(Unit) else Availability.Unavailable(why)
        }
    }
}
