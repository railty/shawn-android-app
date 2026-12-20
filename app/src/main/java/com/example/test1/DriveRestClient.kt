package com.example.test1

import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.UUID

internal class DriveHttpException(
    val statusCode: Int,
    message: String,
) : IOException("Drive API HTTP $statusCode: $message")

internal data class DriveFileInfo(
    val id: String,
    val name: String,
    val mimeType: String = "",
    val trashed: Boolean = false,
    val modifiedTime: String = "",
    val sizeBytes: Long = 0L,
)

internal data class DriveChange(
    val fileId: String,
    val removed: Boolean,
    val file: DriveFileInfo?,
)

internal data class DriveChangesResult(
    val changes: List<DriveChange>,
    val newStartPageToken: String,
)

internal class DriveRestClient {
    fun findOrCreateFolder(accessToken: String, folderName: String): String {
        val existingId = findFolder(accessToken, folderName)
        if (existingId != null) return existingId

        val payload = JSONObject().apply {
            put("name", folderName)
            put("mimeType", FOLDER_MIME_TYPE)
        }.toString()

        val response = executeJsonRequest(
            method = "POST",
            urlString = "$DRIVE_API_BASE/files?fields=id,name",
            accessToken = accessToken,
            jsonBody = payload,
        )
        return response.getString("id")
    }

    fun isFolderActive(accessToken: String, folderId: String): Boolean {
        return try {
            val response = executeJsonRequest(
                method = "GET",
                urlString = "$DRIVE_API_BASE/files/${urlEncode(folderId)}?fields=id,trashed,mimeType",
                accessToken = accessToken,
            )
            !response.optBoolean("trashed", false) &&
                response.optString("mimeType") == FOLDER_MIME_TYPE
        } catch (e: DriveHttpException) {
            if (e.statusCode == 404) false else throw e
        }
    }

    fun uploadWavFile(
        accessToken: String,
        folderId: String,
        wavFile: File,
    ): DriveFileInfo {
        val boundary = "funtalk_${UUID.randomUUID().toString().replace("-", "")}"
        val metadataJson = JSONObject().apply {
            put("name", wavFile.name)
            put("mimeType", WAV_MIME_TYPE)
            put("parents", JSONArray().put(folderId))
        }.toString()

        val headerBytes = (
            "--$boundary\r\n" +
                "Content-Type: application/json; charset=UTF-8\r\n" +
                "\r\n" +
                metadataJson +
                "\r\n--$boundary\r\n" +
                "Content-Type: $WAV_MIME_TYPE\r\n" +
                "\r\n"
            ).toByteArray(Charsets.UTF_8)
        val footerBytes = "\r\n--$boundary--\r\n".toByteArray(Charsets.UTF_8)
        val totalLength = headerBytes.size.toLong() + wavFile.length() + footerBytes.size.toLong()

        val url = URL("$DRIVE_UPLOAD_BASE/files?uploadType=multipart&fields=id,name,modifiedTime,size")
        val connection = (url.openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            connectTimeout = CONNECT_TIMEOUT_MS
            readTimeout = UPLOAD_READ_TIMEOUT_MS
            doOutput = true
            setRequestProperty("Authorization", "Bearer $accessToken")
            setRequestProperty("Content-Type", "multipart/related; boundary=$boundary")
            setFixedLengthStreamingMode(totalLength)
        }

        return try {
            BufferedOutputStream(connection.outputStream).use { output ->
                output.write(headerBytes)
                FileInputStream(wavFile).use { input ->
                    val buffer = ByteArray(8192)
                    while (true) {
                        val read = input.read(buffer)
                        if (read < 0) break
                        output.write(buffer, 0, read)
                    }
                }
                output.write(footerBytes)
                output.flush()
            }

            val responseJson = readJsonResponse(connection)
            DriveFileInfo(
                id = responseJson.getString("id"),
                name = responseJson.optString("name", wavFile.name),
                mimeType = WAV_MIME_TYPE,
                trashed = false,
                modifiedTime = responseJson.optString("modifiedTime", ""),
                sizeBytes = responseJson.optString("size", "").toLongOrNull() ?: wavFile.length(),
            )
        } finally {
            connection.disconnect()
        }
    }

    fun getStartPageToken(accessToken: String): String {
        val response = executeJsonRequest(
            method = "GET",
            urlString = "$DRIVE_API_BASE/changes/startPageToken?fields=startPageToken",
            accessToken = accessToken,
        )
        return response.getString("startPageToken")
    }

    fun listChanges(accessToken: String, startPageToken: String): DriveChangesResult {
        val allChanges = ArrayList<DriveChange>()
        var pageToken: String? = startPageToken
        var newStartPageToken = startPageToken

        while (pageToken != null) {
            val fields = "newStartPageToken,nextPageToken," +
                "changes(fileId,removed,file(id,name,mimeType,trashed,modifiedTime,size))"
            val urlString = "$DRIVE_API_BASE/changes" +
                "?pageToken=${urlEncode(pageToken)}" +
                "&spaces=drive" +
                "&includeRemoved=true" +
                "&pageSize=100" +
                "&fields=${urlEncode(fields)}"

            val response = executeJsonRequest(
                method = "GET",
                urlString = urlString,
                accessToken = accessToken,
            )

            val changesArray = response.optJSONArray("changes") ?: JSONArray()
            for (i in 0 until changesArray.length()) {
                val obj = changesArray.optJSONObject(i) ?: continue
                val fileId = obj.optString("fileId").takeIf { it.isNotEmpty() } ?: continue
                val removed = obj.optBoolean("removed", false)
                val fileObj = obj.optJSONObject("file")
                val fileInfo = fileObj?.let {
                    DriveFileInfo(
                        id = it.optString("id", fileId),
                        name = it.optString("name", ""),
                        mimeType = it.optString("mimeType", ""),
                        trashed = it.optBoolean("trashed", false),
                        modifiedTime = it.optString("modifiedTime", ""),
                        sizeBytes = it.optString("size", "").toLongOrNull() ?: 0L,
                    )
                }
                allChanges.add(DriveChange(fileId = fileId, removed = removed, file = fileInfo))
            }

            val next = response.optString("nextPageToken", "").takeIf { it.isNotEmpty() }
            if (next != null) {
                pageToken = next
            } else {
                val freshToken = response.optString("newStartPageToken", "")
                    .takeIf { it.isNotEmpty() }
                if (freshToken != null) {
                    newStartPageToken = freshToken
                }
                pageToken = null
            }
        }

        return DriveChangesResult(
            changes = allChanges,
            newStartPageToken = newStartPageToken,
        )
    }

    private fun findFolder(accessToken: String, folderName: String): String? {
        val escaped = folderName.replace("\\", "\\\\").replace("'", "\\'")
        val query = "name = '$escaped' and mimeType = '$FOLDER_MIME_TYPE' and trashed = false"
        val urlString = "$DRIVE_API_BASE/files" +
            "?q=${urlEncode(query)}" +
            "&spaces=drive" +
            "&pageSize=1" +
            "&fields=${urlEncode("files(id,name)")}"

        val response = executeJsonRequest(
            method = "GET",
            urlString = urlString,
            accessToken = accessToken,
        )
        val files = response.optJSONArray("files") ?: return null
        if (files.length() == 0) return null
        return files.optJSONObject(0)?.optString("id")?.takeIf { it.isNotEmpty() }
    }

    private fun executeJsonRequest(
        method: String,
        urlString: String,
        accessToken: String,
        jsonBody: String? = null,
    ): JSONObject {
        val url = URL(urlString)
        val connection = (url.openConnection() as HttpURLConnection).apply {
            requestMethod = method
            connectTimeout = CONNECT_TIMEOUT_MS
            readTimeout = READ_TIMEOUT_MS
            setRequestProperty("Authorization", "Bearer $accessToken")
            if (jsonBody != null) {
                doOutput = true
                setRequestProperty("Content-Type", "application/json; charset=UTF-8")
            }
        }

        return try {
            if (jsonBody != null) {
                val bodyBytes = jsonBody.toByteArray(Charsets.UTF_8)
                connection.setFixedLengthStreamingMode(bodyBytes.size)
                connection.outputStream.use { output ->
                    output.write(bodyBytes)
                    output.flush()
                }
            }
            readJsonResponse(connection)
        } finally {
            connection.disconnect()
        }
    }

    private fun readJsonResponse(connection: HttpURLConnection): JSONObject {
        val code = connection.responseCode
        val stream = if (code in 200..299) connection.inputStream else connection.errorStream
        val text = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
        if (code !in 200..299) {
            val message = parseErrorMessage(text)
            throw DriveHttpException(code, message)
        }
        return if (text.isBlank()) JSONObject() else JSONObject(text)
    }

    private fun parseErrorMessage(body: String): String {
        if (body.isBlank()) return "Unknown error"
        return try {
            val root = JSONObject(body)
            root.optJSONObject("error")?.optString("message")?.takeIf { it.isNotEmpty() }
                ?: body.take(200)
        } catch (_: Exception) {
            body.take(200)
        }
    }

    private fun urlEncode(value: String): String = URLEncoder.encode(value, "UTF-8")

    companion object {
        private const val DRIVE_API_BASE = "https://www.googleapis.com/drive/v3"
        private const val DRIVE_UPLOAD_BASE = "https://www.googleapis.com/upload/drive/v3"
        private const val FOLDER_MIME_TYPE = "application/vnd.google-apps.folder"
        private const val WAV_MIME_TYPE = "audio/wav"
        private const val CONNECT_TIMEOUT_MS = 15_000
        private const val READ_TIMEOUT_MS = 30_000
        private const val UPLOAD_READ_TIMEOUT_MS = 60_000
    }
}
