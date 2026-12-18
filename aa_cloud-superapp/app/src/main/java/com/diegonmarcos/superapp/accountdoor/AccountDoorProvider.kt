package com.diegonmarcos.superapp.accountdoor

import android.net.Uri
import android.os.Bundle
import android.os.ParcelFileDescriptor
import com.diegonmarcos.superapp.fleetdata.FleetDataRouting
import com.diegonmarcos.superapp.fleetdata.provider.FleetApiSource
import com.diegonmarcos.superapp.fleetdata.provider.FleetDataEndpoint
import com.diegonmarcos.superapp.fleetdata.provider.FleetDataHost
import com.diegonmarcos.superapp.fleetendpoints.FleetEndpointsContract
import com.diegonmarcos.superapp.profile.AccountData
import com.diegonmarcos.superapp.profile.AccountHost
import com.diegonmarcos.superapp.settings.AccountVault

/**
 * #2159 THE ACCOUNT DOOR, in the SuperApp: `com.diegonmarcos.superapp.accountdata`. The SAME contract as Cloud Account's provider
 * (it IS that provider class, [AccountData.Provider]): every method, the CONSTELLATION_DATA signature permission re-checked in call(), the
 * per-package grants, and the generic fleet-data routes of openFile. Before the first call is served [DoorHost.prepare] moves what Cloud
 * Account holds in (once, idempotent, never logging a value) and seeds the grant defaults.
 */
class AccountDoorProvider : AccountData.Provider() {
    override fun onCreate(): Boolean {
        val ctx = context ?: return true
        FleetDataHost.register(FleetDataRouting.ACCOUNT_NEW, FleetApiSource(
            apiBase = {
                // #2156 mesh first, no auth on the private mesh: the declared mesh URL, then the public one, then the well-known mesh name.
                val svc = FleetEndpointsContract.parseDecl(AccountHost.fleetEndpointsDecl()).firstOrNull { it.id == "c3-infra-api" }
                svc?.meshUrl()?.takeIf { it.isNotBlank() } ?: svc?.publicUrl()?.takeIf { it.isNotBlank() } ?: "http://c3-infra-api.mesh.diegonmarcos.com:8081"
            },
            bearer = { AccountVault(ctx).connection("fleet.bearer")?.toString() },
        ))
        return true
    }

    override fun call(method: String, arg: String?, extras: Bundle?): Bundle {
        context?.let { DoorHost.prepare(it) }
        return super.call(method, arg, extras)
    }

    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor? {
        val ctx = context ?: return null
        DoorHost.prepare(ctx)
        return FleetDataEndpoint.of(ctx, uri.authority ?: return null).openFile(uri, mode, callingPackage)
    }
}
