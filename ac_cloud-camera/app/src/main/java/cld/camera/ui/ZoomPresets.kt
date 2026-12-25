package cld.camera.ui

import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.widget.LinearLayout
import android.widget.TextView
import kotlin.math.abs

/** #2319 the zoom preset buttons below the camera box. The presets are declared in res/xml/camera_options.xml. */
object ZoomPresets {
    /** A lens that reports 0.999 or 1.99 still has its 1x / 2x. */
    const val TOLERANCE = 0.05f

    fun label(preset: Float): String =
        (if (preset == preset.toInt().toFloat()) preset.toInt().toString() else preset.toString()) + "x"

    fun supported(preset: Float, min: Float, max: Float): Boolean =
        preset >= min - TOLERANCE && preset <= max + TOLERANCE

    fun clamp(preset: Float, min: Float, max: Float): Float = preset.coerceIn(min, max)

    /** The preset the camera sits on, or none while a pinch is between two of them. */
    fun active(ratio: Float, presets: List<Float>): Float? = presets.firstOrNull { abs(it - ratio) <= TOLERANCE }
}

class ZoomPresetRow(private val row: LinearLayout, private val presets: List<Float>, onPick: (Float) -> Unit) {
    private var min = 1f
    private var max = 1f

    val buttons: List<TextView>

    init {
        val dp = row.resources.displayMetrics.density
        row.removeAllViews()
        buttons = presets.map { preset ->
            TextView(row.context).apply {
                text = ZoomPresets.label(preset)
                contentDescription = "Zoom ${ZoomPresets.label(preset)}"
                gravity = Gravity.CENTER
                textSize = 13f
                typeface = Typeface.DEFAULT_BOLD
                setTextColor(Color.WHITE)
                background = GradientDrawable().apply {
                    cornerRadius = 16 * dp
                    setColor(0x99000000.toInt())
                }
                isEnabled = false
                alpha = DISABLED_ALPHA
                setOnClickListener { onPick(ZoomPresets.clamp(preset, min, max)) }
                row.addView(this, LinearLayout.LayoutParams((44 * dp).toInt(), (32 * dp).toInt()).apply {
                    marginStart = (3 * dp).toInt()
                    marginEnd = (3 * dp).toInt()
                })
            }
        }
    }

    /** Follows the camera's ZoomState, so pinch, the zoom bar and the keys keep the highlight true. */
    fun update(ratio: Float, minRatio: Float, maxRatio: Float) {
        min = minRatio
        max = maxRatio
        val current = ZoomPresets.active(ratio, presets)
        presets.zip(buttons).forEach { (preset, button) ->
            val supported = ZoomPresets.supported(preset, min, max)
            button.isEnabled = supported
            button.alpha = if (supported) 1f else DISABLED_ALPHA
            button.isSelected = supported && preset == current
            button.setTextColor(if (button.isSelected) Color.YELLOW else Color.WHITE)
        }
    }

    companion object {
        private const val DISABLED_ALPHA = 0.35f
    }
}
