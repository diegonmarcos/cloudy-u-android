package app.sterna.web

import app.sterna.core.jmap.Jmap
import app.sterna.core.jmap.model.JmapSession
import app.sterna.core.jmap.model.Mailbox
import com.diegonmarcos.fleet.platform.AppPlatform
import com.diegonmarcos.fleet.platform.FleetRequest
import kotlin.io.encoding.Base64
import kotlin.io.encoding.ExperimentalEncodingApi
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.decodeFromJsonElement
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

/** #2490 the signed-in mail server. The secret lives only in the platform's secure store (the browser session). */
internal data class MailSignIn(val server: String, val user: String, val secret: String) {
    @OptIn(ExperimentalEncodingApi::class)
    fun authorization(): String =
        if (user.isBlank()) "Bearer $secret" else "Basic " + Base64.encode("$user:$secret".encodeToByteArray())

    override fun toString(): String = "MailSignIn($server, <redacted>)"
}

internal data class WebMessage(val id: String, val from: String, val subject: String, val received: String, val preview: String, val unread: Boolean)

/** The JMAP calls the web pages make (RFC 8620/8621), read only, over the platform's HTTP seam. */
internal class WebJmap(private val platform: AppPlatform, private val signIn: MailSignIn) {
    private val json = Json { ignoreUnknownKeys = true }
    private var session: JmapSession? = null

    private suspend fun session(): JmapSession = session ?: run {
        val reply = platform.http.send(
            FleetRequest(Jmap.sessionUrlFor(signIn.server), headers = mapOf("Authorization" to signIn.authorization()), anonymous = true),
        )
        check(reply.ok) { "the mail server answered ${if (reply.code < 0) "nothing (${reply.body})" else "HTTP ${reply.code}"}" }
        json.decodeFromString<JmapSession>(reply.body).also { session = it }
    }

    private suspend fun call(method: String, args: JsonObject, extra: List<Pair<String, JsonObject>> = emptyList()): List<JsonObject> {
        val s = session()
        val account = JsonPrimitive(requireNotNull(s.mailAccountId()) { "this login has no mail account" })
        val calls = (listOf(method to args) + extra).mapIndexed { i, (name, a) ->
            JsonArray(listOf(JsonPrimitive(name), JsonObject(a + ("accountId" to account)), JsonPrimitive("c$i")))
        }
        val body = buildJsonObject {
            put("using", buildJsonArray { add(JsonPrimitive(Jmap.CORE_CAPABILITY)); add(JsonPrimitive(Jmap.MAIL_CAPABILITY)) })
            put("methodCalls", JsonArray(calls))
        }
        val reply = platform.http.send(
            FleetRequest(
                s.apiUrl, method = "POST", body = body.toString(), contentType = "application/json",
                headers = mapOf("Authorization" to signIn.authorization()), anonymous = true,
            ),
        )
        check(reply.ok) { "the mail server answered ${if (reply.code < 0) "nothing (${reply.body})" else "HTTP ${reply.code}"}" }
        return Json.parseToJsonElement(reply.body).jsonObject.getValue("methodResponses").jsonArray.map {
            val response = it.jsonArray
            check(response[0].jsonPrimitive.content != "error") { "the mail server refused $method: ${response[1]}" }
            response[1].jsonObject
        }
    }

    suspend fun mailboxes(): List<Mailbox> =
        call("Mailbox/get", JsonObject(emptyMap())).first().getValue("list").jsonArray.map { json.decodeFromJsonElement<Mailbox>(it) }

    /** The newest messages of any of [mailboxIds]; empty when there is no such folder. */
    suspend fun messages(mailboxIds: List<String>, limit: Int = 50): List<WebMessage> {
        if (mailboxIds.isEmpty()) return emptyList()
        val conditions = mailboxIds.map { id -> buildJsonObject { put("inMailbox", id) } }
        val filter = if (conditions.size == 1) {
            conditions.first()
        } else {
            buildJsonObject { put("operator", "OR"); put("conditions", JsonArray(conditions)) }
        }
        val query = buildJsonObject {
            put("filter", filter)
            put("sort", buildJsonArray { add(buildJsonObject { put("property", "receivedAt"); put("isAscending", false) }) })
            put("limit", limit)
        }
        val get = buildJsonObject {
            put("#ids", buildJsonObject { put("resultOf", "c0"); put("name", "Email/query"); put("path", "/ids") })
            put("properties", buildJsonArray { listOf("id", "subject", "from", "receivedAt", "preview", "keywords").forEach { add(JsonPrimitive(it)) } })
        }
        return call("Email/query", query, listOf("Email/get" to get))[1].getValue("list").jsonArray.map { it.jsonObject }.map { m ->
            val sender = (m["from"] as? JsonArray)?.firstOrNull()?.jsonObject
            WebMessage(
                id = m.text("id"),
                from = sender?.let { s -> s.text("name").ifBlank { s.text("email") } }.orEmpty(),
                subject = m.text("subject"),
                received = m.text("receivedAt").replace('T', ' ').removeSuffix("Z"),
                preview = m.text("preview"),
                unread = (m["keywords"] as? JsonObject)?.containsKey("\$seen") != true,
            )
        }
    }

    /** The plain text of one message. */
    suspend fun body(id: String): String {
        val args = buildJsonObject {
            put("ids", buildJsonArray { add(JsonPrimitive(id)) })
            put("properties", buildJsonArray { add(JsonPrimitive("textBody")); add(JsonPrimitive("bodyValues")) })
            put("fetchTextBodyValues", true)
        }
        val mail = call("Email/get", args).first().getValue("list").jsonArray.firstOrNull()?.jsonObject ?: return ""
        val values = mail["bodyValues"] as? JsonObject ?: return ""
        return (mail["textBody"] as? JsonArray).orEmpty()
            .mapNotNull { part -> (values[part.jsonObject.text("partId")] as? JsonObject)?.text("value") }
            .joinToString("\n")
    }

    private fun JsonObject.text(key: String): String = (get(key) as? JsonPrimitive)?.contentOrNull.orEmpty()
}
