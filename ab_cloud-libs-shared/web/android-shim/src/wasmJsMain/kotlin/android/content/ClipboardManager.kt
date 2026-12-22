package android.content

import com.diegonmarcos.fleet.platform.FleetPlatform

/** #2216 S3 android.content.ClipData / ClipboardManager for the browser: the async clipboard through PlatformActions.copy. */
class ClipData private constructor(val label: CharSequence, val text: CharSequence) {
    class Item(val text: CharSequence)
    fun getItemAt(i: Int): Item = Item(text)
    val itemCount: Int get() = 1

    companion object {
        fun newPlainText(label: CharSequence?, text: CharSequence?): ClipData = ClipData(label ?: "", text ?: "")
    }
}

object ClipboardManager {
    private var last: ClipData? = null
    fun setPrimaryClip(clip: ClipData) { last = clip; FleetPlatform.current.actions.copy(clip.label.toString(), clip.text.toString()) }
    /** The browser does not let a page read the clipboard without a prompt: the last clip this page set. */
    val primaryClip: ClipData? get() = last
    fun hasPrimaryClip(): Boolean = last != null
}
