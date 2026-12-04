/*
 * SPDX-FileCopyrightText: 2023-2026 IacobIacob01
 * SPDX-License-Identifier: Apache-2.0
 */

package com.diegonmarcos.mediacenter.cloud.sync

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.pm.ServiceInfo
import android.net.ConnectivityManager
import android.os.BatteryManager
import android.os.Build
import androidx.core.app.NotificationCompat
import com.diegonmarcos.superapp.core.DataSyncBudget
import com.diegonmarcos.superapp.core.FleetAlerts
import androidx.hilt.work.HiltWorker
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.ForegroundInfo
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.diegonmarcos.mediacenter.R
import com.diegonmarcos.mediacenter.cloud.core.ProviderRegistry
import com.diegonmarcos.mediacenter.cloud.core.capabilities.RemoteMediaProvider
import com.diegonmarcos.mediacenter.cloud.core.capabilities.SyncCapableProvider
import com.diegonmarcos.mediacenter.cloud.data.dao.CloudDeleteLocalPrefDao
import com.diegonmarcos.mediacenter.cloud.data.dao.CloudMediaDao
import com.diegonmarcos.mediacenter.cloud.data.dao.CloudServerConfigDao
import com.diegonmarcos.mediacenter.cloud.data.dao.CloudUploadPrefDao
import com.diegonmarcos.mediacenter.cloud.data.entity.CloudServerConfigEntity
import com.diegonmarcos.mediacenter.feature_node.domain.model.Media
import com.diegonmarcos.mediacenter.feature_node.domain.repository.MediaRepository
import com.diegonmarcos.mediacenter.core.util.printDebug
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import kotlinx.coroutines.flow.first
import com.diegonmarcos.mediacenter.feature_node.domain.util.getUri
import androidx.work.workDataOf
import java.security.MessageDigest
import java.util.concurrent.TimeUnit

@HiltWorker
class CloudUploadWorker @AssistedInject constructor(
    @Assisted context: Context,
    @Assisted workerParams: WorkerParameters,
    private val registry: ProviderRegistry,
    private val configDao: CloudServerConfigDao,
    private val uploadPrefDao: CloudUploadPrefDao,
    private val deleteLocalPrefDao: CloudDeleteLocalPrefDao,
    private val cloudMediaDao: CloudMediaDao,
    private val repository: MediaRepository
) : CoroutineWorker(context, workerParams) {

    /** A single asset queued for upload to a specific cloud account. */
    private data class UploadTask(
        val media: Media,
        val provider: SyncCapableProvider,
        val accountLabel: String,
        val configId: Long,
        val albumLabel: String,
        /**
         * Remote folder to upload into for path-based stores (WebDAV/ownCloud/Nextcloud/SMB/NFS),
         * so each backed-up local album lands in its own folder instead of a single flat "Photos"
         * dir. Content-addressable stores (Immich) ignore this. Null falls back to the provider's
         * default upload folder.
         */
        val targetPath: String?
    )

    /** A successfully-uploaded asset, tracked so its album can be synced to the server. */
    private data class UploadedAsset(
        val configId: Long,
        val albumLabel: String,
        val remoteId: String
    )

    /** #fgs-timeout budget token of this run's dataSync hold (core DataSyncBudget; 0 = not held). */
    private var fgsToken = 0L

    // #fgs-timeout the hold is closed on every exit, whatever the path.
    // #2039 and one counted BackgroundNet run of cloud-upload (the network rule is the constraint and each account's own
    // "Use cellular data" switch, read in the run as before).
    override suspend fun doWork(): Result = try {
        GalleryBackgroundNet.counted(applicationContext, GalleryBackgroundNet.JOB_CLOUD_UPLOAD, userChoseMetered = true) { work() }
    } finally { DataSyncBudget.end(applicationContext, fgsToken); fgsToken = 0L }

    private suspend fun work(): Result {
        printDebug("CloudUploadWorker: Starting upload check...")
        try {
            // Manual ("Upload now" / "Start backup") runs are user-initiated and must work even
            // when periodic auto-sync (syncEnabled) is off. syncEnabled only governs the background
            // scheduler, so only require it for the periodic worker, not for a manual trigger.
            val isManual = inputData.getBoolean(KEY_MANUAL, false)
            val targetConfigId = inputData.getLong(KEY_CONFIG_ID, -1L)
            val configs = configDao.getAll().first()
            val activeConfigs = configs.filter {
                it.isActive && (isManual || it.syncEnabled) &&
                    (targetConfigId <= 0L || it.id == targetConfigId)
            }
            if (activeConfigs.isEmpty()) {
                printDebug("CloudUploadWorker: No active server config (manual=$isManual, target=$targetConfigId)")
                return Result.success()
            }

            // Current network/charging state used to honour the per-account Backup Options:
            // "Use cellular data for photos/videos" and "Require charging".
            val isMetered = runCatching {
                (applicationContext.getSystemService(Context.CONNECTIVITY_SERVICE)
                        as? ConnectivityManager)?.isActiveNetworkMetered ?: false
            }.getOrDefault(false)
            val isCharging = (applicationContext.getSystemService(Context.BATTERY_SERVICE)
                    as? BatteryManager)?.isCharging ?: false

            // Build the upload queue per account: each account uploads ONLY the
            // local albums that have been enabled for that account.
            val tasks = mutableListOf<UploadTask>()

            for (config in activeConfigs) {
                // "Require charging" is a background-only constraint: a user-initiated "Upload now"
                // (isManual) always proceeds, but scheduled/periodic runs are skipped for accounts
                // that require charging while the device is not charging.
                if (!isManual && config.requireCharging && !isCharging) {
                    printDebug("CloudUploadWorker: Skipping account #${config.id} — requires charging")
                    continue
                }

                val syncProvider = registry.getByConfigId(config.id) as? SyncCapableProvider
                if (syncProvider == null) {
                    printDebug("CloudUploadWorker: Provider ${config.providerType} does not support sync, skipping")
                    continue
                }

                val enabledPrefs = uploadPrefDao.getEnabledByConfigList(config.id)
                if (enabledPrefs.isEmpty()) {
                    printDebug("CloudUploadWorker: No albums enabled for account #${config.id} (${config.providerType})")
                    continue
                }

                val accountLabel = config.displayName.ifBlank { config.providerType.displayName }

                // Cheap, hash-free "already backed up" set for this account: the filenames
                // (Immich stores the original filename in `label`; path-based stores key by
                // remote path) of everything already cached for it. Items matching this are
                // skipped BEFORE the expensive per-file SHA-1 + bulkUploadCheck, so a large
                // already-synced album isn't re-hashed (which took minutes and made progress
                // read "1 of <whole album>") and can never be re-uploaded if the network
                // dedup check transiently fails. Mirrors CloudBackupViewModel's scan.
                val cachedNames: Set<String> = cloudMediaDao.getByServerConfig(config.id).first()
                    .mapNotNull { it.label.ifBlank { it.remoteId.substringAfterLast('/') }.ifBlank { null } }
                    .toSet()

                for (pref in enabledPrefs) {
                    // Path-based stores (WebDAV/ownCloud/Nextcloud/SMB/NFS) mirror each
                    // backed-up local album into its own remote folder named after the
                    // album, instead of flattening everything into a single "Photos" dir.
                    // Content-addressable stores (Immich) ignore this. Blank labels fall
                    // back to the provider's default upload folder (null).
                    val albumTarget = pref.albumLabel.trim().ifBlank { null }
                    val allAlbumMedia = repository.getMediaByAlbumId(pref.albumId, skipBatching = true)
                        .first().data ?: continue
                    if (allAlbumMedia.isEmpty()) continue

                    // On a metered (cellular) network, drop photos/videos the account opted out of.
                    // On unmetered networks (Wi-Fi/Ethernet) both toggles are irrelevant.
                    val albumMedia = if (!isMetered) allAlbumMedia else allAlbumMedia.filter { m ->
                        if (m.mimeType.startsWith("video/")) config.cellularVideos else config.cellularPhotos
                    }
                    if (albumMedia.isEmpty()) {
                        printDebug("CloudUploadWorker: [$accountLabel] album ${pref.albumLabel} skipped on metered network (cellular disabled)")
                        continue
                    }

                    // Drop everything already known-backed-up by filename first, so only the
                    // genuinely-new remainder reaches the expensive hashing/dedup below.
                    val candidates = albumMedia.filter { it.label !in cachedNames }
                    if (candidates.isEmpty()) continue
                    printDebug("CloudUploadWorker: [$accountLabel] album ${pref.albumLabel} has ${candidates.size} new of ${albumMedia.size} items")

                    // Drop assets already present on the destination first. Path-based
                    // stores (SMB/NFS/WebDAV) answer via remoteExists (target path + size),
                    // which avoids re-hashing and re-transferring unchanged files every run.
                    // Content-addressable stores (Immich) return false here and are deduped
                    // by the bulkUploadCheck below instead.
                    val notPresent = candidates.filter { media ->
                        !runCatching { syncProvider.remoteExists(media, albumTarget) }.getOrDefault(false)
                    }
                    if (notPresent.isEmpty()) continue

                    val mediaWithHashes = notPresent.mapNotNull { media ->
                        val hash = computeSha1(media) ?: return@mapNotNull null
                        media to hash
                    }
                    if (mediaWithHashes.isEmpty()) continue

                    val hashes = mediaWithHashes.map { it.second }
                    val alreadyUploaded = try {
                        syncProvider.bulkUploadCheck(hashes).getOrDefault(emptyMap())
                    } catch (e: Exception) {
                        printDebug("CloudUploadWorker: Bulk check failed for $accountLabel: ${e.message}")
                        emptyMap()
                    }

                    mediaWithHashes.forEachIndexed { idx, (media, _) ->
                        val isOnServer = alreadyUploaded[idx.toString()] ?: false
                        if (!isOnServer) {
                            tasks.add(
                                UploadTask(
                                    media = media,
                                    provider = syncProvider,
                                    accountLabel = accountLabel,
                                    configId = config.id,
                                    albumLabel = pref.albumLabel,
                                    targetPath = albumTarget
                                )
                            )
                        }
                    }
                }
            }

            val totalItems = tasks.size
            var completedItems = 0
            var failedItems = 0
            val completedFiles = mutableListOf<String>()
            val failedFiles = mutableListOf<String>()
            val uploadedAssets = mutableListOf<UploadedAsset>()

            // Notification behaviour is a per-account preference; honour it if ANY active
            // account opted in (the workers process every active account in one run).
            val showTotalProgress = activeConfigs.any { it.showBackupTotalProgress }
            val showDetailProgress = activeConfigs.any { it.showBackupDetailProgress }
            val notifyFailures = activeConfigs.any { it.notifyBackupFailures }

            setProgress(workDataOf(
                KEY_TOTAL_ITEMS to totalItems,
                KEY_COMPLETED_ITEMS to 0,
                KEY_FAILED_ITEMS to 0,
                KEY_CURRENT_FILE to ""
            ))

            // #fgs-timeout the PERIODIC backup (every 30 min) held a dataSync foreground service on
            // every run and spent Android 15's 6 h/24 h cap in the background. Only a manual backup
            // may hold it, within the app's budget; the periodic one is plain background work with its
            // network constraint, stops on isStopped below and retries the rest on its next run.
            if (showTotalProgress && totalItems > 0 &&
                DataSyncBudget.mayHold(applicationContext, userInitiated = inputData.getBoolean(KEY_MANUAL, false))) {
                runCatching {
                    setForeground(progressForegroundInfo(0, totalItems, null, showDetailProgress))
                    fgsToken = DataSyncBudget.begin(applicationContext)
                }
            }

            for (task in tasks) {
                if (isStopped) return Result.retry()

                setProgress(workDataOf(
                    KEY_TOTAL_ITEMS to totalItems,
                    KEY_COMPLETED_ITEMS to completedItems,
                    KEY_FAILED_ITEMS to failedItems,
                    KEY_CURRENT_FILE to task.media.label,
                    KEY_CURRENT_ACCOUNT to task.accountLabel,
                    KEY_COMPLETED_FILES to completedFiles.takeLast(MAX_TRACKED_FILES).toTypedArray(),
                    KEY_FAILED_FILES to failedFiles.takeLast(MAX_TRACKED_FILES).toTypedArray()
                ))

                if (fgsToken != 0L) { // only a run that holds the service re-posts it (a call would promote it)
                    runCatching {
                        setForeground(
                            progressForegroundInfo(
                                completedItems + failedItems,
                                totalItems,
                                task.media.label,
                                showDetailProgress
                            )
                        )
                    }
                }

                try {
                    task.provider.uploadAsset(task.media, task.targetPath)
                        .onSuccess { entity ->
                            completedItems++
                            completedFiles.add(task.media.label)
                            if (entity.remoteId.isNotBlank()) {
                                uploadedAssets.add(
                                    UploadedAsset(task.configId, task.albumLabel, entity.remoteId)
                                )
                            }
                            printDebug("CloudUploadWorker: [${task.accountLabel}] uploaded ${task.media.label}")
                        }
                        .onFailure { e ->
                            failedItems++
                            failedFiles.add(task.media.label)
                            printDebug("CloudUploadWorker: [${task.accountLabel}] upload failed for ${task.media.label}: ${e.message}")
                        }
                } catch (e: Exception) {
                    failedItems++
                    failedFiles.add(task.media.label)
                    printDebug("CloudUploadWorker: Exception uploading ${task.media.label}: ${e.message}")
                }
            }

            setProgress(workDataOf(
                KEY_TOTAL_ITEMS to totalItems,
                KEY_COMPLETED_ITEMS to completedItems,
                KEY_FAILED_ITEMS to failedItems,
                KEY_CURRENT_FILE to "",
                KEY_CURRENT_ACCOUNT to "",
                KEY_COMPLETED_FILES to completedFiles.takeLast(MAX_TRACKED_FILES).toTypedArray(),
                KEY_FAILED_FILES to failedFiles.takeLast(MAX_TRACKED_FILES).toTypedArray()
            ))

            if (notifyFailures && failedItems > 0) {
                postFailureNotification(failedItems, failedFiles)
            }

            // "Sync albums to server": for accounts that opted in, create/match a server album
            // per local album and add the just-uploaded assets to it.
            runAlbumSyncPass(activeConfigs, uploadedAssets)

            // Gated local deletion: delete-local is a GLOBAL per-album setting, and an asset is
            // removed ONLY once it's confirmed present on EVERY cloud that album backs up to.
            // This runs after all uploads so partial fan-out never causes data loss.
            runDeleteLocalPass(activeConfigs)

            printDebug("CloudUploadWorker: Upload check complete")
            return Result.success()
        } catch (e: Exception) {
            printDebug("CloudUploadWorker: Failed: ${e.message}")
            return Result.retry()
        }
    }

    /**
     * Removes local copies for albums opted into delete-local, but ONLY for assets confirmed
     * present on EVERY cloud that album backs up to. If any destination provider is unavailable or
     * its coverage check fails, the album is skipped entirely so a partially-backed-up asset is
     * never deleted.
     */
    private suspend fun runDeleteLocalPass(activeConfigs: List<CloudServerConfigEntity>) {
        try {
            val deleteAlbums = deleteLocalPrefDao.getEnabledAlbumIds().toSet()
            if (deleteAlbums.isEmpty()) return
            val enabledByConfig = activeConfigs.associateWith { uploadPrefDao.getEnabledByConfigList(it.id) }
            for (albumId in deleteAlbums) {
                val destConfigs = activeConfigs.filter { cfg ->
                    enabledByConfig[cfg]?.any { it.albumId == albumId } == true
                }
                if (destConfigs.isEmpty()) continue
                val destProviders = destConfigs.mapNotNull { registry.getByConfigId(it.id) as? SyncCapableProvider }
                if (destProviders.size != destConfigs.size) {
                    printDebug("CloudUploadWorker: delete-local skipped for album $albumId — a destination is unavailable")
                    continue
                }
                val albumMedia = repository.getMediaByAlbumId(albumId, skipBatching = true).first().data ?: continue
                val mediaWithHashes = albumMedia.mapNotNull { m -> computeSha1(m)?.let { m to it } }
                if (mediaWithHashes.isEmpty()) continue
                val hashes = mediaWithHashes.map { it.second }
                val presence = destProviders.map { p ->
                    try {
                        p.bulkUploadCheck(hashes).getOrDefault(emptyMap())
                    } catch (e: Exception) {
                        printDebug("CloudUploadWorker: delete-local coverage check failed: ${e.message}")
                        null
                    }
                }
                if (presence.any { it == null }) continue
                mediaWithHashes.forEachIndexed { idx, (media, _) ->
                    val onAllClouds = presence.all { it!![idx.toString()] == true }
                    if (onAllClouds) {
                        try {
                            applicationContext.contentResolver.delete(media.getUri(), null, null)
                            printDebug("CloudUploadWorker: Deleted local ${media.label} (backed up to ${destProviders.size} clouds)")
                        } catch (e: Exception) {
                            printDebug("CloudUploadWorker: delete-local failed for ${media.label}: ${e.message}")
                        }
                    }
                }
            }
        } catch (e: Exception) {
            printDebug("CloudUploadWorker: delete-local pass failed: ${e.message}")
        }
    }

    /**
     * Honours the per-account "Sync albums to server" option. For each account that opted in,
     * groups the assets uploaded during this run by their local album name, ensures a remote
     * album with a matching name exists (reusing one if present, otherwise creating it), and
     * adds the uploaded assets to it. Best-effort: failures are logged and never fail the run.
     */
    private suspend fun runAlbumSyncPass(
        activeConfigs: List<CloudServerConfigEntity>,
        uploaded: List<UploadedAsset>
    ) {
        if (uploaded.isEmpty()) return
        try {
            val byConfig = uploaded.groupBy { it.configId }
            for (config in activeConfigs) {
                if (!config.syncAlbums) continue
                val records = byConfig[config.id]?.takeIf { it.isNotEmpty() } ?: continue
                val provider = registry.getByConfigId(config.id) as? RemoteMediaProvider ?: continue

                val remoteAlbums = runCatching { provider.getRemoteAlbums().first().data }
                    .getOrNull().orEmpty()

                for ((albumLabel, items) in records.groupBy { it.albumLabel }) {
                    if (albumLabel.isBlank()) continue
                    val assetIds = items.map { it.remoteId }.filter { it.isNotBlank() }.distinct()
                    if (assetIds.isEmpty()) continue

                    val remoteAlbumId = remoteAlbums
                        .firstOrNull { it.name.equals(albumLabel, ignoreCase = true) }?.remoteId
                        ?: runCatching { provider.createAlbum(albumLabel).getOrNull()?.remoteId }
                            .getOrNull()
                    if (remoteAlbumId.isNullOrBlank()) {
                        printDebug("CloudUploadWorker: album-sync could not resolve album '$albumLabel' for account #${config.id}")
                        continue
                    }

                    runCatching { provider.addToAlbum(remoteAlbumId, assetIds) }
                        .onSuccess {
                            printDebug("CloudUploadWorker: album-sync added ${assetIds.size} assets to '$albumLabel' (#${config.id})")
                        }
                        .onFailure { e ->
                            printDebug("CloudUploadWorker: album-sync addToAlbum failed for '$albumLabel': ${e.message}")
                        }
                }
            }
        } catch (e: Exception) {
            printDebug("CloudUploadWorker: album-sync pass failed: ${e.message}")
        }
    }

    // === Backup notifications ===

    private fun ensureChannel(id: String, nameRes: Int, importance: Int): String {
        val nm = applicationContext.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (nm.getNotificationChannel(id) == null) {
            nm.createNotificationChannel(
                NotificationChannel(id, applicationContext.getString(nameRes), importance)
            )
        }
        return id
    }

    private fun progressForegroundInfo(
        done: Int,
        total: Int,
        currentFile: String?,
        showDetail: Boolean
    ): ForegroundInfo {
        val channelId = ensureChannel(
            CHANNEL_PROGRESS, R.string.cloud_backup_channel_progress, NotificationManager.IMPORTANCE_LOW
        )
        val text = if (showDetail && !currentFile.isNullOrBlank()) {
            currentFile
        } else {
            applicationContext.getString(R.string.cloud_backup_progress_text, done, total)
        }
        val notification = NotificationCompat.Builder(applicationContext, channelId)
            .setSmallIcon(R.drawable.ic_cloud_upload)
            .setContentTitle(applicationContext.getString(R.string.cloud_backup_notification_title))
            .setContentText(text)
            .setProgress(total, done, total <= 0)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .build()
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ForegroundInfo(NOTIFICATION_ID_PROGRESS, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        } else {
            ForegroundInfo(NOTIFICATION_ID_PROGRESS, notification)
        }
    }

    /** #777: a backup that failed is a fleet alert — it lands in the
     *  SuperApp's Alerts group (this app's own notification only if there is
     *  no SuperApp), one per app: the next failed run replaces it. */
    private fun postFailureNotification(failed: Int, failedFiles: List<String>) {
        val text = applicationContext.getString(R.string.cloud_backup_failed_text, failed)
        FleetAlerts.raise(applicationContext, FleetAlerts.Alert(
            title = applicationContext.getString(R.string.cloud_backup_failed_title),
            text = if (failedFiles.isEmpty()) text else text + "\n" + failedFiles.takeLast(10).joinToString("\n"),
            severity = FleetAlerts.ERROR,
            dedupeKey = "cloud_backup_failed",
        ))
    }

    private fun computeSha1(media: Media): String? {
        return try {
            val uri = media.getUri()
            applicationContext.contentResolver.openInputStream(uri)?.use { input ->
                val digest = MessageDigest.getInstance("SHA-1")
                val buffer = ByteArray(8192)
                while (true) {
                    val read = input.read(buffer)
                    if (read == -1) break
                    digest.update(buffer, 0, read)
                }
                digest.digest().joinToString("") { "%02x".format(it) }
            }
        } catch (e: Exception) {
            null
        }
    }

    companion object {
        private const val WORK_NAME = "cloud_upload"
        const val WORK_NAME_ONCE = "cloud_upload_now"

        const val KEY_CURRENT_FILE = "current_file"
        const val KEY_CURRENT_ACCOUNT = "current_account"
        const val KEY_TOTAL_ITEMS = "total_items"
        const val KEY_COMPLETED_ITEMS = "completed_items"
        const val KEY_FAILED_ITEMS = "failed_items"
        const val KEY_COMPLETED_FILES = "completed_files"
        const val KEY_FAILED_FILES = "failed_files"
        const val KEY_MANUAL = "manual"
        const val KEY_CONFIG_ID = "config_id"
        /** Common tag for per-account manual backups; the per-account tag is "$TAG_ACCOUNT_BACKUP:<configId>". */
        const val TAG_ACCOUNT_BACKUP = "cloud_upload_account"
        /**
         * Tag applied to EVERY backup run (periodic, "back up all", and per-account manual),
         * so UI progress observers and the media distributor can track/react to any upload
         * regardless of its unique work name.
         */
        const val TAG_BACKUP = "cloud_upload_backup"
        private const val MAX_TRACKED_FILES = 50

        // Backup notification channels + ids.
        private const val CHANNEL_PROGRESS = "cloud_backup_progress"
        private const val NOTIFICATION_ID_PROGRESS = 91001

        fun schedule(
            workManager: WorkManager,
            intervalMinutes: Long = 30,
            wifiOnly: Boolean = true
        ) {
            val constraints = Constraints.Builder()
                .setRequiredNetworkType(GalleryBackgroundNet.network(GalleryBackgroundNet.JOB_CLOUD_UPLOAD, userChoseMetered = !wifiOnly))
                .build()

            val request = PeriodicWorkRequestBuilder<CloudUploadWorker>(
                intervalMinutes, TimeUnit.MINUTES
            )
                .setConstraints(constraints)
                .addTag(TAG_BACKUP)
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 5, TimeUnit.MINUTES)
                .build()

            workManager.enqueueUniquePeriodicWork(
                WORK_NAME,
                ExistingPeriodicWorkPolicy.UPDATE,
                request
            )
        }

        /**
         * Runs a manual backup immediately. When [configId] is > 0 the run is
         * scoped to a single account and enqueued under its own unique work name
         * (and tagged so the UI can track that account's progress independently);
         * otherwise every active account is backed up.
         */
        fun triggerNow(workManager: WorkManager, configId: Long = -1L) {
            val constraints = Constraints.Builder()
                .setRequiredNetworkType(GalleryBackgroundNet.network(GalleryBackgroundNet.JOB_CLOUD_UPLOAD, userChoseMetered = true))   // the user's tap
                .build()
            val builder = OneTimeWorkRequestBuilder<CloudUploadWorker>()
                .setConstraints(constraints)
                .setInputData(workDataOf(KEY_MANUAL to true, KEY_CONFIG_ID to configId))
                .addTag(TAG_BACKUP)
            val uniqueName = if (configId > 0L) "${WORK_NAME_ONCE}_$configId" else WORK_NAME_ONCE
            if (configId > 0L) {
                builder.addTag(TAG_ACCOUNT_BACKUP)
                builder.addTag("$TAG_ACCOUNT_BACKUP:$configId")
            }
            workManager.enqueueUniqueWork(
                uniqueName,
                ExistingWorkPolicy.REPLACE,
                builder.build()
            )
        }

        fun cancel(workManager: WorkManager) {
            workManager.cancelUniqueWork(WORK_NAME)
        }
    }
}
