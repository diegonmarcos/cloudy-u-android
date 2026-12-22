package com.diegonmarcos.superapp.bottomnav

/** The island's test tags, for a HOST's tests that measure the island it configured. */
public object BottomNavTags {
    public const val ISLAND: String = TAG_ISLAND
    public fun item(id: String): String = itemTag(id)
    public fun icon(id: String): String = iconTag(id)
    public fun label(id: String): String = labelTag(id)
}
