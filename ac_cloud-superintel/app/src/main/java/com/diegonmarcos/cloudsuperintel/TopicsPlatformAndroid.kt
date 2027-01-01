package com.diegonmarcos.cloudsuperintel

import android.os.Handler
import android.os.Looper
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

internal actual fun systemZone(): ViewZone = ZoneId.systemDefault()
internal actual fun chipTime(atMs: Long, nowMs: Long, zone: ViewZone): String = TopicsView.timeLabel(atMs, nowMs, zone as ZoneId)
internal actual fun chipDay(atMs: Long, nowMs: Long, zone: ViewZone, today: String): String = TopicsView.dayLabel(atMs, nowMs, zone as ZoneId, today = today)
internal actual fun clockTime(atMs: Long, zone: ViewZone): String = DateTimeFormatter.ofPattern("HH:mm").format(Instant.ofEpochMilli(atMs).atZone(zone as ZoneId))

internal actual fun askedRow(): AskedRow? = SiOpen.row?.let { AskedRow(it.key, it.topic) }
internal actual fun clearAskedRow() { SiOpen.row = null }

@Composable
internal actual fun PlatformBackHandler(enabled: Boolean, onBack: () -> Unit) = BackHandler(enabled, onBack)

@Composable
internal actual fun PlatformChatRow(
    name: String, avatar: String, avatarColor: Color, time: String, line: String, unread: Int, onClick: () -> Unit,
    modifier: Modifier, topicLine: String, badgeModifier: Modifier,
) = com.diegonmarcos.superapp.uikit.KitChatRow(
    name = name, avatar = avatar, avatarColor = avatarColor, time = time, line = line, unread = unread,
    onClick = onClick, modifier = modifier, topicLine = topicLine, badgeModifier = badgeModifier,
)

internal actual fun decodeImage(bytes: ByteArray, max: Int): ImageBitmap? = TopicsMedia.decode(bytes, max)?.asImageBitmap()

@Composable
internal actual fun PlatformMediaPlayer(file: ChatFile, bytes: ByteArray, audio: Boolean, failed: String) {
    val ctx = LocalContext.current
    val cached = remember(bytes) { TopicsMedia.cacheFile(ctx, file, bytes) }
    if (cached == null) Text(failed, color = Color.White)
    else AndroidView({ c ->
        android.widget.VideoView(c).apply {
            setMediaController(android.widget.MediaController(c).also { it.setAnchorView(this) })
            setVideoPath(cached.path); setOnPreparedListener { it.start() }
        }
    }, Modifier.fillMaxWidth().height(if (audio) 120.dp else 360.dp), onRelease = { it.stopPlayback() })
}

internal actual fun qrImage(text: String): ImageBitmap? = TopicsQr.bitmap(text)?.asImageBitmap()

internal actual fun postToUi(block: () -> Unit) { Handler(Looper.getMainLooper()).post(block) }
