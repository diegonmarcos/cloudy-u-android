package com.diegonmarcos.superapp.system

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager

/**
 * Boot hook for the Shizuku-independent privileged plane. A receiver gets
 * ~10s and Wireless Debugging + mDNS need longer than that after boot, so
 * all the work lives in [PrivilegedPlaneWorker].
 */
class PrivilegedPlaneBootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        // #2118 boot and an app update both bring the keepers in line with the ONE gate (the state survives both).
        if (intent.action != Intent.ACTION_BOOT_COMPLETED && intent.action != Intent.ACTION_MY_PACKAGE_REPLACED) return
        if (com.diegonmarcos.superapp.adbdebug.ChannelAutoArm.enabled(context)) WorkManager.getInstance(context).enqueue(
            OneTimeWorkRequestBuilder<PrivilegedPlaneWorker>().build()
        )
        // Android replays Wireless Debugging at boot before Wi-Fi is up and
        // rejects it; the keeper waits for Wi-Fi and puts it back, or tells
        // the owner it cannot.
        WirelessDebugKeeper.sync(context, WirelessDebugKeepAlive.Trigger.BOOT)
    }
}
