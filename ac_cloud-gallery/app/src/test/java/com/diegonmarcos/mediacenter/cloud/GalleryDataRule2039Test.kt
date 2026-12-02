package com.diegonmarcos.mediacenter.cloud

import androidx.work.NetworkType
import com.diegonmarcos.mediacenter.cloud.offline.OfflineModeManager
import com.diegonmarcos.mediacenter.cloud.sync.CloudOfflineDownloadWorker
import com.diegonmarcos.mediacenter.cloud.ui.offline.OfflineDownloadStatus
import com.diegonmarcos.mediacenter.cloud.ui.offline.OfflineModeUiState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * #2039 (audit #2029 B4) Cloud Gallery's "Available offline" download and cache-on-view on a metered network:
 *  - "Cache on Wi-Fi only" is ON by default, so the pinned download (thumbnail + preview of every asset of an account) waits
 *    for unmetered Wi-Fi and the cache is not filled on mobile data, unless the user turns it off;
 *  - a network the phone cannot describe is metered (fail closed);
 *  - while the download waits, the page says so instead of "Downloading".
 * Upload and metadata sync keep their own rule (Wi-Fi only per account, unchanged).
 */
class GalleryDataRule2039Test {
    @Test fun wifiOnlyIsOnByDefault() {
        assertTrue(OfflineModeManager.DEFAULT_CACHE_WIFI_ONLY)
        assertTrue("the page starts from the same default", OfflineModeUiState().cacheWifiOnly)
    }

    @Test fun pinnedDownloadNeedsUnmeteredWhileWifiOnly() {
        assertEquals(NetworkType.UNMETERED, CloudOfflineDownloadWorker.networkFor(wifiOnly = true))
        assertEquals("the user's own opt-out", NetworkType.CONNECTED, CloudOfflineDownloadWorker.networkFor(wifiOnly = false))
        assertEquals(NetworkType.UNMETERED, CloudOfflineDownloadWorker.networkFor(OfflineModeManager.DEFAULT_CACHE_WIFI_ONLY))
    }

    @Test fun anUnreadableNetworkIsMetered() {
        assertFalse(OfflineModeManager.unmeteredOf(null))
        assertFalse(OfflineModeManager.unmeteredOf(false))
        assertTrue(OfflineModeManager.unmeteredOf(true))
    }

    @Test fun cacheIsNotWrittenOnMeteredByDefault() {
        val wifiOnly = OfflineModeManager.DEFAULT_CACHE_WIFI_ONLY
        assertFalse(OfflineModeManager.writeThrough(cacheOnView = true, offline = false, wifiOnly = wifiOnly, unmetered = false))
        assertTrue(OfflineModeManager.writeThrough(cacheOnView = true, offline = false, wifiOnly = wifiOnly, unmetered = true))
        assertTrue("opted out of Wi-Fi only", OfflineModeManager.writeThrough(cacheOnView = true, offline = false, wifiOnly = false, unmetered = false))
        assertFalse("offline", OfflineModeManager.writeThrough(cacheOnView = true, offline = true, wifiOnly = false, unmetered = true))
        assertFalse("caching off", OfflineModeManager.writeThrough(cacheOnView = false, offline = false, wifiOnly = false, unmetered = true))
    }

    @Test fun thePageSaysWaitingForWifi() {
        assertTrue(OfflineDownloadStatus.waitingForWifi(queued = true, wifiOnly = true, unmetered = false))
        assertFalse("running", OfflineDownloadStatus.waitingForWifi(queued = false, wifiOnly = true, unmetered = false))
        assertFalse("on Wi-Fi it is about to run", OfflineDownloadStatus.waitingForWifi(queued = true, wifiOnly = true, unmetered = true))
        assertFalse("Wi-Fi only off", OfflineDownloadStatus.waitingForWifi(queued = true, wifiOnly = false, unmetered = false))
    }

    /** The wiring the pure rules cannot see: the manager starts fail-closed and reads its prefs with the new default. */
    @Test fun managerIsWiredToTheRule() {
        val src = listOf(File("src/main/kotlin"), File("app/src/main/kotlin"))
            .map { File(it, "com/diegonmarcos/mediacenter/cloud/offline/OfflineModeManager.kt") }.first { it.exists() }.readText()
        assertTrue(src.contains("private val _unmetered = MutableStateFlow(false)"))
        assertTrue(src.contains("@Volatile var unmeteredNow: Boolean = false"))
        assertTrue(src.contains("prefs[KEY_CACHE_WIFI_ONLY] ?: DEFAULT_CACHE_WIFI_ONLY"))
        assertTrue(src.contains("unmeteredOf(caps?.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED))"))
        assertTrue(src.contains("fun shouldWriteThrough(): Boolean = writeThrough(cacheOnViewNow, effectiveOfflineNow, cacheWifiOnlyNow, unmeteredNow)"))
        val es = listOf(File("src/main/res"), File("app/src/main/res")).first { it.exists() }
        for (dir in listOf("values", "values-es-rES")) {
            val x = File(es, "$dir/strings.xml").readText()
            assertTrue(dir, x.contains("name=\"offline_waiting_wifi_line\"") && x.contains("name=\"offline_waiting_wifi_button\""))
        }
    }
}
