package com.diegonmarcos.cloudsearch.core

/*
 * #2490 the web build only: search-core is a plain-JVM module, so its shared files join this app's commonMain and what they ask of
 * the platform is declared here. The actuals are core/src/wasmJsMain/PlatformWasm.kt, copied by app/build.gradle with `actual` added.
 */

internal expect fun urlEncode(s: String): String
internal expect fun fixedDecimals(v: Double, n: Int): String
internal expect fun isoDayMillis(s: String?): Long?
internal expect fun rssItems(xml: String, feed: String): List<FeedItem>
internal expect fun atomEntries(xml: String, feed: String): List<FeedItem>

expect class Cache {
    class Entry {
        val body: String
        val at: Long
    }

    fun put(key: String, body: String, at: Long)
    fun get(key: String): Entry?
}
