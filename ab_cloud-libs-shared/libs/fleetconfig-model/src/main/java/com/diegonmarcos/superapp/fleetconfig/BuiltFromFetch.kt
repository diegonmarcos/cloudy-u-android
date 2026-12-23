package com.diegonmarcos.superapp.fleetconfig

/** #2216 the APK's transport of BuiltFrom (src/commonMain, the one reader): GET BuiltFrom.sidecarUrl, read line 2 (commit) and line 3 (compile seconds). Null on any failure. */
fun BuiltFrom.fetchReleaseSidecar(assetUrl: String): BuiltFrom.Sidecar? = runCatching {
    if (assetUrl.isBlank()) return null
    val c = java.net.URL(sidecarUrl(assetUrl)).openConnection() as java.net.HttpURLConnection
    c.instanceFollowRedirects = true
    c.connectTimeout = 10_000
    c.readTimeout = 10_000
    val body = if (c.responseCode in 200..299) c.inputStream.bufferedReader().use { it.readText() } else null
    c.disconnect()
    if (body == null) null else sidecar(body)
}.getOrNull()

/** Network: GET `<assetUrl>.source` (the release asset's URL) and read line 2. Null on any failure. */
fun BuiltFrom.fetchReleaseCommit(assetUrl: String): String? = fetchReleaseSidecar(assetUrl)?.commit
