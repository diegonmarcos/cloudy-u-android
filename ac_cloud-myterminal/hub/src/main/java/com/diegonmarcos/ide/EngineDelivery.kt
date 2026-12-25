package com.diegonmarcos.ide

import android.content.Context
import com.diegonmarcos.superapp.fleetendpoints.android.AccountClient

/**
 * #2363 Takes this phone's engine token from Cloud Account and files it in Termux (the env that runs my-konsole-engine) as
 * ~/.config/my-konsole/engine.token, mode 600. Also the app's update path for the engine itself (termux/install.sh). Everything here
 * BLOCKS. Only fingerprints and sentences leave this object; [token] is for the ws first frame and nothing else.
 */
object EngineDelivery {
    private const val INSTALL_TIMEOUT_MS = 180_000
    private const val INSTALL =
        "curl -fsSL https://raw.githubusercontent.com/diegonmarcos/cloudy-u-linux/main/da__my-konsole/termux/install.sh | bash"

    /** The token Cloud Account holds for this phone, or "". Never log or show it. */
    fun token(ctx: Context): String =
        AccountClient.credential(ctx, EngineToken.CREDENTIAL, "Terminal engine token").value.takeIf { EngineToken.valid(it) }.orEmpty()

    /** The last delivery of this process, for the UI: a fingerprint or the reason it did not happen. Nothing is stored. */
    @Volatile var state: String = EngineToken.NOT_DELIVERED
        private set

    fun deliver(ctx: Context): String {
        val cred = AccountClient.credential(ctx, EngineToken.CREDENTIAL, "Terminal engine token")
        val line = if (!EngineToken.valid(cred.value)) "${EngineToken.NOT_DELIVERED}: ${cred.line}" else runCatching {
            run(ctx, EngineToken.writeScript(cred.value), 30_000)
            "delivered ${EngineToken.fingerprint(cred.value)}"
        }.getOrElse { "${EngineToken.NOT_DELIVERED}: ${it.message ?: it.javaClass.simpleName}" }
        state = line
        return line
    }

    /** Token first, then install.sh (which restarts the engine with it), then what the engine really answers. */
    fun update(ctx: Context): String {
        val delivered = deliver(ctx)
        val installed = runCatching { run(ctx, INSTALL, INSTALL_TIMEOUT_MS); "engine installed" }
            .getOrElse { "engine install failed: ${it.message ?: it.javaClass.simpleName}" }
        return "$delivered\n$installed\n${check(ctx)}"
    }

    fun check(ctx: Context): String {
        val t = token(ctx)
        val without = EngineToken.probe("127.0.0.1", EngineToken.PORT, null, 3_000)
        val with = if (t.isEmpty()) null else EngineToken.probe("127.0.0.1", EngineToken.PORT, t, 3_000)
        return EngineToken.verdict(without, with)
    }

    private fun run(ctx: Context, script: String, timeoutMs: Int) {
        val t = TerminalTargets.effectiveTarget(ctx, IdePrefs.BACKEND_TERMUX)
        if (TerminalSessions.native(ctx, t)) TerminalSessions.exec(ctx, t, script, timeoutMs)
        else SshBackend(ctx).runScript(t, script)
    }
}
