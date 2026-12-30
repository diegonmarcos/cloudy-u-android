package com.diegonmarcos.cloudstore

import com.diegonmarcos.fleet.platform.AppPlatform
import com.diegonmarcos.fleet.platform.FleetRequest
import com.diegonmarcos.superapp.appstore.StoreDoc
import com.diegonmarcos.superapp.appstore.StoreDocuments
import com.diegonmarcos.superapp.appstore.StoreRead
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/** The published documents, read over the fleet's HTTP seam from the addresses build.json::web.data declares; each is read once. */
private class HttpStoreDocuments(private val platform: AppPlatform) : StoreDocuments {
    private val addresses: Map<String, String> =
        Json.parseToJsonElement(platform.docs.require("sources")).jsonObject.mapValues { it.value.jsonPrimitive.content }
    private val read = HashMap<StoreDoc, StoreRead>()

    override suspend fun read(doc: StoreDoc): StoreRead {
        read[doc]?.let { return it }
        val url = addresses[doc.id] ?: return StoreRead(null, "build.json::web.data declares no ${doc.id}")
        val reply = platform.http.send(FleetRequest(url, anonymous = true))
        if (!reply.ok) return StoreRead(null, "$url: " + if (reply.code < 0) reply.body.ifEmpty { "unreachable" } else "HTTP ${reply.code}")
        return StoreRead(reply.body).also { read[doc] = it }
    }
}

/** The browser holds nothing of the fleet: every document is read from where it is published. */
internal actual fun storeDocuments(platform: AppPlatform): StoreDocuments = HttpStoreDocuments(platform)
