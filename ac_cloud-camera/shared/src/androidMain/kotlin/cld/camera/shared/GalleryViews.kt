package cld.camera.shared

import android.content.Context
import android.graphics.Bitmap
import android.view.View
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.painter.BitmapPainter
import androidx.compose.ui.platform.ComposeView
import androidx.core.graphics.drawable.toBitmap

/** An action of the phone's gallery, its picture a drawable of the app (none for one that only has a name). */
class GalleryEntry(val action: GalleryAction, val label: String, val icon: Int = 0)

/** [GalleryToolbar] as the view in the phone's action bar. */
fun galleryToolbarView(context: Context, entries: List<GalleryEntry>, ink: Int, moreLabel: String, onAction: (GalleryAction) -> Unit): View {
    val buttons = entries.map { e ->
        GalleryButton(e.action, e.label, if (e.icon == 0) null else BitmapPainter(context.getDrawable(e.icon)!!.toBitmap().asImageBitmap()))
    }
    // the action bar is dark in both themes, so is the menu under More
    return ComposeView(context).apply {
        setContent { MaterialTheme(darkColorScheme()) { GalleryToolbar(buttons, Color(ink), moreLabel, onAction = onAction) } }
    }
}

/** [DeleteConfirm] as the view the phone's dialog shows; [ink] and [accent] are the dialog theme's colors. */
fun deleteConfirmView(
    context: Context, title: String, description: String, delete: String, cancel: String, ink: Int, accent: Int,
    onDelete: () -> Unit, onCancel: () -> Unit,
): View = ComposeView(context).apply {
    setContent { DeleteConfirm(title, description, delete, cancel, Color(ink), Color(accent), onDelete = onDelete, onCancel = onCancel) }
}

/** The phone's colors of [GalleryScreen], as ARGB. */
class GalleryColors(val background: Int, val shade: Int, val messageField: Int, val messageInk: Int)

/** [GalleryScreen] as the content of the phone's gallery; [slides] is read in composition, so a changing list redraws. */
fun galleryScreenView(
    context: Context, state: GalleryScreenState, slides: () -> List<GallerySlideItem>, preview: String, playVideo: String, playIcon: Int,
    colors: GalleryColors, events: GalleryEvents, load: suspend (String) -> Bitmap?,
): View {
    val words = GalleryWords(preview, playVideo, BitmapPainter(context.getDrawable(playIcon)!!.toBitmap().asImageBitmap()))
    return ComposeView(context).apply {
        setContent {
            MaterialTheme(darkColorScheme()) {
                GalleryScreen(
                    slides(), state, words, Color(colors.background), Color(colors.shade), Color(colors.messageField),
                    Color(colors.messageInk), events,
                ) { load(it)?.asImageBitmap() }
            }
        }
    }
}
