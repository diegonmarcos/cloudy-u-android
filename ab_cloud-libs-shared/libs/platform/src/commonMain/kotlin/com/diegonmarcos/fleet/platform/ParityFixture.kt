package com.diegonmarcos.fleet.platform

import kotlin.io.encoding.Base64
import kotlin.io.encoding.ExperimentalEncodingApi

/**
 * #2216 G3 the parity fixture, read by the SAME function on both targets: 1_cicd/src/scripts/cloud-android-web-parity-run.py writes one bundle from
 * the app's documents (build.json::web.docs, the files the page and the APK both carry) and its recorded replies (<app>/test/fixtures/replies.json),
 * and the Robolectric run and the browser run both build their [FixtureAppPlatform] from it, so the two semantics dumps are of identical data.
 *
 * Format (line based, every value base64 so no payload can break a record):
 *   fleet-parity-fixture/1
 *   D <document name> <base64 text>
 *   R <base64 url> <code> <base64 body>
 *   K <base64 store> <base64 key> <base64 value>
 */
object ParityFixture {
    const val FORMAT = "fleet-parity-fixture/1"

    class Bundle(val docs: Map<String, String>, val replies: Map<String, FleetReply>, val kv: Map<String, Map<String, String>>) {
        fun platform(): FixtureAppPlatform = FixtureAppPlatform(replies = replies, docs = MapDocs(docs), kvInitial = kv)
    }

    @OptIn(ExperimentalEncodingApi::class)
    private fun b64(s: String): String = Base64.decode(s).decodeToString()

    fun parse(text: String): Bundle {
        val lines = text.split('\n').map { it.trimEnd('\r') }.filter { it.isNotEmpty() }
        require(lines.firstOrNull() == FORMAT) { "parity fixture: first line must be $FORMAT, got ${lines.firstOrNull()}" }
        val docs = LinkedHashMap<String, String>()
        val replies = LinkedHashMap<String, FleetReply>()
        val kv = LinkedHashMap<String, MutableMap<String, String>>()
        for ((i, line) in lines.drop(1).withIndex()) {
            val f = line.split(' ')
            when {
                f[0] == "D" && f.size == 3 -> docs[f[1]] = b64(f[2])
                f[0] == "R" && f.size == 4 -> replies[b64(f[1])] = FleetReply(f[2].toInt(), b64(f[3]))
                f[0] == "K" && f.size == 4 -> kv.getOrPut(b64(f[1])) { LinkedHashMap() }[b64(f[2])] = b64(f[3])
                else -> error("parity fixture: line ${i + 2} is not a D/R/K record: ${line.take(60)}")
            }
        }
        return Bundle(docs, replies, kv)
    }
}
