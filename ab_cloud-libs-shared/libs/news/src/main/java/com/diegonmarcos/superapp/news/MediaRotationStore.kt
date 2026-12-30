package com.diegonmarcos.superapp.news

import com.diegonmarcos.superapp.news.core.MediaChannelConfig
import android.content.Context

/**
 * Decides which ONE media channel [com.diegonmarcos.cloudnews.NewsBridge].refresh
 * fetches on a given call, via plain round-robin. Why round-robin and
 * not a persisted "active channel" the way [ChannelStore] does for a
 * fixed data/sources.json rss source: this bridge's `mediaItems(channel,
 * limit)` takes an explicit channel id argument on every call and is
 * otherwise stateless — there is no single UI-driven "current media
 * channel" selection to read back the way a source's second nav row
 * has one. Round-robin still bounds each refresh() to exactly one
 * channel fetch (never all 8 — see that fun's kdoc) while guaranteeing
 * every channel gets refreshed at least once every `channels.size`
 * calls, with no channel starved indefinitely.
 */
object MediaRotationStore {
    private const val PREFS = "media_rotation"
    private const val KEY_INDEX = "next_index"

    private fun prefs(ctx: Context) =
        ctx.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /** Returns the channel to fetch THIS call (null if [channels] is
     *  empty) and advances the stored index for next time in the same
     *  call, so two callers can't observe/consume the same index. */
    fun nextChannel(ctx: Context, channels: List<MediaChannelConfig>): MediaChannelConfig? {
        if (channels.isEmpty()) return null
        val p = prefs(ctx)
        val stored = p.getInt(KEY_INDEX, 0)
        val idx = if (stored < 0 || stored >= channels.size) 0 else stored
        p.edit().putInt(KEY_INDEX, (idx + 1) % channels.size).apply()
        return channels[idx]
    }
}
