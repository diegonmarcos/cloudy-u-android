package cld.camera.shared

import android.content.Context
import android.view.View
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.painter.BitmapPainter
import androidx.compose.ui.platform.ComposeView
import androidx.core.graphics.drawable.toBitmap

/** [VideoChrome] as the view over the phone's VideoView; the pictures are the system's media ones. */
fun videoChromeView(
    context: Context, state: VideoChromeState, control: VideoControl, play: String, pause: String, rewind: String, forward: String,
    shade: Int, events: VideoEvents,
): View {
    fun icon(id: Int) = BitmapPainter(context.getDrawable(id)!!.toBitmap().asImageBitmap())
    val words = VideoWords(
        play, pause, rewind, forward, icon(android.R.drawable.ic_media_play), icon(android.R.drawable.ic_media_pause),
        icon(android.R.drawable.ic_media_rew), icon(android.R.drawable.ic_media_ff),
    )
    return ComposeView(context).apply {
        setContent { MaterialTheme(darkColorScheme()) { VideoChrome(state, control, words, Color(shade), events) } }
    }
}
