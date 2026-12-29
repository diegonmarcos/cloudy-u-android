package com.diegonmarcos.superapp.fleetconfigs

/**
 * #2030 The per-store refresh hook of Cache & Data. An app that can fetch a declared store (build.json::background_network.stores[].id)
 * again registers how, once, in its Application.onCreate; the store's row then offers Refresh. A tap is user-initiated, so the hook may
 * use a metered network. It runs off the main thread and returns what it did; a thrown error is shown on the row. A store with no
 * hook says so instead of offering a button that does nothing.
 */
public fun interface FleetStoreRefresher {
    public fun refresh(): String
}

public object FleetStoreRefresh {
    private val hooks = java.util.concurrent.ConcurrentHashMap<String, FleetStoreRefresher>()

    public fun register(storeId: String, hook: FleetStoreRefresher) { hooks[storeId] = hook }

    public fun has(storeId: String): Boolean = hooks.containsKey(storeId)

    /** Runs the hook of [storeId] and says what happened; null when the store has none. */
    public fun run(storeId: String): String? {
        val hook = hooks[storeId] ?: return null
        return runCatching { hook.refresh() }.getOrElse { "refresh failed: ${it.javaClass.simpleName}: ${it.message.orEmpty().take(160)}" }
    }

    public fun clearForTest(): Unit = hooks.clear()
}
