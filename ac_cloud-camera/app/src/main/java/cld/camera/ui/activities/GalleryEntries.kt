package cld.camera.ui.activities

import android.content.Context
import cld.camera.R
import cld.camera.shared.GalleryAction
import cld.camera.shared.GalleryEntry

/** The phone's gallery offers every declared action, each under the name and picture its menu had. */
fun galleryEntries(context: Context): List<GalleryEntry> = GalleryAction.entries.map { action ->
    val (label, icon) = when (action) {
        GalleryAction.EDIT -> R.string.edit to R.drawable.edit
        GalleryAction.DELETE -> R.string.delete_file to R.drawable.delete
        GalleryAction.INFO -> R.string.file_info to R.drawable.info
        GalleryAction.SHARE -> R.string.share_media to R.drawable.share_white
        GalleryAction.EDIT_WITH -> R.string.edit_with to 0
        GalleryAction.SCAN_CONTENTS -> R.string.scan_contents to 0
    }
    GalleryEntry(action, context.getString(label), icon)
}
