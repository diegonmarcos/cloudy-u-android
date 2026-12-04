/*
 * SPDX-FileCopyrightText: 2023-2026 IacobIacob01
 * SPDX-License-Identifier: Apache-2.0
 */

package com.diegonmarcos.mediacenter.cloud.sync

import android.content.Context
import androidx.hilt.work.HiltWorker
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.diegonmarcos.mediacenter.cloud.core.ProviderRegistry
import com.diegonmarcos.mediacenter.cloud.core.ProviderType
import com.diegonmarcos.mediacenter.cloud.core.capabilities.RemoteMediaProvider
import com.diegonmarcos.mediacenter.cloud.core.capabilities.SyncCapableProvider
import com.diegonmarcos.mediacenter.cloud.data.dao.CloudMediaDao
import com.diegonmarcos.mediacenter.cloud.data.dao.CloudServerConfigDao
import com.diegonmarcos.mediacenter.cloud.data.dao.SyncStateDao
import com.diegonmarcos.mediacenter.cloud.data.entity.SyncStateEntity
import com.diegonmarcos.mediacenter.core.util.printDebug
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import kotlinx.coroutines.flow.first
import java.util.concurrent.TimeUnit

@HiltWorker
class CloudSyncWorker @AssistedInject constructor(
    @Assisted context: Context,
    @Assisted workerParams: WorkerParameters,
    private val registry: ProviderRegistry,
    private val configDao: CloudServerConfigDao,
    private val syncStateDao: SyncStateDao,
    private val cloudMediaDao: CloudMediaDao
) : CoroutineWorker(context, workerParams) {

    // #2039 one counted BackgroundNet run of cloud-sync (the network rule is the constraint below and each account's own
    // cellular switch, read in the run as before; the session counts the run in Configs > Cache & Data > Data use)
    override suspend fun doWork(): Result =
        GalleryBackgroundNet.counted(applicationContext, GalleryBackgroundNet.JOB_CLOUD_SYNC, userChoseMetered = true) { work() }

    private suspend fun work(): Result {
        printDebug("CloudSyncWorker: Starting sync...")
        try {
            val configs = configDao.getAll().first()
            for (config in configs) {
                if (!config.isActive || !config.syncEnabled) continue

                // Resolve the provider for THIS specific account (configId), not the first
                // instance of its type — otherwise two accounts of the same provider type
                // (e.g. two Immich servers) would both sync against whichever registered first.
                val provider = registry.getByConfigId(config.id) as? RemoteMediaProvider ?: continue
                if (!provider.isAvailable) continue

                printDebug("CloudSyncWorker: Syncing ${config.providerType.displayName} #${config.id}...")

                val syncProvider = provider as? SyncCapableProvider
                if (syncProvider != null) {
                    val lastSync = syncStateDao.get(
                        config.providerType, config.id
                    )?.lastSyncTimestamp ?: 0L

                    val changedResult = syncProvider.getChangedSince(lastSync)
                    changedResult.onSuccess { changed ->
                        printDebug("CloudSyncWorker: ${changed.size} changes for ${config.providerType.displayName} #${config.id}")
                        // Persist the delta into Room so the unified timeline reflects remote
                        // changes. Previously the changed set was fetched then discarded, which
                        // made the periodic worker a no-op beyond advancing the timestamp.
                        if (changed.isNotEmpty()) {
                            cloudMediaDao.insertAll(changed)
                        }
                    }.onFailure { e ->
                        printDebug("CloudSyncWorker: Sync failed for ${config.providerType.displayName} #${config.id}: ${e.message}")
                    }
                }

                // Update last sync timestamp
                syncStateDao.upsert(
                    SyncStateEntity(
                        providerType = config.providerType,
                        serverConfigId = config.id,
                        lastSyncTimestamp = System.currentTimeMillis()
                    )
                )

                printDebug("CloudSyncWorker: Done syncing ${config.providerType.displayName}")
            }
            return Result.success()
        } catch (e: Exception) {
            printDebug("CloudSyncWorker: Failed: ${e.message}")
            return Result.retry()
        }
    }

    companion object {
        private const val WORK_NAME = "cloud_sync"

        fun schedule(
            workManager: WorkManager,
            intervalMinutes: Long = 60,
            wifiOnly: Boolean = true
        ) {
            val constraints = Constraints.Builder()
                .setRequiredNetworkType(GalleryBackgroundNet.network(GalleryBackgroundNet.JOB_CLOUD_SYNC, userChoseMetered = !wifiOnly))
                .build()

            val request = PeriodicWorkRequestBuilder<CloudSyncWorker>(
                intervalMinutes, TimeUnit.MINUTES
            )
                .setConstraints(constraints)
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 5, TimeUnit.MINUTES)
                .build()

            workManager.enqueueUniquePeriodicWork(
                WORK_NAME,
                ExistingPeriodicWorkPolicy.UPDATE,
                request
            )
        }

        fun cancel(workManager: WorkManager) {
            workManager.cancelUniqueWork(WORK_NAME)
        }
    }
}
