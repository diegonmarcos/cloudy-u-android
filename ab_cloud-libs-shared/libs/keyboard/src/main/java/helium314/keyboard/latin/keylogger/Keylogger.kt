// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.latin.keylogger

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.view.inputmethod.EditorInfo
import helium314.keyboard.latin.utils.prefs
import java.io.File
import java.util.concurrent.Executors

/**
 * #1991 Keylogger (Textboards > Keylogger): every text the keyboard commits, with its time and the app it went into, kept for 7 DAYS
 * (rolling; older entries are purged automatically) in a store sealed by an Android Keystore key. Passwords are recorded too, on the
 * owner's own request. LOCAL ONLY: no network, no logcat, no export; the page shows it, "Clear now" erases it. Never print an entry.
 */
object Keylogger {
    const val PREF_ENABLED = "keylogger_enabled"
    const val DEFAULT_ENABLED = true
    private const val FILE = "keylogger/log.bin"
    private const val IDLE_MS = 3_000L

    private val buffer = KeylogBuffer()
    private val io = Executors.newSingleThreadExecutor()
    private val ui = Handler(Looper.getMainLooper())
    @Volatile private var store: KeylogStore? = null
    private var appContext: Context? = null
    private val idleFlush = Runnable { flush() }

    private fun storeFor(ctx: Context): KeylogStore = store ?: synchronized(this) {
        store ?: KeylogStore(File(ctx.applicationContext.filesDir, FILE), KeystoreCipher()).also { store = it; appContext = ctx.applicationContext }
    }

    fun isEnabled(ctx: Context) = ctx.prefs().getBoolean(PREF_ENABLED, DEFAULT_ENABLED)

    /** Called with every committed text. Silent on any failure: the keyboard must never break, or say what it saw, because of this. */
    @JvmStatic fun record(ctx: Context, text: CharSequence?, info: EditorInfo?) {
        if (text.isNullOrEmpty()) return
        runCatching {
            if (!isEnabled(ctx)) return
            storeFor(ctx)
            val done = buffer.add(text, info?.packageName ?: "", System.currentTimeMillis())
            write(done)
            ui.removeCallbacks(idleFlush); ui.postDelayed(idleFlush, IDLE_MS)
        }
    }

    /** Writes whatever is pending (the idle timer, the end of the field, the page opening). */
    @JvmStatic fun flush() { runCatching { write(buffer.drain()) } }

    private fun write(entries: List<KeylogEntry>) {
        val s = store ?: return
        if (entries.isEmpty()) return
        io.execute { runCatching { s.append(entries, System.currentTimeMillis()) } }
    }

    /** The live entries, newest first (purged first). Blocking disk + Keystore work: call off the main thread. */
    fun entries(ctx: Context): List<KeylogEntry> = runCatching { flush(); storeFor(ctx).load(System.currentTimeMillis()) }.getOrDefault(emptyList())

    /** "Clear now". */
    fun clearNow(ctx: Context) { runCatching { buffer.drain(); storeFor(ctx).clear() } }

    /** The 7-day purge on its own (the keyboard starting calls it). */
    fun purgeNow(ctx: Context) { io.execute { runCatching { storeFor(ctx).purge(System.currentTimeMillis()) } } }
}
