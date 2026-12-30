package com.diegonmarcos.cloudlib.gitsync

import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json

/**
 * The list of repositories the manager shows, as one JSON document in a [TextStore] (on Android a file,
 * so the JVM test suite exercises the real persistence rather than a mock).
 *
 * A malformed document is not fatal: it reads as empty and is overwritten on the
 * next save. Losing the list costs a re-add; crashing on launch costs the app.
 */
class RepoRegistry(private val store: TextStore) {
    private val json = Json { ignoreUnknownKeys = true; prettyPrint = true; encodeDefaults = true }
    private val serializer = ListSerializer(ManagedRepo.serializer())

    fun load(): List<ManagedRepo> = try {
        store.read()?.let { json.decodeFromString(serializer, it) } ?: emptyList()
    } catch (e: Exception) {
        emptyList()
    }

    fun save(repos: List<ManagedRepo>) = store.write(json.encodeToString(serializer, repos))

    fun upsert(repo: ManagedRepo): List<ManagedRepo> {
        val current = load().filterNot { it.id == repo.id }
        val next = current + repo
        save(next)
        return next
    }

    fun remove(id: String): List<ManagedRepo> {
        val next = load().filterNot { it.id == id }
        save(next)
        return next
    }

    companion object {
        /** A stable id from the path, so re-adding the same folder updates rather than duplicates. */
        fun idFor(path: String): String {
            val canonical = repoPathKey(path)
            var h = 1125899906842597L
            for (c in canonical) h = 31 * h + c.code
            return "repo-" + h.toULong().toString(16)
        }
    }
}
