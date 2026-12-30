package com.diegonmarcos.clouddrive.sync

import com.diegonmarcos.clouddrive.Declarations
import com.diegonmarcos.clouddrive.sync.GitHostsDecl.CloudListDecl
import com.diegonmarcos.clouddrive.sync.GitHostsDecl.GitHostDecl
import java.net.HttpURLConnection
import java.net.URL

/** The APK's GET behind the shared listing walks (commonMain: [GitHubRepos], [CloudRepos], [GitHosts]). All blocking: run on an IO dispatcher. */

/** Every page of the declared list route, up to the declared maximum, with the signed-in token. */
fun GitHubRepos.fetch(api: Declarations.GitApiDecl, token: String): Result<GitHubRepos.Page> {
    if (api.baseUrl.isBlank() || api.reposPath.isBlank()) return Result.failure(IllegalStateException("no repos route declared"))
    if (token.isBlank()) return Result.failure(IllegalStateException("no token: sign in first"))
    return walk(api::reposUrl, api.maxPages, mapOf("Authorization" to "Bearer $token", "Accept" to "application/vnd.github+json")) { url, headers -> get(url, headers) }
}

fun CloudRepos.fetch(base: String, decl: CloudListDecl): Result<GitHubRepos.Page> = fetch(base, decl) { url, headers -> GitHubRepos.get(url, headers) }

fun GitHosts.fetch(decl: GitHostDecl, user: String, token: String): Result<GitHosts.Listing> = fetch(decl, user, token) { url, headers -> GitHubRepos.get(url, headers) }

/** One GET with the given request [headers] (the token rides only there). #1149 internal: the other hosts and the unauthenticated Cloud list use it too. */
internal fun GitHubRepos.get(url: String, headers: Map<String, String>): Result<String> {
    // #1106 never a socket on the UI thread.
    if (com.diegonmarcos.clouddrive.startup.StartupGuard.onMainThread()) return Result.failure(IllegalStateException("not asked from the main thread"))
    var conn: HttpURLConnection? = null
    return try {
        conn = (URL(url).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = CONNECT_TIMEOUT_MS
            readTimeout = READ_TIMEOUT_MS
            headers.forEach { (k, v) -> setRequestProperty(k, v) }
            setRequestProperty("User-Agent", USER_AGENT)
        }
        val code = conn.responseCode
        if (code !in 200..299) {
            // The body can carry the token back in an echoed URL; only the code is reported.
            return Result.failure(IllegalStateException("HTTP $code from the repository listing"))
        }
        Result.success(conn.inputStream.bufferedReader().use { it.readText() })
    } catch (t: Throwable) {
        Result.failure(t)
    } finally {
        conn?.disconnect()
    }
}

private const val CONNECT_TIMEOUT_MS = 8000
private const val READ_TIMEOUT_MS = 20000
private const val USER_AGENT = "Cloud-Drive-GitPage/1"
