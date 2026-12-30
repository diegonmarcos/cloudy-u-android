package com.diegonmarcos.cloudlib.gitsync

import java.io.File
import kotlinx.serialization.json.JsonObject

/** The JVM side of [GitWire]: the work tree as a [File], and the auth's files read from disk. */
fun GitWire.request(dir: File, verb: String, args: JsonObject = JsonObject(emptyMap()), auth: JsonObject? = null): JsonObject =
    request(dir.absolutePath, verb, args, auth)

fun GitWire.authToJson(auth: GitAuth): JsonObject = authToJson(auth) { p -> File(p).takeIf { it.isFile }?.readText() }
