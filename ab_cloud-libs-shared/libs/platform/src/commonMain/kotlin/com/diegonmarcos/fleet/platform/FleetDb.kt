package com.diegonmarcos.fleet.platform

/**
 * #2279 the local database seam: named tables of text rows keyed by text, each call one transaction. Android: SQLite (a file of the app sandbox,
 * "fleetdb-<name>.db"). Browser: IndexedDB. A row's value is the app's own encoding (JSON). It is a keyed store, not SQL: a screen that queries
 * filters the rows it reads.
 */
interface FleetDb {
    suspend fun get(table: String, key: String): String?

    /** Every row of [table] whose key starts with [prefix], in key order. */
    suspend fun rows(table: String, prefix: String = ""): List<Pair<String, String>>

    /** Inserts or replaces [rows], all of them or none. */
    suspend fun put(table: String, rows: Map<String, String>)

    suspend fun delete(table: String, key: String)
    suspend fun clear(table: String)
}

suspend fun FleetDb.put(table: String, key: String, value: String) = put(table, mapOf(key to value))

/** An in-memory database: the fixture platform's, and a unit test's. */
class MemoryFleetDb : FleetDb {
    private val tables = HashMap<String, MutableMap<String, String>>()
    override suspend fun get(table: String, key: String): String? = tables[table]?.get(key)
    override suspend fun rows(table: String, prefix: String): List<Pair<String, String>> =
        tables[table].orEmpty().entries.filter { it.key.startsWith(prefix) }.sortedBy { it.key }.map { it.key to it.value }
    override suspend fun put(table: String, rows: Map<String, String>) { tables.getOrPut(table) { HashMap() }.putAll(rows) }
    override suspend fun delete(table: String, key: String) { tables[table]?.remove(key) }
    override suspend fun clear(table: String) { tables.remove(table) }
}
