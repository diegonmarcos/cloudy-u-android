package android.widget

import android.content.Context
import com.diegonmarcos.fleet.shim.ShimHost

/** #2216 S3 android.widget.Toast for the browser: the text goes to the generated host's snackbar (the page's one message line). */
class Toast private constructor(private val text: CharSequence) {
    fun show() = ShimHost.toast(text.toString())
    fun cancel() {}

    companion object {
        const val LENGTH_SHORT = 0
        const val LENGTH_LONG = 1
        fun makeText(context: Context?, text: CharSequence, duration: Int): Toast = Toast(text)
        fun makeText(context: Context, resId: Int, duration: Int): Toast = Toast(context.getString(resId))
    }
}
