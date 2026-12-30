package com.railty.shawnandroidapp

import android.content.Context
import android.content.Intent
import android.net.Uri
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

data class AppReleaseInfo(
    val version: String,
    val tag: String,
    val downloadUrl: String,
    val releasePageUrl: String,
    val assetName: String? = null,
)

data class AppUpdateStatus(
    val currentVersion: String = BuildConfig.VERSION_NAME,
    val isChecking: Boolean = false,
    val availableRelease: AppReleaseInfo? = null,
    val lastCheckedEpochMs: Long = 0L,
    val lastMessage: String? = null,
    val lastError: String? = null,
)

/**
 * Compares dot-separated version strings such as "1.0.2" vs "1.0.1" (with optional leading 'v').
 * Returns true if [remoteVersion] is strictly newer than [currentVersion].
 */
internal fun isNewerVersion(remoteVersion: String, currentVersion: String): Boolean {
    val remoteParts = parseVersionParts(remoteVersion)
    val currentParts = parseVersionParts(currentVersion)
    if (remoteParts.isEmpty() || currentParts.isEmpty()) return false
    val maxLen = maxOf(remoteParts.size, currentParts.size)
    for (i in 0 until maxLen) {
        val r = remoteParts.getOrElse(i) { 0 }
        val c = currentParts.getOrElse(i) { 0 }
        if (r > c) return true
        if (r < c) return false
    }
    return false
}

private fun parseVersionParts(version: String): List<Int> {
    val cleaned = version.trim().removePrefix("v").removePrefix("V")
    if (cleaned.isEmpty()) return emptyList()
    return cleaned.split('.').map { segment ->
        segment.takeWhile { it.isDigit() }.toIntOrNull() ?: 0
    }
}

object AppUpdateChecker {
    const val REPO_OWNER = "railty"
    const val REPO_NAME = "shawn-android-app"
    const val LATEST_RELEASE_API_URL =
        "https://api.github.com/repos/$REPO_OWNER/$REPO_NAME/releases/latest"
    private const val CHECK_INTERVAL_MS = 30L * 60L * 1000L

    private val _status = MutableStateFlow(AppUpdateStatus())
    val status: StateFlow<AppUpdateStatus> = _status.asStateFlow()

    @Volatile
    private var lastAutoCheckAtMs: Long = 0L

    fun checkForUpdate(force: Boolean = false) {
        if (_status.value.isChecking) return
        val now = System.currentTimeMillis()
        if (!force && now - lastAutoCheckAtMs < CHECK_INTERVAL_MS) return
        lastAutoCheckAtMs = now

        _status.value = _status.value.copy(
            isChecking = true,
            lastError = if (force) null else _status.value.lastError,
        )

        Thread {
            var connection: HttpURLConnection? = null
            try {
                connection = (URL(LATEST_RELEASE_API_URL).openConnection() as HttpURLConnection).apply {
                    requestMethod = "GET"
                    connectTimeout = 10_000
                    readTimeout = 10_000
                    setRequestProperty("Accept", "application/vnd.github+json")
                    setRequestProperty("User-Agent", "ShawnAndroidApp/${BuildConfig.VERSION_NAME}")
                }
                val code = connection.responseCode
                if (code !in 200..299) {
                    if (force) {
                        _status.value = _status.value.copy(
                            isChecking = false,
                            lastError = if (code == 404) {
                                "No published releases found yet."
                            } else {
                                "Update check failed (HTTP $code)."
                            },
                        )
                    } else {
                        _status.value = _status.value.copy(isChecking = false)
                    }
                    return@Thread
                }

                val body = connection.inputStream.bufferedReader().use { it.readText() }
                val json = JSONObject(body)
                val tag = json.optString("tag_name").trim()
                val releasePageUrl = json.optString("html_url").trim()
                val assets = json.optJSONArray("assets")
                var apkUrl = ""
                var apkName: String? = null
                if (assets != null) {
                    for (i in 0 until assets.length()) {
                        val asset = assets.optJSONObject(i) ?: continue
                        val name = asset.optString("name")
                        val url = asset.optString("browser_download_url")
                        if (name.endsWith(".apk", ignoreCase = true) && url.isNotBlank()) {
                            apkUrl = url
                            apkName = name
                            break
                        }
                    }
                }
                val downloadUrl = apkUrl.ifBlank { releasePageUrl }
                val remoteVersion = tag.removePrefix("v").removePrefix("V")
                val currentVersion = BuildConfig.VERSION_NAME
                val release = if (
                    remoteVersion.isNotBlank() &&
                    downloadUrl.isNotBlank() &&
                    isNewerVersion(remoteVersion, currentVersion)
                ) {
                    AppReleaseInfo(
                        version = remoteVersion,
                        tag = tag,
                        downloadUrl = downloadUrl,
                        releasePageUrl = releasePageUrl.ifBlank { downloadUrl },
                        assetName = apkName,
                    )
                } else {
                    null
                }

                _status.value = _status.value.copy(
                    currentVersion = currentVersion,
                    isChecking = false,
                    availableRelease = release,
                    lastCheckedEpochMs = System.currentTimeMillis(),
                    lastMessage = if (release != null) {
                        "Update available: v${release.version}"
                    } else {
                        "You're up to date."
                    },
                    lastError = null,
                )
            } catch (e: Exception) {
                if (force) {
                    _status.value = _status.value.copy(
                        isChecking = false,
                        lastError = "Unable to check for updates: ${e.message ?: "network error"}",
                    )
                } else {
                    _status.value = _status.value.copy(isChecking = false)
                }
            } finally {
                connection?.disconnect()
            }
        }.apply {
            name = "AppUpdateCheck"
            isDaemon = true
            start()
        }
    }

    fun openUpdate(context: Context, release: AppReleaseInfo) {
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(release.downloadUrl)).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
    }
}
