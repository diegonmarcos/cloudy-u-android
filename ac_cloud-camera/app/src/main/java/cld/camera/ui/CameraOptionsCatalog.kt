package cld.camera.ui

import android.content.res.Resources
import androidx.compose.ui.platform.ComposeView
import cld.camera.R
import cld.camera.shared.ChromeRotation
import cld.camera.shared.OptionIcon
import cld.camera.shared.showOptionBar
import org.xmlpull.v1.XmlPullParser

/** #2319 res/xml/camera_options.xml: the camera option categories, their options and the zoom presets. */
data class CameraOption(val name: String, val action: String?, val reason: String?, val builtin: String?)

data class CameraOptionCategory(
    val id: String, val title: String, val short: String, val icon: Int, val options: List<CameraOption>,
    /** #2433 the build.json::ui section whose pages this tool shows as a page strip. */
    val pages: String? = null,
)

data class CameraOptionsCatalog(val categories: List<CameraOptionCategory>, val zoomPresets: List<Float>) {
    companion object {
        fun load(resources: Resources): CameraOptionsCatalog {
            val categories = mutableListOf<CameraOptionCategory>()
            var options = mutableListOf<CameraOption>()
            val presets = mutableListOf<Float>()
            resources.getXml(R.xml.camera_options).use { xml ->
                var event = xml.next()
                while (event != XmlPullParser.END_DOCUMENT) {
                    if (event == XmlPullParser.START_TAG) {
                        fun attr(name: String): String? = xml.getAttributeValue(null, name)
                        when (xml.name) {
                            "zoom" -> presets.add(attr("preset")!!.toFloat())
                            "category" -> {
                                options = mutableListOf()
                                categories.add(CameraOptionCategory(
                                    attr("id")!!, attr("title")!!, attr("short")!!,
                                    xml.getAttributeResourceValue(null, "icon", 0), options, attr("pages"),
                                ))
                            }
                            "option" -> options.add(
                                CameraOption(attr("name")!!, attr("action"), attr("reason"), attr("builtin"))
                            )
                        }
                    }
                    event = xml.next()
                }
            }
            return CameraOptionsCatalog(categories, presets)
        }
    }
}

/** One icon per declared category, in declared order (shared OptionBar). */
fun buildCameraOptionsRow(row: ComposeView, catalog: CameraOptionsCatalog, rotation: ChromeRotation, onPick: (CameraOptionCategory) -> Unit) {
    row.showOptionBar(
        catalog.categories.map { OptionIcon(it.id, it.title, it.short) }, catalog.categories.map { it.icon }, rotation,
    ) { onPick(catalog.categories[it]) }
}
