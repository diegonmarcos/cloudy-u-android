/*
 * SPDX-FileCopyrightText: 2023-2026 IacobIacob01
 * SPDX-License-Identifier: Apache-2.0
 */

package com.diegonmarcos.mediacenter.feature_node.presentation.settings.subsettings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.WorkQuery
import com.diegonmarcos.mediacenter.core.ml.DownloadInfo
import com.diegonmarcos.mediacenter.core.ml.ModelFileInfo
import com.diegonmarcos.mediacenter.core.ml.ModelGroup
import com.diegonmarcos.mediacenter.core.ml.ModelManager
import com.diegonmarcos.mediacenter.core.ml.ModelStatus
import com.diegonmarcos.mediacenter.core.workers.cancelModelDownload
import com.diegonmarcos.mediacenter.core.workers.downloadModels
import com.diegonmarcos.mediacenter.core.workers.forceMetadataCollect
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class SmartFeaturesViewModel @Inject constructor(
    private val modelManager: ModelManager,
    private val workManager: WorkManager,
    @dagger.hilt.android.qualifiers.ApplicationContext private val appContext: android.content.Context,
) : ViewModel() {

    /** #2029 the group whose download waits for the user's answer to the metered prompt (null = no prompt). */
    private val _meteredAsk = kotlinx.coroutines.flow.MutableStateFlow<ModelGroup?>(null)
    val meteredAsk: StateFlow<ModelGroup?> = _meteredAsk

    /** The answer: [onMobileData] true = download now on this network, false = wait for unmetered Wi-Fi; nothing when no prompt. */
    fun answerMetered(onMobileData: Boolean) {
        val group = _meteredAsk.value ?: return
        _meteredAsk.value = null
        workManager.downloadModels(group, waitForWifi = !onMobileData)
    }

    fun dismissMetered() { _meteredAsk.value = null }

    // Per-group observable state. UI screens pass the relevant [ModelGroup] (SEARCH for smart
    // search + categories, CUTOUT for subject cutout) so each feature is managed independently.
    fun modelStatus(group: ModelGroup): StateFlow<ModelStatus> = modelManager.status(group)
    fun downloadProgress(group: ModelGroup): StateFlow<Float> = modelManager.downloadProgress(group)
    fun errorMessage(group: ModelGroup): StateFlow<String?> = modelManager.errorMessage(group)
    fun downloadInfo(group: ModelGroup): StateFlow<DownloadInfo> = modelManager.downloadInfo(group)

    fun installedSize(group: ModelGroup): Long = modelManager.getInstalledSize(group)

    suspend fun getFileInfos(group: ModelGroup): List<ModelFileInfo> = modelManager.getFileInfos(group)

    val hasInternetPermission: Boolean get() = modelManager.hasInternetPermission
    val areAiFeaturesAvailable: Boolean get() = modelManager.areAiFeaturesAvailable

    val isMetadataWorkerRunning: StateFlow<Boolean> = workManager.getWorkInfosFlow(
        WorkQuery.fromUniqueWorkNames("MetadataCollection")
    ).map { infos ->
        infos.any { it.state == WorkInfo.State.RUNNING || it.state == WorkInfo.State.ENQUEUED }
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = false
    )

    val metadataProgress: StateFlow<Int> = workManager.getWorkInfosFlow(
        WorkQuery.fromUniqueWorkNames("MetadataCollection")
    ).map { infos ->
        infos.firstOrNull { it.state == WorkInfo.State.RUNNING }
            ?.progress?.getInt("progress", -1) ?: -1
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = -1
    )

    fun downloadModels(group: ModelGroup) {
        if (!modelManager.hasInternetPermission) return
        // #2029 an on-device model is a large download: on a metered (or unknown) network the user is asked first
        if (ModelMeteredAsk.mustAsk(com.diegonmarcos.superapp.core.BackgroundNet.network(appContext))) _meteredAsk.value = group
        else workManager.downloadModels(group)
    }

    fun cancelDownload(group: ModelGroup) {
        workManager.cancelModelDownload(group)
        viewModelScope.launch {
            modelManager.deleteModels(group)
        }
    }

    fun deleteModels(group: ModelGroup) {
        viewModelScope.launch {
            modelManager.deleteModels(group)
        }
    }

    fun refreshMetadata() {
        workManager.forceMetadataCollect()
    }
}
