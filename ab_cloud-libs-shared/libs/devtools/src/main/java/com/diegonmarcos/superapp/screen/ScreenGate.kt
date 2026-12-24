package com.diegonmarcos.superapp.screen

/**
 * #2300 who may ask and what is written down, pure. Access is the fleet's own: the provider is behind the signature permission
 * CONSTELLATION_DATA (re-checked in call()), the debug-API route behind the IPC door and the gateway's fleet token. Nothing is public.
 */
object ScreenGate {
    const val SCREENSHOT = "screenshot"
    const val UI_TREE = "ui_tree"
    const val ACTION = "action"
    val METHODS = listOf(SCREENSHOT, UI_TREE, ACTION)

    fun notOnScreen(pkg: String) = "the window of $pkg is not on screen: open the app on the phone (screen on, unlocked) and ask again"

    /** null = allowed. */
    fun refusal(callerHoldsPermission: Boolean, served: Boolean, method: String): String? = when {
        !callerHoldsPermission -> "caller is not a fleet app: needs com.diegonmarcos.cloud.permission.CONSTELLATION_DATA"
        !served -> "remote control of this app is switched off (Configs > Remote Control, or its Debug API switch)"
        method !in METHODS -> "unknown method '$method' (expected ${METHODS.joinToString("|")})"
        else -> null
    }

    /** One audit line per call: time, caller, operation, outcome, size. Never the image, the tree or a typed value. */
    fun auditLine(atMs: Long, caller: String, op: String, ok: Boolean, size: Int): String {
        fun clean(s: String) = s.filter { it.isLetterOrDigit() || it in "@.:_-" }.take(120)
        return "at=$atMs caller=${clean(caller)} op=${clean(op)} ok=$ok size=$size"
    }
}
