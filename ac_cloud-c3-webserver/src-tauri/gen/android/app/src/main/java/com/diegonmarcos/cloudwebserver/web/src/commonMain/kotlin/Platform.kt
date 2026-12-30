package com.diegonmarcos.cloudwebserver

import kotlinx.coroutines.CoroutineDispatcher

// #2490 what the shared pages ask the platform underneath the API client: the phone (androidMain) or the browser (wasmJsMain).

/** One request to the core's admin API. On the phone a loopback HTTP call; in the browser the declared documents, else why there is none. */
expect fun apiCall(method: String, path: String, body: String?, origin: String): Api.Reply

expect val ioDispatcher: CoroutineDispatcher

/** [href] as the server wrote it, made absolute against [base]; [href] itself when it is no URI. */
expect fun resolveUrl(base: String, href: String): String

data class UriParts(val scheme: String?, val userInfo: String?, val host: String?, val port: Int, val path: String?, val query: String?, val fragment: String?)

expect fun parseUri(url: String): UriParts?

/** [parts] written back as a URL; null when they do not make one. */
expect fun buildUri(parts: UriParts): String?

expect fun urlDecode(text: String): String

/** The clock time of [ms] in the device's zone, by a date pattern of yyyy MM dd HH mm ss. */
expect fun formatTime(pattern: String, ms: Long): String

expect fun nowMs(): Long
