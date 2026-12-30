package com.diegonmarcos.cloudstore

import android.util.Base64
import com.diegonmarcos.fleet.platform.AppPlatform
import com.diegonmarcos.superapp.appstore.BuildConfig as Baked
import com.diegonmarcos.superapp.appstore.StoreDoc
import com.diegonmarcos.superapp.appstore.StoreDocuments
import com.diegonmarcos.superapp.appstore.StoreRead

/** The APK's documents are the ones libs:appstore's build already baked; it bakes no other, and no page of the APK asks for one. */
internal actual fun storeDocuments(platform: AppPlatform): StoreDocuments = object : StoreDocuments {
    override suspend fun read(doc: StoreDoc): StoreRead {
        val baked = when (doc) {
            StoreDoc.FLEET -> Baked.CONSTELLATION_FLEET_B64
            StoreDoc.LIB_CONSUMERS -> Baked.LIB_CONSUMERS_B64
            StoreDoc.IPC -> Baked.IPC_MESH_B64
            StoreDoc.IDENTITY -> Baked.FLEET_IDENTITY_B64
            else -> ""
        }
        return if (baked.isEmpty()) StoreRead(null, "this build holds no ${doc.id}") else StoreRead(String(Base64.decode(baked, Base64.DEFAULT)))
    }
}
