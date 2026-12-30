package com.diegonmarcos.cloudc3.pages

import android.content.Context
import android.os.StatFs
import com.diegonmarcos.cloudc3.cloud.OpsClient
import com.diegonmarcos.cloudc3.cloud.OpsOutcome
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/* #2207 stage B: the Android source of [FleetLive], moved unchanged out of FleetLive.kt (the shared FleetLiveState). */
/** The on-device source: [OpsClient] (same base URL, same bearer, same named failures as every other C3 call). */
class ApiFleetLive(private val context: Context) : FleetLive {

    override suspend fun get(path: String): FleetLive.Result = withContext(Dispatchers.IO) {
        val bearer = com.diegonmarcos.cloudc3.cloud.C3Bearer.token(context)
        when (val r = OpsClient.get(path, bearer, path)) {
            is OpsOutcome.Ok -> FleetLive.Result.Body(r.body, r.via)
            is OpsOutcome.Failed -> FleetLive.Result.Failed(EnginesModel.failureWhy(r.kind.name, r.message))
        }
    }

    override fun thisPhoneStorage(): String? = runCatching {
        val s = StatFs(context.filesDir.path)
        fun gb(b: Long) = com.diegonmarcos.cloudc3.cloud.C3Fmt.fixed(b / 1_000_000_000.0, 1) + " GB"
        "${gb(s.availableBytes)} free of ${gb(s.totalBytes)}"
    }.getOrNull()
}
