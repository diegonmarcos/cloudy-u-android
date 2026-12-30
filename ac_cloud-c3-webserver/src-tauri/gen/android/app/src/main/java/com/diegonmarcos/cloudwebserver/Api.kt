package com.diegonmarcos.cloudwebserver

import com.diegonmarcos.cloudwebserver.json.JSONObject
import kotlinx.coroutines.withContext

/**
 * #1682 P1 the Compose UI's one door into the Rust core: the server's own loopback admin API (`http://127.0.0.1:<runtime.port>`),
 * the routes the web shell (server/ui/shell.html) reads, so the native pages and the web page show the same data. GET returns the
 * parsed JSON; POST sends the shell's write header (x-c3-write) and returns the reply or the server's `error`. Every call runs on
 * the IO dispatcher, has short timeouts and never throws: a failure is a [Reply.Err] with the reason to show.
 */
object Api {
    sealed interface Reply {
        data class Ok(val value: Any) : Reply
        data class Err(val reason: String) : Reply
    }

    /** Every admin route the native pages read (test/test-c3-webserver-native.sh holds this list equal to the web shell's). */
    const val POWER = "/__app__/api/power"
    const val ABOUT = "/__app__/api/about"
    const val HEALTH = "/__api__/health"
    const val SERVED = "/__app__/api/served"
    const val SSHD = "/__app__/api/sshd"
    const val SERVING = "/__app__/api/serving"
    const val CONFIG = "/__app__/api/config"
    const val ENGINES = "/__app__/api/engines"
    const val LINKS = "/__app__/api/links"
    const val ROUTES = "/__app__/api/routes"
    const val SUBPAGES = "/__app__/api/subpages"
    const val TOPOLOGY = "/__app__/api/topology"
    /** #1718 the device access dataset, whole: parsed by libs:fleet-data-client DeviceAccess, the model Cloud Store > Access draws too. */
    const val ACCESS = "/__app__/api/access"
    const val ROOTS = "/__app__/api/roots"
    const val ROOTS_LS = "/__app__/api/roots/ls"
    const val ADB_SHELL = "/__app__/api/adb-shell"
    /** #2001 the value of one auth secret, asked only when the owner taps Reveal / Copy (never part of a page JSON). */
    const val AUTH_REVEAL = "/__app__/api/auth/reveal"
    const val CONFIGS_OPEN = "/__app__/api/configs-open"
    const val OPEN = "/__app__/api/open"
    /** #2156 how each service is exposed right now (read from the real listeners) and the mode changer (POST {service, mode, confirm?}). */
    const val EXPOSURE = "/__app__/api/exposure"

    fun base(): String = "http://127.0.0.1:${device.port}"

    fun url(path: String): String = base() + path

    fun enc(s: String): String = s.encodeToByteArray().joinToString("") { b ->
        val c = (b.toInt() and 0xFF).toChar()
        if (c in 'a'..'z' || c in 'A'..'Z' || c in '0'..'9' || c in "*-._") c.toString() else "%" + (b.toInt() and 0xFF).toString(16).uppercase().padStart(2, '0')
    }

    /** `/__app__/root/<id>/<path>`, each segment encoded (the web shell's rootUrl). */
    fun rootPath(id: String, path: String): String =
        "/__app__/root/" + enc(id) + "/" + path.split('/').filter { it.isNotEmpty() }.joinToString("/") { enc(it) }

    suspend fun get(path: String): Reply = withContext(ioDispatcher) { call("GET", path, null) }

    /**
     * #1834 the API health route lives on the DIAGNOSTICS listener (runtime.diag.port, the `diag` row of [SERVING]), not on the admin
     * port [get] talks to: asking the admin port for it always failed, so Home read the API as down while :8003 answered.
     */
    suspend fun getDiag(path: String, serving: JSONObject?): Reply = withContext(ioDispatcher) {
        val port = diagPort(serving) ?: return@withContext Reply.Err("no diag endpoint in $SERVING yet")
        call("GET", path, null, base().substringBeforeLast(':') + ":$port")
    }

    /** The diagnostics listener's port from the [SERVING] answer: its endpoint whose role is `diag`; null until it is known. */
    fun diagPort(serving: JSONObject?): Int? {
        val eps = serving?.optJSONArray("endpoints") ?: return null
        for (i in 0 until eps.length()) {
            val e = eps.optJSONObject(i) ?: continue
            if (e.optString("role") == "diag" && e.optInt("port", 0) > 0) return e.optInt("port")
        }
        return null
    }

    /** Blocking GET for the Performance benchmarks, which run on an IO thread and time THIS thread's CPU; never throws. */
    fun getBlocking(path: String): Reply = call("GET", path, null)

    suspend fun post(path: String, body: JSONObject): Reply = withContext(ioDispatcher) { call("POST", path, body) }

    private fun call(method: String, path: String, body: JSONObject?, origin: String = base()): Reply = apiCall(method, path, body?.toString(), origin)
}

/** A link href as the server wrote it, made absolute against the admin origin (the web shell resolved it against the page). */
fun Api.absolute(href: String): String = resolveUrl(base() + "/", href)
