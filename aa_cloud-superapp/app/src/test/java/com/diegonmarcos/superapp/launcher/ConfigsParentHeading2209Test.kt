package com.diegonmarcos.superapp.launcher

import android.app.Application
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** #2209 The Setup page prints a parent title (DEVICE, CLOUD) once where it changes, above the group headings, and drops it for pages that declare none. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class ConfigsParentHeading2209Test {
    private fun runs(ids: List<String>, groups: List<String>, parents: List<String>) =
        ConfigsFragment.groups(ids.toTypedArray(), ids.toTypedArray(), IntArray(ids.size), groups.toTypedArray(), Array(ids.size) { "" }, parents.toTypedArray())
            .map { it.headings to it.tiles.map { t -> t.target } }

    @Test fun `a parent heading leads its first group and is not repeated`() {
        val r = runs(listOf("a", "b", "c", "d"), listOf("Apps", "Launcher", "Fleet", "C3"), listOf("Device", "Device", "Cloud", "Cloud"))
        assertEquals(listOf(listOf("Device", "Apps"), listOf("Launcher"), listOf("Cloud", "Fleet"), listOf("C3")), r.map { it.first })
        assertEquals(listOf("a", "b", "c", "d"), r.flatMap { it.second })
    }

    @Test fun `pages with no parent keep exactly the old two level headings`() {
        val r = runs(listOf("a", "b", "c"), listOf("Launcher", "Launcher", "Network"), listOf("", "", ""))
        assertEquals(listOf(listOf("Launcher"), listOf("Network")), r.map { it.first })
    }

    @Test fun `a page without a parent after a parented run ends the parent and reprints its group`() {
        val r = runs(listOf("a", "b"), listOf("C3", "Configs"), listOf("Cloud", ""))
        assertEquals(listOf(listOf("Cloud", "C3"), listOf("Configs")), r.map { it.first })
    }
}
