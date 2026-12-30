package com.diegonmarcos.cloudlib.gitcore

import com.diegonmarcos.cloudlib.gitsync.GitAuth
import com.diegonmarcos.cloudlib.gitsync.GitWire
import java.io.File
import org.json.JSONObject

/** The wire request as the engine's JVM entry takes it (GitCalls reads org.json), from the suite's org.json args. */
internal fun GitWire.request(dir: File, verb: String, args: JSONObject, auth: JSONObject?): JSONObject =
    JSONObject().put("dir", dir.absolutePath).put("verb", verb).put("args", args).put("auth", auth ?: JSONObject().put("kind", GitWire.KIND_NONE))

internal fun GitWire.authToJson(auth: GitAuth): JSONObject =
    JSONObject(authToJson(auth) { p -> File(p).takeIf { it.isFile }?.readText() }.toString())
