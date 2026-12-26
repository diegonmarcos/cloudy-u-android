package com.diegonmarcos.superapp.devcontrol

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * #2209 P2 The SuperApp's own Logcat Fleet classes were swapped for libs:fleetconfigs-logcat: the page hosts the lib's FleetLogcatScreen and keeps every capability
 * the old copy had (the picker, the fleet shortcut, Load, Copy | Export | Share | Post c3-api, the reader that falls back to the shell channel, the grant door).
 */
class LogcatFleetSwap2209Test {
    private fun file(rel: String) = listOf("", "app/", "../", "aa_cloud-superapp/").map { File(it + rel) }.first { it.isFile }
    private val host get() = file("src/main/java/com/diegonmarcos/superapp/devcontrol/FleetLogcatHost.kt").readText()
    private val screen get() = listOf("../../ab_cloud-libs-shared/libs/fleetconfigs-logcat", "../ab_cloud-libs-shared/libs/fleetconfigs-logcat", "ab_cloud-libs-shared/libs/fleetconfigs-logcat")
        .map { File("$it/src/main/java/com/diegonmarcos/superapp/fleetlogcat/FleetLogcatScreen.kt") }.first { it.isFile }.readText()

    @Test fun `the old copy is gone and the page is routed to the host`() {
        assertFalse(File("src/main/java/com/diegonmarcos/superapp/devcontrol/FleetLogcatFragment.kt").exists() || File("app/src/main/java/com/diegonmarcos/superapp/devcontrol/FleetLogcatFragment.kt").exists())
        val pages = file("src/main/java/com/diegonmarcos/superapp/launcher/SectionPages.kt").readText()
        assertTrue(pages.contains("pageId == \"logcat-fleet\"") && pages.contains("FleetLogcatHostFragment.newInstance()"))
        val model = file("src/commonMain/kotlin/com/diegonmarcos/superapp/devcontrol/LogcatModel.kt").readText()
        assertFalse("the app-side fleet app list moved to the lib", model.contains("object FleetLogcat"))
    }

    @Test fun `the host hands the lib screen the SuperApp's reader, grant door, post and export`() {
        for (need in listOf("FleetLogcatScreen(", "reader = SuperAppLogcatReader", "onGrant = { openPerms(ctx) }", "onPost = { body -> post(body) }", "onExport = log::export",
            "page:config/perms", "LogUpload.post(BuildConfig.LOG_INGEST_URL", "AboutLogcat.read(ctx, scopeUid, errorsOnly)")) assertTrue(need, host.contains(need))
    }

    @Test fun `the reader keeps the READ_LOGS in-process path and the shell-channel fallback of the old copy`() {
        assertTrue(host.contains("AboutLogcat.holdsReadLogs(ctx)") && host.contains("AdbReadiness.state.value"))
        // the scopes of the lib's reader contract are AboutLogcat's own values, so they pass straight through
        assertTrue(AboutLogcat.SCOPE_THIS_APP == com.diegonmarcos.superapp.fleetlogcat.FleetLogcatReader.SCOPE_THIS_APP)
        assertTrue(AboutLogcat.SCOPE_ALL_APPS == com.diegonmarcos.superapp.fleetlogcat.FleetLogcatReader.SCOPE_ALL_APPS)
    }

    @Test fun `every capability of the old page is still drawn by the lib screen`() {
        for (need in listOf("logfleet:pick", "logfleet:fleet", "logfleet:this", "logfleet:none", "logfleet:view:", "logfleet:act:load", "logfleet:act:copy", "logfleet:act:export",
            "logfleet:act:share", "logfleet:act:post", "logfleet:grant", "logfleet:reader", "Checkbox(", "Errors")) assertTrue(need, screen.contains(need))
    }

    @Test fun `the SuperApp keeps a link to Cloud C3 Obsv Logs and depends on the lib`() {
        val bj = file("build.json").readText()
        assertTrue(bj.contains("extapp:cloud-c3#page:ops/obs_logcat"))
        assertTrue(file("app/build.gradle").readText().contains("implementation project(':libs:fleetconfigs-logcat')"))
    }
}
