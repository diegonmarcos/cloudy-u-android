package com.diegonmarcos.superapp.shellclient

import android.content.Context
import android.provider.Settings
import android.util.Log

/**
 * #2118 THE one place in the fleet that writes Settings.Global `adb_wifi_enabled`. Android asks "Allow wireless debugging on this
 * network?" whenever something sets it to 1 on a network it does not trust, so a keeper that re-arms it on a Wi-Fi change raises that
 * dialog on every new network. Every write says why:
 *  - [Why.OWNER_TAP]: the owner flipped Wireless debugging on a screen (an explicit act, allowed either way);
 *  - [Why.OWNER_STATE_RESTORE]: a mode puts back the value the OWNER had before the mode changed it (Banking mode's restore); it
 *    writes 1 only when the owner's own captured value was 1, so it never turns on what the owner had off;
 *  - [Why.KEEPER]: anything implicit (a keeper tick, a network change, boot, a mode restore, an automatic connect run). A 1 is written
 *    ONLY while the owner's Keep alive gate is ON ([gateOn] = libs:shizuku-adb-debug-tools ChannelAutoArm.enabled on the owner, the
 *    owner's keeper over the broker on a client). A 0 is always allowed: turning it off never raises the dialog.
 * The fleet guard (ac_cloud-c3-webserver/test/test-adb-wifi-arm-gate-2118.sh) fails on any other write of the key.
 */
object AdbWifiWrite {
    const val KEY = "adb_wifi_enabled"
    private const val TAG = "AdbWifiWrite"

    enum class Why { OWNER_TAP, OWNER_STATE_RESTORE, KEEPER }

    /** Pure: may this write happen? */
    fun allowed(on: Boolean, why: Why, gateOn: Boolean): Boolean = !on || why != Why.KEEPER || gateOn

    /** The direct write (WRITE_SECURE_SETTINGS). False when the gate refused it or the platform did. */
    fun put(ctx: Context, on: Boolean, why: Why, gateOn: Boolean): Boolean {
        if (!allowed(on, why, gateOn)) { refused("$KEY=1 ($why)"); return false }
        return runCatching { Settings.Global.putInt(ctx.contentResolver, KEY, if (on) 1 else 0) }.getOrDefault(false)
    }

    /** The shell command for a channel (embedded adb, Shizuku, the broker); null when the gate refuses it. */
    fun command(on: Boolean, why: Why, gateOn: Boolean): String? =
        if (allowed(on, why, gateOn)) "settings put global $KEY ${if (on) 1 else 0}"
        else { refused("shell $KEY=1 ($why)"); null }

    private fun refused(what: String) { runCatching { Log.i(TAG, "refused: $what while Keep alive is off") } }
}
