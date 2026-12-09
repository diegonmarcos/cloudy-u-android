package com.diegonmarcos.mediacenter.cloud

import com.diegonmarcos.mediacenter.feature_node.presentation.settings.subsettings.ModelMeteredAsk
import com.diegonmarcos.superapp.core.BackgroundNet
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * #2029 (audit B4, left open by #2039): an on-device model download is asked first on a metered or unreadable network;
 * Download now keeps the any-network constraint, Wait for Wi-Fi queues it on UNMETERED, and both screens draw the prompt.
 */
class ModelMeteredAsk2029Test {
    private val root: File = generateSequence(File("").absoluteFile) { it.parentFile }
        .first { File(it, "build.json").isFile && File(it, "app").isDirectory }
    private val k = "app/src/main/kotlin/com/diegonmarcos/mediacenter/"
    private val files = mapOf(
        "vm" to k + "feature_node/presentation/settings/subsettings/SmartFeaturesViewModel.kt",
        "worker" to k + "core/workers/ModelDownloadWorker.kt",
        "manager" to k + "feature_node/presentation/settings/subsettings/AIModelsManagerScreen.kt",
        "setup" to k + "feature_node/presentation/setup/pages/SetupAiModelsPage.kt",
        "strings" to "app/src/main/res/values/strings.xml",
    )
    private fun tree(): Map<String, String> = files.mapValues { File(root, it.value).readText() }

    private fun wiring(t: Map<String, String>): List<String> {
        val bad = mutableListOf<String>()
        fun need(key: String, tok: String) { if (!t.getValue(key).contains(tok)) bad += "$key lacks: $tok" }
        need("vm", "if (ModelMeteredAsk.mustAsk(com.diegonmarcos.superapp.core.BackgroundNet.network(appContext))) _meteredAsk.value = group")
        need("vm", "workManager.downloadModels(group, waitForWifi = !onMobileData)")
        need("worker", "if (waitForWifi) androidx.work.NetworkType.UNMETERED")
        need("manager", "ModelMeteredDialog(viewModel)")
        need("setup", "ModelMeteredDialog(viewModel)")
        for (s in listOf("model_metered_title", "model_metered_text", "model_metered_now", "model_metered_wifi", "model_metered_cancel"))
            need("strings", "<string name=\"$s\">")
        return bad
    }

    @Test fun askedOnlyOffUnmeteredWifi() {
        assertFalse(ModelMeteredAsk.mustAsk(BackgroundNet.Net.UNMETERED))
        assertTrue(ModelMeteredAsk.mustAsk(BackgroundNet.Net.METERED))
        assertTrue("an unreadable or absent network is treated as metered", ModelMeteredAsk.mustAsk(BackgroundNet.Net.NONE))
    }

    @Test fun theWiringHolds() = assertEquals(emptyList<String>(), wiring(tree()))

    @Test fun eachPlantedDefectIsCaught() {
        val base = tree()
        val defects = listOf(
            Triple("vm", "if (ModelMeteredAsk.mustAsk(", "if (false && ModelMeteredAsk.mustAsk("),
            Triple("vm", "waitForWifi = !onMobileData", "waitForWifi = false"),
            Triple("worker", "if (waitForWifi) androidx.work.NetworkType.UNMETERED", "if (false) androidx.work.NetworkType.UNMETERED"),
            Triple("setup", "ModelMeteredDialog(viewModel)", "Unit"),
            Triple("strings", "<string name=\"model_metered_wifi\">", "<string name=\"model_metered_wifiX\">"),
        )
        for ((key, old, new) in defects) {
            assertTrue("anchor $old", base.getValue(key).contains(old))
            val t = base + (key to base.getValue(key).replace(old, new))
            assertTrue("planted defect not caught: $key $old -> $new", wiring(t).isNotEmpty())
        }
    }
}
