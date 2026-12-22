package android.content

import android.net.Uri
import android.os.Bundle

/** #2216 S3 android.content.Intent for the browser: the data Context.startActivity reads (action, data, type, extras). */
class Intent(var action: String? = null, var data: Uri? = null) {
    var type: String? = null
    private val extras = Bundle()
    var flags: Int = 0
        private set
    /** The package a pinned intent names (`setPackage`): the browser resolves no package, so a pinned custom action is a phone action. */
    var `package`: String? = null
        private set

    fun setAction(a: String?): Intent = apply { action = a }
    fun setData(u: Uri?): Intent = apply { data = u }
    fun setType(t: String?): Intent = apply { type = t }
    fun setPackage(p: String?): Intent = apply { `package` = p }
    fun setDataAndType(u: Uri?, t: String?): Intent = apply { data = u; type = t }
    fun addFlags(f: Int): Intent = apply { flags = flags or f }
    fun setFlags(f: Int): Intent = apply { flags = f }
    fun putExtra(name: String, value: String?): Intent = apply { extras.putString(name, value) }
    fun putExtra(name: String, value: Int): Intent = apply { extras.putInt(name, value) }
    fun putExtra(name: String, value: Long): Intent = apply { extras.putLong(name, value) }
    fun putExtra(name: String, value: Boolean): Intent = apply { extras.putBoolean(name, value) }
    fun putExtra(name: String, value: Intent): Intent = apply { extras.putAny(name, value) }
    fun putExtra(name: String, value: Uri): Intent = apply { extras.putAny(name, value) }
    fun getStringExtra(name: String): String? = extras.getString(name)
    fun getIntExtra(name: String, def: Int): Int = extras.getInt(name, def)
    fun getLongExtra(name: String, def: Long): Long = extras.getLong(name, def)
    fun getBooleanExtra(name: String, def: Boolean): Boolean = extras.getBoolean(name, def)
    fun hasExtra(name: String): Boolean = extras.containsKey(name)

    @Suppress("UNCHECKED_CAST")
    fun <T> getParcelableExtra(name: String): T? = extras.getAny(name) as T?

    override fun toString(): String = "Intent { act=$action${data?.let { " dat=$it" } ?: ""}${type?.let { " typ=$it" } ?: ""} }"

    companion object {
        const val ACTION_VIEW = "android.intent.action.VIEW"
        const val ACTION_SEND = "android.intent.action.SEND"
        const val ACTION_SENDTO = "android.intent.action.SENDTO"
        const val ACTION_DIAL = "android.intent.action.DIAL"
        const val ACTION_CHOOSER = "android.intent.action.CHOOSER"
        const val EXTRA_TEXT = "android.intent.extra.TEXT"
        const val EXTRA_SUBJECT = "android.intent.extra.SUBJECT"
        const val EXTRA_TITLE = "android.intent.extra.TITLE"
        const val EXTRA_INTENT = "android.intent.extra.INTENT"
        const val EXTRA_STREAM = "android.intent.extra.STREAM"
        const val FLAG_ACTIVITY_NEW_TASK = 0x10000000
        const val FLAG_GRANT_READ_URI_PERMISSION = 0x00000001

        fun createChooser(target: Intent, title: CharSequence?): Intent =
            Intent(ACTION_CHOOSER).putExtra(EXTRA_INTENT, target).apply { title?.let { putExtra(EXTRA_TITLE, it.toString()) } }
    }
}
