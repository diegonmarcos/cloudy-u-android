package com.diegonmarcos.cloudwebserver

/** The last reason the keep-alive service did not go foreground (or "" when it did): a one-line file, read by Home. */
object KeepAliveReason {
    private fun file(ctx: android.content.Context) = java.io.File(ctx.filesDir, "keepalive-reason.txt")
    fun set(ctx: android.content.Context, reason: String) { runCatching { file(ctx).writeText(reason) } }
    fun clear(ctx: android.content.Context) { runCatching { file(ctx).delete() } }
    fun get(ctx: android.content.Context): String = runCatching { file(ctx).takeIf { it.exists() }?.readText().orEmpty() }.getOrDefault("")
}
