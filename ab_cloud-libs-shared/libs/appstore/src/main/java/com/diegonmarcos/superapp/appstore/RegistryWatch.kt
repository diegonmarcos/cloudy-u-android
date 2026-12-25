package com.diegonmarcos.superapp.appstore

import android.annotation.SuppressLint
import android.content.Context
import android.net.ConnectivityManager
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.diegonmarcos.superapp.core.FleetAlerts
import com.diegonmarcos.superapp.core.StoreNotifyGate
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.concurrent.TimeUnit

/**
 * #2338 The Android half of [RegistryOutage]: every ladder lookup of the registry is recorded, one
 * delayed lookup is booked when an outage starts (no download need happen for the alert to fire),
 * and the alert takes the fleet's ERROR path ([FleetAlerts.raise]: the app's ntfy channel, queued
 * while offline, and the SuperApp's Alerts). Its key is not a "store:" one, which would stay on the
 * Store's card and never leave the phone.
 */
object RegistryWatch {
    /** The background update chain's own store (declared device state, never migrated); its two keys are the outage's. */
    private const val PREFS = "store_auto"
    private const val SINCE = "registry_since"
    private const val ALERTED = "registry_alerted"
    private const val KEY = "registry-dns"
    private const val WORK = "registry-outage-check"

    @SuppressLint("MissingPermission") // the hosting app holds ACCESS_NETWORK_STATE; the call below survives a host without it
    @Synchronized
    fun observe(ctx: Context, host: String, ok: Boolean, trail: String) {
        if (host != RegistryOutage.HOST || !StoreNotifyGate.mayPost(ctx)) return
        val prefs = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val before = RegistryOutage.State(prefs.getLong(SINCE, 0L), prefs.getBoolean(ALERTED, false))
        // a host without the permission counts as online
        val online = try { ctx.getSystemService(ConnectivityManager::class.java)?.activeNetwork != null } catch (e: SecurityException) { true }
        val now = System.currentTimeMillis()
        val step = RegistryOutage.observe(before, ok, online, now)
        if (step.state != before) prefs.edit().putLong(SINCE, step.state.since).putBoolean(ALERTED, step.state.alerted).apply()
        when (step.act) {
            RegistryOutage.Act.ARM -> runCatching {
                WorkManager.getInstance(ctx).enqueueUniqueWork(WORK, ExistingWorkPolicy.REPLACE,
                    OneTimeWorkRequestBuilder<Check>().setInitialDelay(RegistryOutage.AFTER_MS + 60_000L, TimeUnit.MILLISECONDS).build())
            }
            RegistryOutage.Act.RAISE -> FleetAlerts.raise(ctx, FleetAlerts.Alert(
                title = "Cloud Store cannot resolve ${RegistryOutage.HOST}",
                text = "No resolver has answered for ${(now - step.state.since) / 60_000} minutes, so updates cannot be checked or downloaded. $trail",
                severity = FleetAlerts.ERROR, dedupeKey = KEY,
            ))
            RegistryOutage.Act.CLEAR -> FleetAlerts.withdraw(ctx, KEY)
            RegistryOutage.Act.NONE -> Unit
        }
    }

    class Check(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {
        override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
            StoreDns.probe(RegistryOutage.HOST)
            Result.success()
        }
    }
}
