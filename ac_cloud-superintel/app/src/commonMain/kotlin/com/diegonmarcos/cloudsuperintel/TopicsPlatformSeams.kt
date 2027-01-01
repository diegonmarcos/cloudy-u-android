package com.diegonmarcos.cloudsuperintel

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap

/* The platform seams of the shared Topics screen: Android's halves are src/main (TopicsPlatformAndroid.kt). */

/** The device's time zone as the platform types it (java.time.ZoneId on Android); the screen only passes it through. */
typealias ViewZone = Any

internal expect fun systemZone(): ViewZone

/** A row's time, a day chip over the messages, and a bubble's HH:mm, all in [zone]. */
internal expect fun chipTime(atMs: Long, nowMs: Long, zone: ViewZone): String
internal expect fun chipDay(atMs: Long, nowMs: Long, zone: ViewZone, today: String): String
internal expect fun clockTime(atMs: Long, zone: ViewZone): String

/** The row another app asked the Topics list to open (SiOpen.row), as observable state; cleared once opened. */
internal data class AskedRow(val key: String, val topic: String?)

internal expect fun askedRow(): AskedRow?
internal expect fun clearAskedRow()

@Composable
internal expect fun PlatformBackHandler(enabled: Boolean, onBack: () -> Unit)

/** The fleet's one chat row (libs:ui-kit KitChatRow, #2093). */
@Composable
internal expect fun PlatformChatRow(
    name: String, avatar: String, avatarColor: Color, time: String, line: String, unread: Int, onClick: () -> Unit,
    modifier: Modifier, topicLine: String, badgeModifier: Modifier,
)

/** An image decoded with its longest side near [max]; null when it is not an image. */
internal expect fun decodeImage(bytes: ByteArray, max: Int): ImageBitmap?

/** The in-app player of a video or audio attachment; [failed] is shown when it cannot be played. */
@Composable
internal expect fun PlatformMediaPlayer(file: ChatFile, bytes: ByteArray, audio: Boolean, failed: String)

/** The QR code of the device link code. */
internal expect fun qrImage(text: String): ImageBitmap?

/** Runs [block] on the UI thread. */
internal expect fun postToUi(block: () -> Unit)
