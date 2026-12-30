package com.diegonmarcos.cloudc3.pages

import kotlin.io.encoding.Base64
import kotlin.io.encoding.ExperimentalEncodingApi
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject

/**
 * #2480 the Stage switcher's write, over any transport: the ticket file is read from GitHub, its stage written and committed, and the switch recorded
 * until the ticket index carries it. The caller brings the token inside [call]; the APK has one, a browser holds none.
 */
object TicketStage {
    data class Reply(val code: Int, val body: String)

    /** What happened, for the page; [switched] is the new body of [StoresTickets.SWITCHED], null when nothing was written. */
    data class Outcome(val note: String, val switched: String? = null)

    fun url(file: String): String = TicketSources.githubUrl(StoresTickets.repoPath("${StoresTickets.ROOT}/$file").removePrefix("gp:"))

    @OptIn(ExperimentalEncodingApi::class)
    fun switch(id: String, file: String, stage: String, at: String, kept: String?, call: (method: String, url: String, body: String?) -> Reply): Outcome = runCatching {
        val url = url(file)
        val current = call("GET", url, null)
        if (current.code != 200) return@runCatching Outcome("stage not switched: GitHub HTTP ${current.code} reading $file")
        val next = StoresTickets.switched(StoresTickets.decode(current.body), id, stage, at) ?: return@runCatching Outcome("stage not switched: $file is not ticket #$id")
        val sha = (Json.parseToJsonElement(current.body) as JsonObject)["sha"] as JsonPrimitive
        val request = buildJsonObject {
            put("message", JsonPrimitive("#$id stage $stage (switched in Cloud C3)"))
            put("content", JsonPrimitive(Base64.Default.encode(next.encodeToByteArray())))
            put("sha", sha)
        }
        val written = call("PUT", url, request.toString()).code
        if (written !in 200..299) return@runCatching Outcome("stage not switched: GitHub HTTP $written writing $file")
        Outcome("#$id switched to $stage", StoresTickets.withSwitch(kept, id, stage, at))
    }.getOrElse { Outcome("stage not switched: ${it.message ?: it::class.simpleName}") }
}
