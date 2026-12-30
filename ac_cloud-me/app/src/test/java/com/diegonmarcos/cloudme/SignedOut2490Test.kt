package com.diegonmarcos.cloudme

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** #2490 the web page's signed-out pages against the APK: each gated fragment is one the app draws and a declared page holds. */
class SignedOut2490Test {
    private val screen = File("src/main/java/com/diegonmarcos/cloudme/SectionScreen.kt").readText()
    private val pages = File("../data/ui").walkTopDown().filter { it.extension == "json" }.map { it.readText() }.toList()
    private val build = File("build.gradle").readText()

    @Test fun everyGatedFragmentIsAnAndroidScreen() {
        SIGNED_OUT_FRAGMENTS.keys.forEach { assertTrue("$it is no fragment of the APK", screen.contains("\"$it\" ->")) }
    }

    @Test fun everyGatedFragmentIsDeclaredByAPage() {
        SIGNED_OUT_FRAGMENTS.keys.forEach { id ->
            // a page file declares it, or the build writes it into a vault row's page
            val declared = pages.any { Regex("\"id\"\\s*:\\s*\"$id\"").containsMatchIn(it) } || build.contains("id: '$id'")
            assertTrue("no page declares $id", declared)
        }
    }
}
