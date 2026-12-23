package com.diegonmarcos.cloudshopping

import com.diegonmarcos.fleet.platform.AppDocs

/**
 * Reads the mock data bundled as assets/shop/shop.json; nothing is fetched. The file lives in the DEBUG source set only (#1547: mock data
 * never ships in a release build), so a release build has no asset and shows empty pages instead of failing.
 * #2216 read through the platform's documents ([AppDocs] document [DOC]): the APK's are its assets (MainActivity), the wasm's the same file in the
 * generated document bundle (build.json::web.docs).
 */
object ShopStore {
    const val ASSET = "shop/shop.json"
    const val DOC = "shop"

    fun load(docs: AppDocs): ShopData =
        runCatching { Shop.parse(docs.document(DOC) ?: error("no $DOC document")) }.getOrElse { Shop.parse("{}") }
}
