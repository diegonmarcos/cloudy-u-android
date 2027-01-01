@file:OptIn(kotlin.time.ExperimentalTime::class)

package com.diegonmarcos.cloudsuperintel

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import com.diegonmarcos.fleet.platform.KitUnavailable
import kotlin.time.Clock
import kotlin.time.Instant
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.launch
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.number
import kotlinx.datetime.toLocalDateTime

/* The browser's halves of the shared code's seams (Platform.kt, FeedPlatform.kt, TopicsPlatformSeams.kt). */

internal actual inline fun <T> locked(lock: Any, block: () -> T): T = block()
internal actual fun nowMs(): Long = Clock.System.now().toEpochMilliseconds()
internal actual val ioDispatcher: CoroutineDispatcher get() = Dispatchers.Default

/** Half-up on the number's shortest decimal form, as the phone's String.format rounds it. */
@JsFun("(v) => (Math.sign(v) * Number(Math.round(Number(Math.abs(v) + 'e1')) + 'e-1')).toFixed(1)")
private external fun jsOneDecimal(v: Double): String
internal actual fun oneDecimal(v: Double): String = jsOneDecimal(v)

internal actual val bakedSectionsB64: String get() = WebBaked.doc("ui_sections")
internal actual val bakedBottomNav: String get() = WebBaked.doc("ui_bottom_nav")
internal actual val bakedDefaultSection: String get() = WebBaked.doc("ui_default_section")

private val ui = MainScope()

internal actual fun feedLive(sleep: ((Long) -> Unit)?, step: FeedStep): AutoCloseable = pollingFeedLive(ui, step = step)

internal actual fun systemZone(): ViewZone = TimeZone.currentSystemDefault()

private val MONTHS = listOf("January", "February", "March", "April", "May", "June", "July", "August", "September", "October", "November", "December")

private fun local(atMs: Long, zone: ViewZone): LocalDateTime = Instant.fromEpochMilliseconds(atMs).toLocalDateTime(zone as TimeZone)

private fun hourMinute(t: LocalDateTime): String = "${t.hour.toString().padStart(2, '0')}:${t.minute.toString().padStart(2, '0')}"

/** The words of TopicsViewTime.kt (the phone's): HH:mm today, "MMM d" this year, "d MMM yyyy" before; blank for 0. */
internal actual fun chipTime(atMs: Long, nowMs: Long, zone: ViewZone): String {
    if (atMs <= 0L) return ""
    val at = local(atMs, zone)
    val now = local(nowMs, zone)
    val month = MONTHS[at.month.number - 1].take(3)
    return when {
        at.date == now.date -> hourMinute(at)
        at.year == now.year -> "$month ${at.day}"
        else -> "${at.day} $month ${at.year}"
    }
}

internal actual fun chipDay(atMs: Long, nowMs: Long, zone: ViewZone, today: String): String {
    val at = local(atMs, zone)
    val now = local(nowMs, zone)
    val month = MONTHS[at.month.number - 1]
    return when {
        at.date == now.date -> today
        at.year == now.year -> "$month ${at.day}"
        else -> "$month ${at.day}, ${at.year}"
    }
}

internal actual fun clockTime(atMs: Long, zone: ViewZone): String = hourMinute(local(atMs, zone))

/** No other app opens a row in the page. */
internal actual fun askedRow(): AskedRow? = null
internal actual fun clearAskedRow() {}

/** A browser has no system Back for a page's inner screens: they close with their own back arrow. */
@Composable
internal actual fun PlatformBackHandler(enabled: Boolean, onBack: () -> Unit) {}

@Composable
internal actual fun PlatformChatRow(
    name: String, avatar: String, avatarColor: Color, time: String, line: String, unread: Int, onClick: () -> Unit,
    modifier: Modifier, topicLine: String, badgeModifier: Modifier,
) = com.diegonmarcos.superapp.uikit.KitChatRow(
    name = name, avatar = avatar, avatarColor = avatarColor, time = time, line = line, unread = unread,
    onClick = onClick, modifier = modifier, topicLine = topicLine, badgeModifier = badgeModifier,
)

internal actual fun decodeImage(bytes: ByteArray, max: Int): ImageBitmap? = runCatching {
    val full = org.jetbrains.skia.Image.makeFromEncoded(bytes).toComposeImageBitmap()
    val longest = maxOf(full.width, full.height)
    if (longest <= max) return@runCatching full
    val size = IntSize(maxOf(1, full.width * max / longest), maxOf(1, full.height * max / longest))
    ImageBitmap(size.width, size.height).also { Canvas(it).drawImageRect(full, IntOffset.Zero, IntSize(full.width, full.height), IntOffset.Zero, size, Paint()) }
}.getOrNull()

@Composable
internal actual fun PlatformMediaPlayer(file: ChatFile, bytes: ByteArray, audio: Boolean, failed: String) =
    com.diegonmarcos.cloudsuperintel.ui.KitHost { KitUnavailable(file.name, WebBaked.notice("media")) }

/** The device link's QR code is drawn on the phone only. */
internal actual fun qrImage(text: String): ImageBitmap? = null

internal actual fun postToUi(block: () -> Unit) { ui.launch { block() } }
