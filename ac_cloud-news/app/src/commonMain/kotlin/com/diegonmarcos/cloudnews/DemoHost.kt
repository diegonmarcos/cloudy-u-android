package com.diegonmarcos.cloudnews

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.datetime.TimeZone
import kotlinx.serialization.json.JsonArray

/**
 * cn.demoMode for every tab, as the page's bridge wrapper has it: on, off, or auto (demo only while the engine has neither topics
 * nor articles). In demo mode [call] answers from [DemoFeed] except [DEMO_EXEMPT], and no link is opened.
 */
class DemoHost(private val real: AppHost, private val zone: TimeZone = TimeZone.currentSystemDefault()) : AppHost by real {
    var on by mutableStateOf(false)
        private set

    /** Bumped by [setMode]: a screen keyed on it reads everything again. */
    var generation by mutableIntStateOf(0)
        private set

    private var resolved: Boolean? = null
    private var reason = ""
    private var refreshing = false
    private val feed by lazy { DemoFeed(real::now, zone) }

    /** The stored mode or the engine may have changed: the next call decides again. */
    fun forget() { resolved = null }

    override suspend fun demo(): Boolean = resolved ?: when (real.stored(FeedKeys.DEMO)) {
        "on" -> true
        "off" -> false
        else -> probe()
    }.also {
        resolved = it
        on = it
    }

    /** Auto: demo only when both are genuinely empty; [reason] says what was found. */
    private suspend fun probe(): Boolean {
        val topics = count("topics")
        val articles = count("articles", "", FEED_PAGE.toString())
        reason = listOfNotNull("$topics topics".takeIf { topics > 0 }, "$articles articles".takeIf { articles > 0 })
            .joinToString(", ").ifEmpty { "no topics, no articles" }
        return topics == 0 && articles == 0
    }

    private suspend fun count(method: String, vararg args: String): Int =
        (runCatching { bridgeAnswer(real.call(method, *args)) }.getOrNull() as? JsonArray)?.size ?: 0

    /** The line under the mode switch in Configs. */
    fun status(mode: String): String = when (mode) {
        "on" -> ConfigText.DEMO_ON
        "off" -> ConfigText.DEMO_IS_OFF
        else -> if (reason.isEmpty()) "Auto — checking…" else "Auto → ${if (on) "demo" else "real"} ($reason)"
    }

    suspend fun setMode(mode: String) {
        real.store(FeedKeys.DEMO, mode)
        forget()
        demo()
        generation++
    }

    override suspend fun call(method: String, vararg args: String): String {
        if (method !in DEMO_EXEMPT) return if (demo()) feed.call(method, *args) else real.call(method, *args)
        val answer = real.call(method, *args)
        if (method == "refresh") refreshing = true
        // a settled run is when real data may have landed: auto decides again
        if (method == "refreshStatus" && runCatching { !refreshStateOf(answer).running }.getOrDefault(false)) {
            if (refreshing && on) feed.refreshed()
            refreshing = false
            forget()
        }
        return answer
    }

    /** Demo articles are not real: nothing is opened. */
    override fun openExternal(url: String) { if (!on) real.openExternal(url) }
    override fun share(title: String, url: String) { if (!on) real.share(title, url) }
}

@Composable
fun DemoBanner(dark: Boolean, onOff: () -> Unit) {
    val colors = NewsColors(dark)
    Row(Modifier.fillMaxWidth().background(colors.errorBg).padding(horizontal = 24.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(FeedText.DEMO_BANNER, Modifier.weight(1f), color = colors.errorText, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
        Text(FeedText.DEMO_OFF, Modifier.clickable(onClick = onOff).padding(6.dp), color = colors.text, fontSize = 12.sp, fontWeight = FontWeight.Bold)
    }
}
