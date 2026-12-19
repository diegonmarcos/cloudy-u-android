package com.diegonmarcos.superapp.fleetlogcat

import android.content.Context
import android.content.pm.PackageManager
import com.diegonmarcos.superapp.devtools.LogPipe
import com.diegonmarcos.superapp.perms.PermsShell

/**
 * #2209 where the fleet logcat gets its lines. [InProcessLogcatReader] serves the app's own lines always and every app's once READ_LOGS is held (one shell grant, which
 * persists); an app with a privileged shell channel (the Cloud SuperApp: Shizuku or a paired adb) passes its own reader that falls back to it. The screen never execs logcat on open.
 */
public interface FleetLogcatReader {
    /** True once READ_LOGS has been granted: from then on the whole buffer is readable in this process, with no shell live. */
    public fun holdsReadLogs(ctx: Context): Boolean

    /** [scopeUid] is a uid, [SCOPE_THIS_APP] or [SCOPE_ALL_APPS]. */
    public fun read(ctx: Context, scopeUid: Int, errorsOnly: Boolean): String

    /** One line naming the mechanism in force, printed above the pane. */
    public fun mechanism(ctx: Context): String

    public companion object {
        public const val SCOPE_THIS_APP: Int = -1
        public const val SCOPE_ALL_APPS: Int = -2
    }
}

public class InProcessLogcatReader : FleetLogcatReader {
    /** The one-time grant, written by libs:perms (the fleet writes grant lines in one place only). */
    private fun grantHint(ctx: Context) = "adb shell " + PermsShell.grant(ctx.packageName, "android.permission.READ_LOGS")

    override fun holdsReadLogs(ctx: Context): Boolean =
        ctx.checkSelfPermission("android.permission.READ_LOGS") == PackageManager.PERMISSION_GRANTED

    override fun read(ctx: Context, scopeUid: Int, errorsOnly: Boolean): String {
        val elevated = holdsReadLogs(ctx)
        if (scopeUid == FleetLogcatReader.SCOPE_THIS_APP || scopeUid == android.os.Process.myUid() || elevated) {
            // "this app" filters to OUR uid explicitly: once READ_LOGS is held the stream carries the whole device
            val uid = when {
                scopeUid >= 0 -> scopeUid
                scopeUid == FleetLogcatReader.SCOPE_THIS_APP -> android.os.Process.myUid()
                else -> LogPipe.ANY_UID
            }
            return LogPipe.tail(n = 5000, uid = uid, errorsOnly = errorsOnly)
        }
        return "Reading another app's logs needs READ_LOGS, which Android will not give an app at install time. Grant it once from a shell, the grant persists:\n\n" +
            grantHint(ctx)
    }

    override fun mechanism(ctx: Context): String =
        if (holdsReadLogs(ctx)) "Reader: READ_LOGS granted - in-process, every app, nothing needs to stay running."
        else "Reader: this app's own lines only. Other apps' logs need READ_LOGS: ${grantHint(ctx)}"
}
