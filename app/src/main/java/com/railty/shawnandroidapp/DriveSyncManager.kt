package com.railty.shawnandroidapp

import android.content.Context
import android.util.Log
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import com.google.android.gms.auth.api.identity.AuthorizationRequest
import com.google.android.gms.auth.api.identity.ClearTokenRequest
import com.google.android.gms.auth.api.identity.Identity
import com.google.android.gms.auth.api.identity.RevokeAccessRequest
import com.google.android.gms.common.api.Scope
import com.google.android.gms.tasks.Tasks
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

internal data class RemoteChangeSummary(
    val updatedMetadata: DriveSyncMetadata,
    val renamedCount: Int,
    val deletedCount: Int,
)

internal fun applyRemoteChanges(
    recordingsDir: File,
    metadata: DriveSyncMetadata,
    changesResult: DriveChangesResult,
    videosDir: File = recordingsDir,
    photosDir: File = recordingsDir,
): RemoteChangeSummary {
    val updatedFiles = LinkedHashMap(metadata.filesByDriveId)
    var updatedFolderId = metadata.folderId
    var renamedCount = 0
    var deletedCount = 0

    for (change in changesResult.changes) {
        val fileInfo = change.file
        val isDeleted = change.removed || (fileInfo?.trashed == true)

        if (change.fileId == updatedFolderId && isDeleted) {
            updatedFolderId = null
        }

        val entry = updatedFiles[change.fileId] ?: continue
        val targetDir = when (entry.mediaType) {
            SyncMediaType.AUDIO -> recordingsDir
            SyncMediaType.VIDEO -> videosDir
            SyncMediaType.PHOTO -> photosDir
        }
        val extension = entry.mediaType.extension

        if (isDeleted) {
            val localFile = File(targetDir, entry.localFileName)
            if (localFile.exists() && localFile.delete()) {
                deletedCount++
            } else if (!localFile.exists()) {
                // Already removed locally; drop stale tracking entry
                deletedCount++
            }
            updatedFiles.remove(change.fileId)
            continue
        }

        if (fileInfo != null && fileInfo.name.isNotBlank()) {
            val desiredName = sanitizeDriveFileName(fileInfo.name, entry.localFileName, extension)
            if (desiredName != entry.localFileName) {
                val targetName = resolveUniqueLocalFileName(
                    targetDir = targetDir,
                    desiredName = desiredName,
                    currentName = entry.localFileName,
                    extension = extension,
                )
                val sourceFile = File(targetDir, entry.localFileName)
                val targetFile = File(targetDir, targetName)
                val renamedOk = if (sourceFile.exists()) {
                    sourceFile.renameTo(targetFile)
                } else {
                    false
                }
                if (renamedOk) {
                    updatedFiles[change.fileId] = entry.copy(
                        localFileName = targetName,
                        modifiedTime = fileInfo.modifiedTime,
                        sizeBytes = if (fileInfo.sizeBytes > 0L) fileInfo.sizeBytes else targetFile.length(),
                    )
                    renamedCount++
                }
            } else if (fileInfo.modifiedTime != entry.modifiedTime) {
                updatedFiles[change.fileId] = entry.copy(
                    modifiedTime = fileInfo.modifiedTime,
                    sizeBytes = if (fileInfo.sizeBytes > 0L) fileInfo.sizeBytes else entry.sizeBytes,
                )
            }
        }
    }

    return RemoteChangeSummary(
        updatedMetadata = metadata.copy(
            folderId = updatedFolderId,
            startPageToken = changesResult.newStartPageToken,
            filesByDriveId = updatedFiles,
        ),
        renamedCount = renamedCount,
        deletedCount = deletedCount,
    )
}

internal sealed interface SyncOutcome {
    data object NotConnected : SyncOutcome
    data object AlreadySyncing : SyncOutcome
    data object AuthRequired : SyncOutcome
    data class Synced(
        val uploadedCount: Int,
        val renamedCount: Int,
        val deletedCount: Int,
    ) : SyncOutcome

    data class RetryableError(val message: String) : SyncOutcome
    data class FatalError(val message: String) : SyncOutcome
}

object DriveSyncManager {
    const val DRIVE_FILE_SCOPE = "https://www.googleapis.com/auth/drive.file"
    const val DRIVE_FOLDER_NAME = "Shawn Android App"

    private const val TAG = "DriveSyncManager"
    private const val STATE_FILE_NAME = "drive_sync_state.json"
    private const val ONE_TIME_WORK_NAME = "drive_sync_now"
    private const val PERIODIC_WORK_NAME = "drive_sync_periodic"

    private val isSyncingFlag = AtomicBoolean(false)
    private val restClient = DriveRestClient()

    private val _status = MutableStateFlow(DriveSyncStatus())
    val status: StateFlow<DriveSyncStatus> = _status.asStateFlow()

    private val _localFilesChangedRevision = MutableStateFlow(0)
    val localFilesChangedRevision: StateFlow<Int> = _localFilesChangedRevision.asStateFlow()

    fun buildAuthorizationRequest(): AuthorizationRequest =
        AuthorizationRequest.builder()
            .setRequestedScopes(listOf(Scope(DRIVE_FILE_SCOPE)))
            .build()

    fun initialize(context: Context) {
        val appContext = context.applicationContext
        val metadata = store(appContext).load()
        _status.value = _status.value.copy(
            isConnected = metadata.isConnected,
            lastSyncEpochMs = metadata.lastSyncEpochMs,
        )
        if (metadata.isConnected) {
            schedulePeriodicSync(appContext)
            enqueueImmediateSync(appContext)
        }
    }

    fun isConnected(context: Context): Boolean = store(context.applicationContext).load().isConnected

    fun onAuthorizationSucceeded(context: Context, accessToken: String?) {
        val appContext = context.applicationContext
        val syncStore = store(appContext)
        val current = syncStore.load()
        syncStore.save(current.copy(isConnected = true))

        _status.value = DriveSyncStatus(
            isConnected = true,
            isSyncing = false,
            lastSyncEpochMs = current.lastSyncEpochMs,
            lastMessage = "Connected to Google Drive.",
            lastError = null,
            needsReauth = false,
        )

        schedulePeriodicSync(appContext)

        Thread {
            syncNow(appContext, providedToken = accessToken)
        }.apply {
            name = "DriveInitialSync"
            isDaemon = true
            start()
        }
    }

    fun onAuthorizationFailed(message: String) {
        _status.value = _status.value.copy(
            lastError = message,
            isSyncing = false,
        )
    }

    fun triggerManualSync(context: Context) {
        val appContext = context.applicationContext
        if (!isConnected(appContext)) return
        Thread {
            syncNow(appContext)
        }.apply {
            name = "DriveManualSync"
            isDaemon = true
            start()
        }
    }

    fun onLocalRecordingSaved(context: Context) {
        val appContext = context.applicationContext
        if (isConnected(appContext)) {
            enqueueImmediateSync(appContext)
        }
    }

    fun disconnect(context: Context) {
        val appContext = context.applicationContext
        val workManager = WorkManager.getInstance(appContext)
        workManager.cancelUniqueWork(ONE_TIME_WORK_NAME)
        workManager.cancelUniqueWork(PERIODIC_WORK_NAME)

        store(appContext).clear()
        _status.value = DriveSyncStatus(
            isConnected = false,
            isSyncing = false,
            lastSyncEpochMs = 0L,
            lastMessage = "Disconnected. Local recordings kept on device.",
            lastError = null,
            needsReauth = false,
        )

        Thread {
            try {
                val revokeRequest = RevokeAccessRequest.builder()
                    .setScopes(listOf(Scope(DRIVE_FILE_SCOPE)))
                    .build()
                Tasks.await(Identity.getAuthorizationClient(appContext).revokeAccess(revokeRequest))
            } catch (e: Exception) {
                Log.w(TAG, "Best-effort Drive revoke failed", e)
            }
        }.apply {
            name = "DriveRevoke"
            isDaemon = true
            start()
        }
    }

    fun enqueueImmediateSync(context: Context) {
        val constraints = Constraints.Builder()
            .setRequiredNetworkType(NetworkType.CONNECTED)
            .build()
        val request = OneTimeWorkRequestBuilder<DriveSyncWorker>()
            .setConstraints(constraints)
            .build()
        WorkManager.getInstance(context.applicationContext).enqueueUniqueWork(
            ONE_TIME_WORK_NAME,
            ExistingWorkPolicy.APPEND_OR_REPLACE,
            request,
        )
    }

    private fun schedulePeriodicSync(context: Context) {
        val constraints = Constraints.Builder()
            .setRequiredNetworkType(NetworkType.CONNECTED)
            .build()
        val request = PeriodicWorkRequestBuilder<DriveSyncWorker>(15, TimeUnit.MINUTES)
            .setConstraints(constraints)
            .build()
        WorkManager.getInstance(context.applicationContext).enqueueUniquePeriodicWork(
            PERIODIC_WORK_NAME,
            ExistingPeriodicWorkPolicy.KEEP,
            request,
        )
    }

    internal fun syncNow(
        context: Context,
        providedToken: String? = null,
    ): SyncOutcome {
        val appContext = context.applicationContext
        val syncStore = store(appContext)
        val initialMetadata = syncStore.load()
        if (!initialMetadata.isConnected) {
            return SyncOutcome.NotConnected
        }
        if (!isSyncingFlag.compareAndSet(false, true)) {
            return SyncOutcome.AlreadySyncing
        }

        _status.value = _status.value.copy(
            isConnected = true,
            isSyncing = true,
            lastError = null,
        )

        return try {
            val firstToken = providedToken ?: fetchAccessTokenBlocking(appContext)
            if (firstToken == null) {
                markAuthRequired()
                return SyncOutcome.AuthRequired
            }

            try {
                performSyncPass(appContext, syncStore, firstToken)
            } catch (e: DriveHttpException) {
                if (e.statusCode != 401) throw e
                clearTokenBlocking(appContext, firstToken)
                val refreshedToken = fetchAccessTokenBlocking(appContext)
                if (refreshedToken == null) {
                    markAuthRequired()
                    SyncOutcome.AuthRequired
                } else {
                    performSyncPass(appContext, syncStore, refreshedToken)
                }
            }
        } catch (e: DriveHttpException) {
            Log.e(TAG, "Drive HTTP error during sync", e)
            val msg = "Drive sync error (HTTP ${e.statusCode}): ${e.message}"
            _status.value = _status.value.copy(isSyncing = false, lastError = msg)
            if (e.statusCode == 401) {
                markAuthRequired()
                SyncOutcome.AuthRequired
            } else if (e.statusCode == 429 || e.statusCode >= 500) {
                SyncOutcome.RetryableError(msg)
            } else {
                SyncOutcome.FatalError(msg)
            }
        } catch (e: IOException) {
            Log.w(TAG, "Network/IO error during Drive sync", e)
            val msg = "Unable to reach Google Drive. Will retry when online."
            _status.value = _status.value.copy(isSyncing = false, lastError = msg)
            SyncOutcome.RetryableError(msg)
        } catch (e: Exception) {
            Log.e(TAG, "Unexpected error during Drive sync", e)
            val msg = "Drive sync failed: ${e.message ?: e.javaClass.simpleName}"
            _status.value = _status.value.copy(isSyncing = false, lastError = msg)
            SyncOutcome.FatalError(msg)
        } finally {
            isSyncingFlag.set(false)
        }
    }

    private fun performSyncPass(
        context: Context,
        syncStore: DriveSyncStore,
        accessToken: String,
    ): SyncOutcome.Synced {
        val recordingsDir = File(context.filesDir, SyncMediaType.AUDIO.dirName)
        val videosDir = File(context.filesDir, SyncMediaType.VIDEO.dirName)
        val photosDir = File(context.filesDir, SyncMediaType.PHOTO.dirName)
        var metadata = syncStore.load()
        var renamedCount = 0
        var deletedCount = 0
        var uploadedCount = 0

        // 1. Pull remote renames/deletions from Drive first
        val existingStartToken = metadata.startPageToken
        if (existingStartToken != null) {
            val changesResult = restClient.listChanges(accessToken, existingStartToken)
            val summary = applyRemoteChanges(
                recordingsDir = recordingsDir,
                metadata = metadata,
                changesResult = changesResult,
                videosDir = videosDir,
                photosDir = photosDir,
            )
            metadata = summary.updatedMetadata
            renamedCount = summary.renamedCount
            deletedCount = summary.deletedCount
            syncStore.save(metadata)
        }

        // 2. Ensure Drive folder exists and isn't trashed
        var folderId = metadata.folderId
        if (folderId != null && !restClient.isFolderActive(accessToken, folderId)) {
            folderId = null
        }
        if (folderId == null) {
            folderId = restClient.findOrCreateFolder(accessToken, DRIVE_FOLDER_NAME)
            metadata = metadata.copy(folderId = folderId)
            syncStore.save(metadata)
        }

        // 3. On first sync, grab the startPageToken before uploading so no changes are missed
        if (metadata.startPageToken == null) {
            val initialToken = restClient.getStartPageToken(accessToken)
            metadata = metadata.copy(startPageToken = initialToken)
            syncStore.save(metadata)
        }

        // 4. Upload untracked local audio (.wav), video (.mp4), and photo (.jpg) files to Drive
        val updatedFiles = LinkedHashMap(metadata.filesByDriveId)
        val syncTargets = listOf(
            SyncMediaType.AUDIO to recordingsDir,
            SyncMediaType.VIDEO to videosDir,
            SyncMediaType.PHOTO to photosDir,
        )

        for ((mediaType, targetDir) in syncTargets) {
            val extNoDot = mediaType.extension.removePrefix(".")
            val trackedFileNames = updatedFiles.values
                .filter { it.mediaType == mediaType }
                .map { it.localFileName }
                .toMutableSet()

            val localFiles = targetDir.listFiles { file ->
                file.isFile &&
                    !file.name.startsWith(".") &&
                    file.length() > 0L &&
                    file.extension.equals(extNoDot, ignoreCase = true)
            }?.sortedBy { it.lastModified() }.orEmpty()

            for (localFile in localFiles) {
                if (localFile.name in trackedFileNames) continue
                val uploaded = restClient.uploadFile(
                    accessToken = accessToken,
                    folderId = folderId,
                    file = localFile,
                    mimeType = mediaType.mimeType,
                )
                updatedFiles[uploaded.id] = SyncedFileEntry(
                    driveFileId = uploaded.id,
                    localFileName = localFile.name,
                    modifiedTime = uploaded.modifiedTime,
                    sizeBytes = localFile.length(),
                    mediaType = mediaType,
                )
                trackedFileNames.add(localFile.name)
                uploadedCount++
                metadata = metadata.copy(filesByDriveId = updatedFiles)
                syncStore.save(metadata)
            }
        }

        // 5. Drop tracking entries only? No — keep entries for files that might still be in Drive;
        // Drive changes.list drives deletions/renames. Just update lastSync timestamp.
        val nowMs = System.currentTimeMillis()
        metadata = metadata.copy(lastSyncEpochMs = nowMs)
        syncStore.save(metadata)

        if (renamedCount > 0 || deletedCount > 0) {
            _localFilesChangedRevision.value++
        }

        val message = buildSyncMessage(uploadedCount, renamedCount, deletedCount)
        _status.value = DriveSyncStatus(
            isConnected = true,
            isSyncing = false,
            lastSyncEpochMs = nowMs,
            lastMessage = message,
            lastError = null,
            needsReauth = false,
        )
        Log.d(TAG, "Drive sync complete: $message")

        return SyncOutcome.Synced(
            uploadedCount = uploadedCount,
            renamedCount = renamedCount,
            deletedCount = deletedCount,
        )
    }

    private fun buildSyncMessage(uploaded: Int, renamed: Int, deleted: Int): String {
        val parts = ArrayList<String>()
        if (uploaded > 0) parts.add("$uploaded uploaded")
        if (renamed > 0) parts.add("$renamed renamed")
        if (deleted > 0) parts.add("$deleted deleted")
        return if (parts.isEmpty()) "Up to date" else parts.joinToString(", ")
    }

    private fun markAuthRequired() {
        _status.value = _status.value.copy(
            isSyncing = false,
            needsReauth = true,
            lastError = "Google Drive authorization required. Tap Reconnect.",
        )
    }

    private fun fetchAccessTokenBlocking(context: Context): String? {
        return try {
            val result = Tasks.await(
                Identity.getAuthorizationClient(context).authorize(buildAuthorizationRequest()),
            )
            if (result.hasResolution()) null else result.accessToken
        } catch (e: Exception) {
            Log.w(TAG, "Unable to obtain Drive access token silently", e)
            null
        }
    }

    private fun clearTokenBlocking(context: Context, token: String) {
        try {
            val request = ClearTokenRequest.builder()
                .setToken(token)
                .build()
            Tasks.await(Identity.getAuthorizationClient(context).clearToken(request))
        } catch (e: Exception) {
            Log.w(TAG, "Failed to clear expired Drive token", e)
        }
    }

    private fun store(context: Context): DriveSyncStore =
        DriveSyncStore(File(context.filesDir, STATE_FILE_NAME))
}
