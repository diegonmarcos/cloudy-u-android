package com.diegonmarcos.cloudnav.configs

import kotlin.test.Test
import kotlin.test.assertEquals

/** The Cache page's size words, the same as the APK's "%.2f" / "%.1f" wrote them. */
class NavConfigPagesTest {
    @Test fun sizeWords() {
        assertEquals("0 B", CacheFormat.size(0))
        assertEquals("1023 B", CacheFormat.size(1023))
        assertEquals("1.0 KiB", CacheFormat.size(1024))
        assertEquals("1.50 MiB", CacheFormat.size(1_572_864))
        assertEquals("2.00 GiB", CacheFormat.size(2L * 1_073_741_824))
        assertEquals(CacheSizes(0L, 0L, 0L), CacheSizes())
    }

    @Test fun testTagsAreTheOnesTheAppTestsDrive() {
        assertEquals("cache:maplibre:value", CacheTags.value(CacheTags.MAPLIBRE))
        assertEquals("cache:app:clear", CacheTags.clear(CacheTags.APP))
        assertEquals("layers:terrain:label", LayersTags.label(LayersTags.TERRAIN))
        assertEquals("update:check", UpdateTags.CHECK)
    }
}
