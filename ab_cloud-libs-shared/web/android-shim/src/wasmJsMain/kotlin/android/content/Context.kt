package android.content

import android.content.res.AssetManager
import android.content.res.Resources
import com.diegonmarcos.fleet.platform.ActionResult
import com.diegonmarcos.fleet.platform.FleetPlatform
import com.diegonmarcos.fleet.platform.MemoryKvStore
import com.diegonmarcos.fleet.shim.ShimHost
import com.diegonmarcos.fleet.shim.ShimResources

/**
 * #2216 S3 android.content.Context for the browser: a light holder of what screen files ask a Context for (strings, the package name, preferences,
 * starting a VIEW or SEND intent, the clipboard, assets). One instance per page ([Context.app]); applicationContext is itself.
 */
open class Context {
    open val packageName: String get() = ShimResources.packageName
    open val applicationContext: Context get() = this
    open val resources: Resources get() = Resources
    open val assets: AssetManager get() = AssetManager

    fun getPackageName(): String = packageName
    fun getApplicationContext(): Context = applicationContext
    fun getResources(): Resources = resources
    fun getAssets(): AssetManager = assets

    fun getString(id: Int): String = ShimResources.string(id)
    fun getString(id: Int, vararg args: Any?): String = ShimResources.format(ShimResources.string(id), args)
    fun getText(id: Int): CharSequence = getString(id)

    open fun getSharedPreferences(name: String, mode: Int): SharedPreferences = ShimPrefs(name)

    /** ACTION_VIEW opens a tab, ACTION_SEND the Web Share API (a chooser is unwrapped); any other action throws like Android with no handler. */
    open fun startActivity(intent: Intent) {
        val i = if (intent.action == Intent.ACTION_CHOOSER) (intent.getParcelableExtra<Intent>(Intent.EXTRA_INTENT) ?: intent) else intent
        val a = FleetPlatform.current.actions
        val r = when (i.action) {
            Intent.ACTION_VIEW -> i.data?.toString()?.let { a.openUrl(it) } ?: ActionResult.Unavailable("no uri")
            Intent.ACTION_SEND -> a.share(i.getStringExtra(Intent.EXTRA_TEXT).orEmpty(), i.getStringExtra(Intent.EXTRA_SUBJECT))
            else -> ActionResult.Unavailable("${i.action} is a phone action")
        }
        if (r is ActionResult.Unavailable) throw ActivityNotFoundException("No Activity found to handle $i (${r.reason})")
    }

    @Suppress("UNCHECKED_CAST")
    open fun <T : Any> getSystemService(cls: kotlin.reflect.KClass<T>): T? = when (cls) {
        ClipboardManager::class -> ClipboardManager as T
        else -> null
    }

    companion object {
        const val MODE_PRIVATE = 0
        const val CLIPBOARD_SERVICE = "clipboard"
        val app: Context = Context()
    }
}

class ActivityNotFoundException(message: String) : RuntimeException(message)

private class ShimPrefs(private val name: String) : SharedPreferences {
    private val store get() = if (FleetPlatform.isInstalled) FleetPlatform.current.kv(name) else fallback.getOrPut(name) { MemoryKvStore() }
    private val listeners = mutableListOf<SharedPreferences.OnSharedPreferenceChangeListener>()

    override fun getString(key: String, defValue: String?): String? = store.getString(key) ?: defValue
    override fun getInt(key: String, defValue: Int): Int = store.getInt(key, defValue)
    override fun getLong(key: String, defValue: Long): Long = store.getLong(key, defValue)
    override fun getFloat(key: String, defValue: Float): Float = store.getString(key)?.toFloatOrNull() ?: defValue
    override fun getBoolean(key: String, defValue: Boolean): Boolean = store.getBoolean(key, defValue)
    override fun getStringSet(key: String, defValues: Set<String>?): Set<String>? =
        store.getString(key)?.let { s -> if (s.isEmpty()) emptySet() else s.split('\u001F').toSet() } ?: defValues
    override fun contains(key: String): Boolean = store.getString(key) != null
    override fun getAll(): Map<String, *> = store.keys().associateWith { store.getString(it) }
    override fun edit(): SharedPreferences.Editor = object : SharedPreferences.Editor {
        private val puts = LinkedHashMap<String, String?>()
        private var clearAll = false
        override fun putString(key: String, value: String?): SharedPreferences.Editor { puts[key] = value; return this }
        override fun putInt(key: String, value: Int): SharedPreferences.Editor { puts[key] = value.toString(); return this }
        override fun putLong(key: String, value: Long): SharedPreferences.Editor { puts[key] = value.toString(); return this }
        override fun putFloat(key: String, value: Float): SharedPreferences.Editor { puts[key] = value.toString(); return this }
        override fun putBoolean(key: String, value: Boolean): SharedPreferences.Editor { puts[key] = value.toString(); return this }
        override fun putStringSet(key: String, values: Set<String>?): SharedPreferences.Editor { puts[key] = values?.joinToString("\u001F"); return this }
        override fun remove(key: String): SharedPreferences.Editor { puts[key] = null; return this }
        override fun clear(): SharedPreferences.Editor { clearAll = true; return this }
        override fun commit(): Boolean { apply(); return true }
        override fun apply() {
            if (clearAll) store.keys().forEach { store.remove(it) }
            for ((k, v) in puts) { if (v == null) store.remove(k) else store.putString(k, v) }
            for (k in puts.keys) listeners.forEach { it.onSharedPreferenceChanged(this@ShimPrefs, k) }
        }
    }
    override fun registerOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener) { listeners += listener }
    override fun unregisterOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener) { listeners -= listener }

    companion object { val fallback = HashMap<String, MemoryKvStore>() }
}
