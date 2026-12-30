package com.diegonmarcos.superapp.ai

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray

/** Where chat sessions live. The token is never part of a session. */
interface AiSessionStore {
    /** Every session, newest first. */
    fun all(): List<AiSession>
    fun put(s: AiSession)
    fun delete(id: String)
    /** Gives a stored session a new title (the sessions drawer's Rename); the order and the messages stay. */
    fun rename(id: String, title: String) { all().firstOrNull { it.id == id }?.let { put(it.copy(title = title)) } }
}

/** Sessions for the life of the process (Cloud Browser: the conversation outlives closing the page, not the app). */
class AiMemorySessions : AiSessionStore {
    private val map = LinkedHashMap<String, AiSession>()
    @AiSynchronized override fun all(): List<AiSession> = map.values.sortedByDescending { it.updated }
    @AiSynchronized override fun put(s: AiSession) { map[s.id] = s }
    @AiSynchronized override fun delete(id: String) { map.remove(id) }
}

/** Sessions in one JSON file (under filesDir). */
class AiFileSessions(private val file: AiFile) : AiSessionStore {
    @AiSynchronized override fun all(): List<AiSession> = read().sortedByDescending { it.updated }

    @AiSynchronized override fun put(s: AiSession) = write(listOf(s) + read().filterNot { it.id == s.id })

    @AiSynchronized override fun delete(id: String) = write(read().filterNot { it.id == id })

    private fun read(): List<AiSession> = runCatching {
        Json.parseToJsonElement(aiReadText(file)).jsonArray.objs().map { fromJson(it) }
    }.getOrDefault(emptyList())

    private fun write(list: List<AiSession>) {
        aiMakeParentDirs(file)
        aiWriteText(file, JsonArray(list.map { toJson(it) }).toString())
    }

    companion object {
        fun toJson(s: AiSession): JsonObject = buildJsonObject {
            put("id", s.id); put("title", s.title); put("model", s.model); put("updated", s.updated)
            putJsonArray("messages") {
                s.messages.forEach { m ->
                    addJsonObject {
                        put("role", m.role); put("content", m.content)
                        if (m.meta.isNotBlank()) put("meta", m.meta)
                        if (m.prompt > 0) put("prompt", m.prompt)
                        if (m.completion > 0) put("completion", m.completion)
                        if (m.attachments.isNotEmpty()) put("attachments", JsonArray(m.attachments.map { it.toJson() }))
                        if (m.at > 0) put("at", m.at)
                    }
                }
            }
        }

        fun fromJson(o: JsonObject): AiSession = AiSession(
            id = o.getString("id"), title = o.optString("title"), model = o.optString("model"), updated = o.optLong("updated"),
            messages = o.arrayOrNull("messages")?.objs()
                ?.map { AiMsg(it.getString("role"), it.getString("content"), it.optString("meta"), it.optLong("prompt"), it.optLong("completion"), AiAttachment.list(it.arrayOrNull("attachments")), it.optLong("at")) }
                ?: emptyList(),
        )
    }
}

/** The sessions list's buckets. */
enum class AiBucket { TODAY, PREVIOUS_7_DAYS, OLDER }

object AiSessions {
    fun bucket(updated: Long, now: Long, zone: AiZone): AiBucket {
        val day = aiDay(updated, zone)
        val today = aiDay(now, zone)
        return when {
            aiEpochDay(day) >= aiEpochDay(today) -> AiBucket.TODAY
            aiEpochDay(day) >= aiEpochDay(today) - 7 -> AiBucket.PREVIOUS_7_DAYS
            else -> AiBucket.OLDER
        }
    }

    /** Sessions grouped Today / Previous 7 Days / Older, each newest first; empty groups dropped. */
    fun group(sessions: List<AiSession>, now: Long, zone: AiZone): List<Pair<AiBucket, List<AiSession>>> =
        sessions.sortedByDescending { it.updated }.groupBy { bucket(it.updated, now, zone) }
            .entries.sortedBy { it.key }.map { (k, v) -> k to v }
}
