package com.diegonmarcos.superapp.launcher

/** #2016 A notification action may carry no icon (id 0) or an id this app cannot resolve: painterResource would throw, so fall back to a glyph that exists. */
internal object BadgeActionIcon {
    val FALLBACK = com.diegonmarcos.superapp.R.drawable.ic_info
    fun resolve(ctx: android.content.Context, id: Int): Int {
        if (id == 0) return FALLBACK
        val ok = runCatching { ctx.resources.getResourceTypeName(id) in setOf("drawable", "mipmap") }.getOrDefault(false)
        return if (ok) id else FALLBACK
    }
}
