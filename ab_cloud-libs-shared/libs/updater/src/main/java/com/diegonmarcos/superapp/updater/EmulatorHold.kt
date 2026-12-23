package com.diegonmarcos.superapp.updater

import android.os.Build
import java.io.File

/**
 * #2237 No UNATTENDED update on a CI emulator: a walk installs the APK under test and the updater then installed the published release over it
 * mid-walk (the process killed, "due to installPackageLI"; the rest of the walk measured another binary). Held only on the Android emulator's own
 * hardware (ro.hardware ranchu/goldfish): a phone, Waydroid or any other device updates as before. A walk whose subject IS the updater arms
 * [MARKER] with `adb shell touch` (the directory is writable by shell only). A check a person asks for (force) is not held.
 */
object EmulatorHold {
    const val MARKER = "/data/local/tmp/cloud-updater-on-emulator"

    fun held(hardware: String, markerExists: () -> Boolean): Boolean = (hardware == "ranchu" || hardware == "goldfish") && !markerExists()

    fun held(): Boolean = held(Build.HARDWARE ?: "") { File(MARKER).exists() }
}
