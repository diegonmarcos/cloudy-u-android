package com.diegonmarcos.superapp.profile

import android.content.Context
import android.util.Base64
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLDecoder
import java.net.URLEncoder
import java.security.MessageDigest
import java.security.SecureRandom
import org.json.JSONArray
import org.json.JSONObject

/**
 * #2498 the fleet Matrix server's OAuth 2.0 sign-in (authorization code with PKCE, a public client registered on the spot), run by
 * Cloud Me from the Matrix row of its Connect page. The redirect lands on Cloud Me's own `<package>:/oauth`. The session waits in
 * memory only and leaves once, over the account door, to an app holding the [GRANT] grant; that app renews and ends it from then on.
 */
object MatrixOAuthSessions {
    const val GRANT = "matrix.oauth"
    /** The door method an app takes the waiting session with, and the answer's key ("" when none waits). */
    const val METHOD_SESSION = "matrix_session"
    const val KEY_JSON = "matrix_session_json"
    private const val LIFETIME_MS = 600_000L
    private const val TIMEOUT_MS = 15_000
    private const val URL_SAFE = Base64.URL_SAFE or Base64.NO_PADDING or Base64.NO_WRAP

    /** One HTTP call: (method, url, content type, body, bearer) -> (status, body). */
    fun interface Http {
        fun call(method: String, url: String, type: String?, body: String?, bearer: String?): Pair<Int, String>
    }

    private class Pending(
        val server: String,
        val redirect: String,
        val client: String,
        val state: String,
        val verifier: String,
        val tokenEndpoint: String,
        val revokeEndpoint: String,
        val deadline: Long,
    )

    private class Ready(val json: String, val user: String, val deadline: Long)

    @Volatile private var pending: Pending? = null
    @Volatile private var ready: Ready? = null
    @Volatile private var last = ""
    @Volatile var clock: () -> Long = { System.currentTimeMillis() }

    var http: Http = Http { method, url, type, body, bearer ->
        val c = URL(url).openConnection() as HttpURLConnection
        c.requestMethod = method
        c.connectTimeout = TIMEOUT_MS
        c.readTimeout = TIMEOUT_MS
        c.instanceFollowRedirects = false
        bearer?.let { c.setRequestProperty("Authorization", "Bearer $it") }
        body?.let { b ->
            c.doOutput = true
            c.setRequestProperty("Content-Type", type)
            c.outputStream.use { it.write(b.encodeToByteArray()) }
        }
        val code = c.responseCode
        code to (if (code < 400) c.inputStream else c.errorStream)?.bufferedReader()?.use { it.readText() }.orEmpty()
    }

    /** The https page that stands for an app: its package's first two labels, reversed (the redirect scheme rule of the server). */
    fun clientUri(pkg: String): String = "https://" + pkg.split('.').take(2).reversed().joinToString(".") + "/"

    private fun random(): String = Base64.encodeToString(ByteArray(32).also { SecureRandom().nextBytes(it) }, URL_SAFE)

    private fun form(pairs: List<Pair<String, String>>) = pairs.joinToString("&") { it.first + "=" + URLEncoder.encode(it.second, "UTF-8") }

    private fun json(reply: Pair<Int, String>, what: String): JSONObject {
        require(reply.first in 200..299) { "$what refused (HTTP ${reply.first})" }
        return JSONObject(reply.second)
    }

    /** Registers the client and answers the page to open in the browser. Blocking. Only Cloud Me signs in. */
    fun start(ctx: Context, server: String): Result<String> {
        if (!SignInOwner.isOwner(ctx)) return Result.failure(IllegalStateException("only Cloud Me signs in"))
        return begin(server, ctx.packageName)
    }

    /** [start] past the owner check; also the seam the tests use. */
    fun begin(server: String, pkg: String): Result<String> = runCatching {
        val base = server.trimEnd('/')
        require(base.startsWith("https://")) { "the server must be https" }
        val meta = json(http.call("GET", "$base/_matrix/client/v1/auth_metadata", null, null, null), "discovery")
        val authorize = meta.getString("authorization_endpoint")
        val tokens = meta.getString("token_endpoint")
        val registerAt = meta.getString("registration_endpoint")
        require(listOf(authorize, tokens, registerAt).all { it.startsWith("https://") }) { "an endpoint of this server is not https" }
        val redirect = "$pkg:/oauth"
        val registration = JSONObject()
            .put("client_name", "Cloud Me")
            .put("client_uri", clientUri(pkg))
            .put("application_type", "native")
            .put("redirect_uris", JSONArray().put(redirect))
            .put("grant_types", JSONArray().put("authorization_code").put("refresh_token"))
            .put("response_types", JSONArray().put("code"))
            .put("token_endpoint_auth_method", "none")
        val client = json(http.call("POST", registerAt, "application/json", registration.toString(), null), "registration").getString("client_id")
        val verifier = random()
        val state = random()
        val device = random().filter { it.isLetterOrDigit() }.take(10).uppercase()
        val challenge = Base64.encodeToString(MessageDigest.getInstance("SHA-256").digest(verifier.encodeToByteArray()), URL_SAFE)
        pending = Pending(base, redirect, client, state, verifier, tokens, meta.optString("revocation_endpoint"), clock() + LIFETIME_MS)
        last = ""
        authorize + "?" + form(
            listOf(
                "response_type" to "code",
                "response_mode" to "query",
                "client_id" to client,
                "redirect_uri" to redirect,
                "scope" to "urn:matrix:client:api:* urn:matrix:client:device:$device",
                "state" to state,
                "code_challenge" to challenge,
                "code_challenge_method" to "S256",
            ),
        )
    }.onFailure { last = "sign-in failed: " + (it.message ?: it.javaClass.simpleName) }

    /** Redeems the redirect once, and only with the state it was given; the session then waits to be taken. Blocking. */
    fun finish(answer: String): Result<String> {
        val p = pending?.takeIf { it.deadline >= clock() } ?: return Result.failure(IllegalStateException("no sign-in is waiting"))
        val values = answer.substringAfter('?', "").substringBefore('#').split('&').filter { '=' in it }
            .associate { it.substringBefore('=') to URLDecoder.decode(it.substringAfter('='), "UTF-8") }
        // An answer with another state is not ours: the sign-in that is waiting stays.
        if (values["state"] != p.state) return Result.failure(IllegalStateException("the sign-in answer is not the one asked for"))
        pending = null
        return runCatching {
            val code = requireNotNull(values["code"]) { "the sign-in was refused: " + values["error"].orEmpty() }
            val body = form(
                listOf(
                    "grant_type" to "authorization_code",
                    "code" to code,
                    "redirect_uri" to p.redirect,
                    "client_id" to p.client,
                    "code_verifier" to p.verifier,
                ),
            )
            val got = json(http.call("POST", p.tokenEndpoint, "application/x-www-form-urlencoded", body, null), "the code exchange")
            val access = got.getString("access_token")
            val user = json(http.call("GET", p.server + "/_matrix/client/v3/account/whoami", null, null, access), "the account check")
                .getString("user_id")
            val session = JSONObject()
                .put("server", p.server)
                .put("user_id", user)
                .put("access_token", access)
                .put("refresh_token", got.optString("refresh_token"))
                .put("client_id", p.client)
                .put("token_endpoint", p.tokenEndpoint)
                .put("revocation_endpoint", p.revokeEndpoint)
            ready = Ready(session.toString(), user, clock() + LIFETIME_MS)
            user
        }.onFailure { last = "sign-in failed: " + (it.message ?: it.javaClass.simpleName) }
    }

    /** The waiting session, once; "" when none waits. */
    @Synchronized
    fun take(): String {
        val r = ready ?: return ""
        ready = null
        if (r.deadline < clock()) return ""
        last = r.user + " was handed to the app that asked"
        return r.json
    }

    /** What the Connect row says: what is waiting or what last happened, never a token. */
    fun line(): String {
        ready?.takeIf { it.deadline >= clock() }?.let { return it.user + " signed in: open Cloud Inbox to take it over" }
        if (pending?.let { it.deadline >= clock() } == true) return "waiting for the browser"
        return last.ifEmpty { "not signed in here: the session goes to Cloud Inbox" }
    }

    fun waiting(): Boolean = ready?.let { it.deadline >= clock() } == true

    /** Test seam. */
    fun reset() {
        pending = null
        ready = null
        last = ""
    }
}
