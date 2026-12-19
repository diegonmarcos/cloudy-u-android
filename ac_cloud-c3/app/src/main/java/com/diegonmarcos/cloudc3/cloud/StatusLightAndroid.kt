package com.diegonmarcos.cloudc3.cloud

import android.content.Context
import androidx.core.content.ContextCompat
import com.diegonmarcos.cloudc3.R

/** #2207 the Android half of [StatusLight]: the string table and the colour table. The states, glyphs and [StatusLight.of] are in StatusLight.kt, shared with the wasm page. */
object StatusLightAndroid {
    fun labelRes(state: StatusLight.State): Int = when (state) {
        StatusLight.State.ON -> R.string.status_light_on
        StatusLight.State.OFF -> R.string.status_light_off
        StatusLight.State.UNKNOWN -> R.string.status_light_unknown
        StatusLight.State.UNVERIFIABLE -> R.string.status_light_unverifiable
    }

    fun label(ctx: Context, state: StatusLight.State): String = ctx.getString(labelRes(state))

    /** Glyph and word together — what a row actually prints. */
    fun text(ctx: Context, state: StatusLight.State): String = StatusLight.glyph(state) + " " + label(ctx, state)

    fun colourRes(state: StatusLight.State): Int = when (state) {
        StatusLight.State.ON -> R.color.status_light_on
        StatusLight.State.OFF -> R.color.status_light_off
        StatusLight.State.UNKNOWN -> R.color.status_light_unknown
        StatusLight.State.UNVERIFIABLE -> R.color.status_light_unknown
    }

    fun colour(ctx: Context, state: StatusLight.State): Int = ContextCompat.getColor(ctx, colourRes(state))

    /** What a screen reader says for one row's light. The glyph is deliberately absent:
     *  TalkBack pronounces "●" as "black circle", a description of the decoration. */
    fun description(ctx: Context, rowLabel: String, state: StatusLight.State): String =
        ctx.getString(R.string.status_light_description, rowLabel, label(ctx, state))
}
