package com.example.test1

import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException

internal data class SyncedFileEntry(
    val driveFileId: String,
    val localFileName: String,
    val modifiedTime: String = "",
    val sizeBytes: Long = 0L,
)

internal data class DriveSyncMetadata(
    val isConnected: Boolean = false,
    val folderId: String? = null,
    val startPageToken: String? = null,
    val lastSyncEpochMs: Long = 0L,
    val filesByDriveId: Map<String, SyncedFileEntry> = emptyMap(),
)

data class DriveSyncStatus(
    val isConnected: Boolean = false,
    val isSyncing: Boolean = false,
    val lastSyncEpochMs: Long = 0L,
    val lastMessage: String? = null,
    val lastError: String? = null,
    val needsReauth: Boolean = false,
)

internal class DriveSyncStore(private val stateFile: File) {
    fun load(): DriveSyncMetadata {
        if (!stateFile.exists()) return DriveSyncMetadata()
        return try {
            parseDriveSyncMetadata(stateFile.readText(Charsets.UTF_8))
        } catch (_: Exception) {
            DriveSyncMetadata()
        }
    }

    fun save(metadata: DriveSyncMetadata) {
        val parent = stateFile.parentFile
        if (parent != null && !parent.exists()) {
            parent.mkdirs()
        }
        val tempFile = File(parent ?: stateFile.absoluteFile.parentFile, ".${stateFile.name}.tmp")
        try {
            tempFile.writeText(serializeDriveSyncMetadata(metadata), Charsets.UTF_8)
            if (!tempFile.renameTo(stateFile)) {
                stateFile.writeText(serializeDriveSyncMetadata(metadata), Charsets.UTF_8)
                tempFile.delete()
            }
        } catch (e: IOException) {
            tempFile.delete()
            throw e
        }
    }

    fun clear() {
        if (stateFile.exists()) {
            stateFile.delete()
        }
    }
}

internal fun serializeDriveSyncMetadata(metadata: DriveSyncMetadata): String {
    val filesArray = JSONArray()
    metadata.filesByDriveId.values
        .sortedBy { it.localFileName }
        .forEach { entry ->
            filesArray.put(
                JSONObject().apply {
                    put("driveFileId", entry.driveFileId)
                    put("localFileName", entry.localFileName)
                    put("modifiedTime", entry.modifiedTime)
                    put("sizeBytes", entry.sizeBytes)
                },
            )
        }

    return JSONObject().apply {
        put("isConnected", metadata.isConnected)
        put("folderId", metadata.folderId ?: JSONObject.NULL)
        put("startPageToken", metadata.startPageToken ?: JSONObject.NULL)
        put("lastSyncEpochMs", metadata.lastSyncEpochMs)
        put("files", filesArray)
    }.toString(2)
}

internal fun parseDriveSyncMetadata(json: String): DriveSyncMetadata {
    val root = JSONObject(json)
    val filesMap = LinkedHashMap<String, SyncedFileEntry>()
    val filesArray = root.optJSONArray("files") ?: JSONArray()
    for (i in 0 until filesArray.length()) {
        val item = filesArray.optJSONObject(i) ?: continue
        val driveFileId = item.optString("driveFileId").takeIf { it.isNotEmpty() } ?: continue
        val localFileName = item.optString("localFileName").takeIf { it.isNotEmpty() } ?: continue
        filesMap[driveFileId] = SyncedFileEntry(
            driveFileId = driveFileId,
            localFileName = localFileName,
            modifiedTime = item.optString("modifiedTime", ""),
            sizeBytes = item.optLong("sizeBytes", 0L),
        )
    }

    val folderId = root.optString("folderId", "").takeIf { it.isNotEmpty() && !root.isNull("folderId") }
    val startPageToken = root.optString("startPageToken", "")
        .takeIf { it.isNotEmpty() && !root.isNull("startPageToken") }

    return DriveSyncMetadata(
        isConnected = root.optBoolean("isConnected", false),
        folderId = folderId,
        startPageToken = startPageToken,
        lastSyncEpochMs = root.optLong("lastSyncEpochMs", 0L),
        filesByDriveId = filesMap,
    )
}

internal fun sanitizeDriveFileName(rawName: String, fallbackName: String): String {
    val baseOnly = rawName
        .replace('\\', '/')
        .substringAfterLast('/')
        .replace(Regex("[\\x00-\\x1F\\x7F<>:\"|?*]"), "_")
        .trim()
        .trimStart('.')
        .trim()

    val safeBase = if (baseOnly.isEmpty() || baseOnly == "." || baseOnly == "..") {
        fallbackName
    } else {
        baseOnly
    }

    val withExtension = if (safeBase.lowercase().endsWith(".wav")) {
        safeBase
    } else {
        "$safeBase.wav"
    }

    return if (withExtension.length <= 120) {
        withExtension
    } else {
        val stem = withExtension.removeSuffix(".wav").take(116).trimEnd()
        "$stem.wav"
    }
}

internal fun resolveUniqueLocalFileName(
    recordingsDir: File,
    desiredName: String,
    currentName: String,
): String {
    if (desiredName == currentName) return currentName
    var candidate = desiredName
    val stem = desiredName.removeSuffix(".wav")
    var suffix = 1
    while (File(recordingsDir, candidate).exists() && candidate != currentName) {
        candidate = "${stem}_$suffix.wav"
        suffix++
    }
    return candidate
}
