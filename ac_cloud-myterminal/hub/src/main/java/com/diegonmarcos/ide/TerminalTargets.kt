package com.diegonmarcos.ide

import android.content.Context
import android.util.Base64

/**
 * Read-only accessor over `data/terminal-targets.json`, baked into
 * BuildConfig.TERMINAL_TARGETS_JSON_B64 at build time — no hardcoded
 * host/port/user in Kotlin (mirrors Endpoints.kt / FIRE rule 4).
 */
object TerminalTargets {

    private val declared: List<TerminalTarget> by lazy {
        terminalBackends(String(Base64.decode(BuildConfig.TERMINAL_TARGETS_JSON_B64, Base64.DEFAULT)))
    }

    /**
     * Returns the target for [key] (e.g. "termux"), falling back to the
     * "termux" entry, then to the first available backend, then throwing if
     * the JSON is empty.
     */
    fun forBackend(key: String): TerminalTarget =
        declared.find { it.key == key }
            ?: declared.find { it.key == IdePrefs.BACKEND_TERMUX }
            ?: declared.first()

    /**
     * EVERY declared backend, in the order `terminal-targets.json::backends`
     * declares them. This is what makes the choice of terminal DATA: the
     * Configs switcher cycles this list and the setup instructions are
     * generated from it, so a third env is a JSON edit and nothing here or in
     * ConfigsActivity names a specific backend. The two constants in [IdePrefs]
     * remain only as the documented default and the fallback [forBackend] uses
     * when a stored preference names a backend the JSON no longer declares.
     */
    fun all(): List<TerminalTarget> = declared

    /**
     * Returns the effective [Target] for [key]: baked default overlaid with any
     * per-backend overrides stored in [IdePrefs].  Blank host / port ≤ 0 / blank
     * user each fall back to the baked default independently.
     */
    fun effectiveTarget(ctx: Context, key: String): TerminalTarget {
        val base = forBackend(key)
        val h = IdePrefs.terminalHost(ctx, key)?.takeIf { it.isNotBlank() } ?: base.host
        val p = IdePrefs.terminalPort(ctx, key).takeIf { it > 0 } ?: base.port
        val u = IdePrefs.terminalUser(ctx, key)?.takeIf { it.isNotBlank() } ?: base.user
        return base.copy(host = h, port = p, user = u)
    }
}
