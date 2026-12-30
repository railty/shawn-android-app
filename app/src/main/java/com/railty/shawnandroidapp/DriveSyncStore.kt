package com.railty.shawnandroidapp

import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException

internal enum class SyncMediaType(
    val dirName: String,
    val extension: String,
    val mimeType: String,
) {
    AUDIO(dirName = "recordings", extension = ".wav", mimeType = "audio/wav"),
    VIDEO(dirName = "videos", extension = ".mp4", mimeType = "video/mp4"),
    PHOTO(dirName = "photos", extension = ".jpg", mimeType = "image/jpeg"),
}

internal data class SyncedFileEntry(
    val driveFileId: String,
    val localFileName: String,
    val modifiedTime: String = "",
    val sizeBytes: Long = 0L,
    val mediaType: SyncMediaType = SyncMediaType.AUDIO,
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
                    put("mediaType", entry.mediaType.name)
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
        val mediaType = parseSyncMediaType(item.optString("mediaType", SyncMediaType.AUDIO.name))
        filesMap[driveFileId] = SyncedFileEntry(
            driveFileId = driveFileId,
            localFileName = localFileName,
            modifiedTime = item.optString("modifiedTime", ""),
            sizeBytes = item.optLong("sizeBytes", 0L),
            mediaType = mediaType,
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

internal fun parseSyncMediaType(raw: String?): SyncMediaType =
    when (raw) {
        SyncMediaType.VIDEO.name -> SyncMediaType.VIDEO
        SyncMediaType.PHOTO.name -> SyncMediaType.PHOTO
        else -> SyncMediaType.AUDIO
    }

internal fun sanitizeDriveFileName(
    rawName: String,
    fallbackName: String,
    extension: String = ".wav",
): String {
    val normalizedExt = if (extension.startsWith(".")) {
        extension.lowercase()
    } else {
        ".${extension.lowercase()}"
    }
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

    val withExtension = if (safeBase.lowercase().endsWith(normalizedExt)) {
        safeBase
    } else {
        "$safeBase$normalizedExt"
    }

    return if (withExtension.length <= 120) {
        withExtension
    } else {
        val maxStemLen = (120 - normalizedExt.length).coerceAtLeast(1)
        val actualExt = withExtension.takeLast(normalizedExt.length)
        val stem = withExtension.dropLast(normalizedExt.length).take(maxStemLen).trimEnd()
        "$stem$actualExt"
    }
}

internal fun resolveUniqueLocalFileName(
    targetDir: File,
    desiredName: String,
    currentName: String,
    extension: String = ".wav",
): String {
    if (desiredName == currentName) return currentName
    val normalizedExt = if (extension.startsWith(".")) {
        extension.lowercase()
    } else {
        ".${extension.lowercase()}"
    }
    var candidate = desiredName
    val hasMatchingExt = desiredName.lowercase().endsWith(normalizedExt)
    val stem = if (hasMatchingExt) desiredName.dropLast(normalizedExt.length) else desiredName
    val extSuffix = if (hasMatchingExt) desiredName.takeLast(normalizedExt.length) else normalizedExt
    var suffix = 1
    while (File(targetDir, candidate).exists() && candidate != currentName) {
        candidate = "${stem}_$suffix$extSuffix"
        suffix++
    }
    return candidate
}
