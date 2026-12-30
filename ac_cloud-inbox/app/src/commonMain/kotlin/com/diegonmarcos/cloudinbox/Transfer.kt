package com.diegonmarcos.cloudinbox

/** Bytes over HTTP: a GET when [body] is null, else a POST of [body]; the reply's bytes, or null when the server refused or never answered. */
internal expect suspend fun transfer(url: String, token: String, body: ByteArray?, contentType: String): ByteArray?

typealias Transfer = suspend (url: String, token: String, body: ByteArray?, contentType: String) -> ByteArray?
