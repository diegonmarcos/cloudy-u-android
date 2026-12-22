package android.content.res

import com.diegonmarcos.fleet.shim.ShimHost
import com.diegonmarcos.fleet.shim.ShimResources

/** #2216 S3 the parts of android.content.res a screen file names: Resources.getString / getColor / getDimension, and the assets the host preloaded. */
object Resources {
    fun getString(id: Int): String = ShimResources.string(id)
    fun getString(id: Int, vararg args: Any?): String = ShimResources.format(ShimResources.string(id), args)
    fun getStringArray(id: Int): Array<String> = ShimResources.stringArray(id).toTypedArray()
    fun getQuantityString(id: Int, count: Int, vararg args: Any?): String = ShimResources.format(ShimResources.plural(id, count), args)
    fun getColor(id: Int, theme: Any?): Int = ShimResources.color(id).toInt()
    fun getInteger(id: Int): Int = ShimResources.integer(id)
    fun getBoolean(id: Int): Boolean = ShimResources.bool(id)
    fun getResourceEntryName(id: Int): String = ShimResources.name(id)

    class NotFoundException(message: String) : RuntimeException(message)
}

/** The app's packed assets: the host preloads them (debug + main, as the published debug APK packs them); [read] is the browser's open(). */
object AssetManager {
    fun read(name: String): ByteArray = ShimHost.assets[name] ?: throw java.io.IOException("asset $name is not packed in this page")
    fun list(path: String): Array<String> {
        val p = path.trimEnd('/').let { if (it.isEmpty()) "" else "$it/" }
        return ShimHost.assets.keys.filter { it.startsWith(p) }.map { it.removePrefix(p).substringBefore('/') }.distinct().sorted().toTypedArray()
    }
}
