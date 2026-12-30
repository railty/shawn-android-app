package com.railty.shawnandroidapp

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.provider.OpenableColumns
import android.util.Log
import androidx.camera.core.AspectRatio
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.MirrorMode
import androidx.camera.core.Preview
import androidx.camera.core.resolutionselector.AspectRatioStrategy
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.video.FallbackStrategy
import androidx.camera.video.FileOutputOptions
import androidx.camera.video.Quality
import androidx.camera.video.QualitySelector
import androidx.camera.video.Recorder
import androidx.camera.video.Recording
import androidx.camera.video.VideoCapture
import androidx.camera.video.VideoRecordEvent
import androidx.camera.view.PreviewView
import androidx.core.content.ContextCompat
import androidx.lifecycle.LifecycleOwner
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.atomic.AtomicInteger

data class SavedVideo(
    val file: File,
    val durationMs: Long,
    val sizeBytes: Long,
    val width: Int = 0,
    val height: Int = 0,
) {
    val name: String get() = file.name
    val path: String get() = file.absolutePath
    val durationSec: Float get() = durationMs / 1000f
}

data class SavedPhoto(
    val file: File,
    val sizeBytes: Long,
    val width: Int = 0,
    val height: Int = 0,
) {
    val name: String get() = file.name
    val path: String get() = file.absolutePath
}

internal fun formatPhotoDisplayName(fileName: String): String {
    val match = Regex("^photo_(\\d{8}_\\d{6}_\\d{3})(?:_\\d+)?\\.jpg$", RegexOption.IGNORE_CASE)
        .matchEntire(fileName)
        ?: return fileName
    return try {
        val parser = SimpleDateFormat("yyyyMMdd_HHmmss_SSS", Locale.US)
        val parsed = parser.parse(match.groupValues[1]) ?: return fileName
        SimpleDateFormat("MMM d, HH:mm:ss", Locale.US).format(parsed)
    } catch (_: Exception) {
        fileName
    }
}

internal fun formatVideoDisplayName(fileName: String): String {
    val match = Regex("^video_(\\d{8}_\\d{6}_\\d{3})(?:_\\d+)?\\.mp4$", RegexOption.IGNORE_CASE)
        .matchEntire(fileName)
        ?: return fileName
    return try {
        val parser = SimpleDateFormat("yyyyMMdd_HHmmss_SSS", Locale.US)
        val parsed = parser.parse(match.groupValues[1]) ?: return fileName
        SimpleDateFormat("MMM d, HH:mm:ss", Locale.US).format(parsed)
    } catch (_: Exception) {
        fileName
    }
}

internal fun formatDurationClock(durationMs: Long): String {
    val totalSeconds = (durationMs / 1000L).coerceAtLeast(0L)
    val hours = totalSeconds / 3600L
    val minutes = (totalSeconds % 3600L) / 60L
    val seconds = totalSeconds % 60L
    return if (hours > 0L) {
        String.format(Locale.US, "%d:%02d:%02d", hours, minutes, seconds)
    } else {
        String.format(Locale.US, "%02d:%02d", minutes, seconds)
    }
}

internal fun formatResolution(width: Int, height: Int): String =
    if (width > 0 && height > 0) "${width}x${height}" else ""

internal const val DEFAULT_PORTRAIT_VIDEO_ASPECT_RATIO = 9f / 16f
internal const val DEFAULT_LANDSCAPE_VIDEO_ASPECT_RATIO = 16f / 9f

internal fun computeDisplayAspectRatio(
    width: Int,
    height: Int,
    rotationDegrees: Int = 0,
    fallback: Float = DEFAULT_PORTRAIT_VIDEO_ASPECT_RATIO,
): Float {
    if (width <= 0 || height <= 0) return fallback
    val normalizedRotation = ((rotationDegrees % 360) + 360) % 360
    val (displayWidth, displayHeight) = if (normalizedRotation == 90 || normalizedRotation == 270) {
        height to width
    } else {
        width to height
    }
    return (displayWidth.toFloat() / displayHeight.toFloat()).coerceIn(0.4f, 2.5f)
}

class VideoRecorder {
    private val bindGeneration = AtomicInteger(0)
    private var videoCapture: VideoCapture<Recorder>? = null
    private var imageCapture: ImageCapture? = null
    private var activeRecording: Recording? = null
    private var activeTempFile: File? = null
    private var activeFinalFile: File? = null

    private val _isCameraReady = MutableStateFlow(false)
    val isCameraReady: StateFlow<Boolean> = _isCameraReady.asStateFlow()

    private val _isCapturingPhoto = MutableStateFlow(false)
    val isCapturingPhoto: StateFlow<Boolean> = _isCapturingPhoto.asStateFlow()

    private val _photos = MutableStateFlow<List<SavedPhoto>>(emptyList())
    val photos: StateFlow<List<SavedPhoto>> = _photos.asStateFlow()

    private val _selectedPhotoPath = MutableStateFlow<String?>(null)
    val selectedPhotoPath: StateFlow<String?> = _selectedPhotoPath.asStateFlow()

    private val _previewAspectRatio = MutableStateFlow(DEFAULT_PORTRAIT_VIDEO_ASPECT_RATIO)
    val previewAspectRatio: StateFlow<Float> = _previewAspectRatio.asStateFlow()

    private val _isStarting = MutableStateFlow(false)
    val isStarting: StateFlow<Boolean> = _isStarting.asStateFlow()

    private val _isRecording = MutableStateFlow(false)
    val isRecording: StateFlow<Boolean> = _isRecording.asStateFlow()

    private val _recordingDurationMs = MutableStateFlow(0L)
    val recordingDurationMs: StateFlow<Long> = _recordingDurationMs.asStateFlow()

    private val _useFrontCamera = MutableStateFlow(false)
    val useFrontCamera: StateFlow<Boolean> = _useFrontCamera.asStateFlow()

    private val _canSwitchCamera = MutableStateFlow(false)
    val canSwitchCamera: StateFlow<Boolean> = _canSwitchCamera.asStateFlow()

    private val _includeAudio = MutableStateFlow(true)
    val includeAudio: StateFlow<Boolean> = _includeAudio.asStateFlow()

    private val _errorMessage = MutableStateFlow<String?>(null)
    val errorMessage: StateFlow<String?> = _errorMessage.asStateFlow()

    private val _lastSavedFilePath = MutableStateFlow<String?>(null)
    val lastSavedFilePath: StateFlow<String?> = _lastSavedFilePath.asStateFlow()

    private val _videos = MutableStateFlow<List<SavedVideo>>(emptyList())
    val videos: StateFlow<List<SavedVideo>> = _videos.asStateFlow()

    private val _selectedVideoPath = MutableStateFlow<String?>(null)
    val selectedVideoPath: StateFlow<String?> = _selectedVideoPath.asStateFlow()

    fun bindCamera(
        context: Context,
        lifecycleOwner: LifecycleOwner,
        previewView: PreviewView,
        useFront: Boolean,
    ) {
        val appContext = context.applicationContext
        val generation = bindGeneration.incrementAndGet()
        _isCameraReady.value = false

        if (ContextCompat.checkSelfPermission(appContext, Manifest.permission.CAMERA) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            return
        }

        val cameraProviderFuture = ProcessCameraProvider.getInstance(appContext)
        cameraProviderFuture.addListener(
            {
                if (bindGeneration.get() != generation) return@addListener
                try {
                    val cameraProvider = cameraProviderFuture.get()
                    val hasBack = cameraProvider.hasCamera(CameraSelector.DEFAULT_BACK_CAMERA)
                    val hasFront = cameraProvider.hasCamera(CameraSelector.DEFAULT_FRONT_CAMERA)
                    _canSwitchCamera.value = hasBack && hasFront

                    val cameraSelector = when {
                        useFront && hasFront -> CameraSelector.DEFAULT_FRONT_CAMERA
                        !useFront && hasBack -> CameraSelector.DEFAULT_BACK_CAMERA
                        hasBack -> {
                            _useFrontCamera.value = false
                            CameraSelector.DEFAULT_BACK_CAMERA
                        }
                        hasFront -> {
                            _useFrontCamera.value = true
                            CameraSelector.DEFAULT_FRONT_CAMERA
                        }
                        else -> {
                            _errorMessage.value = "No camera available on this device."
                            return@addListener
                        }
                    }

                    val resolutionSelector = ResolutionSelector.Builder()
                        .setAspectRatioStrategy(AspectRatioStrategy.RATIO_16_9_FALLBACK_AUTO_STRATEGY)
                        .build()

                    val preview = Preview.Builder()
                        .setResolutionSelector(resolutionSelector)
                        .build()
                        .also {
                            it.surfaceProvider = previewView.surfaceProvider
                        }

                    val qualitySelector = QualitySelector.from(
                        Quality.HD,
                        FallbackStrategy.higherQualityOrLowerThan(Quality.SD),
                    )
                    val recorder = Recorder.Builder()
                        .setQualitySelector(qualitySelector)
                        .setAspectRatio(AspectRatio.RATIO_16_9)
                        .build()
                    val newVideoCapture = VideoCapture.Builder(recorder)
                        .setMirrorMode(MirrorMode.MIRROR_MODE_ON_FRONT_ONLY)
                        .build()

                    val newImageCapture = ImageCapture.Builder()
                        .setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY)
                        .build()

                    cameraProvider.unbindAll()
                    var boundImageCapture: ImageCapture? = newImageCapture
                    try {
                        cameraProvider.bindToLifecycle(
                            lifecycleOwner,
                            cameraSelector,
                            preview,
                            newVideoCapture,
                            newImageCapture,
                        )
                    } catch (e: Exception) {
                        Log.w(TAG, "Falling back to Preview + VideoCapture without ImageCapture", e)
                        boundImageCapture = null
                        cameraProvider.unbindAll()
                        cameraProvider.bindToLifecycle(
                            lifecycleOwner,
                            cameraSelector,
                            preview,
                            newVideoCapture,
                        )
                    }

                    val isLandscape = context.resources.configuration.orientation ==
                        Configuration.ORIENTATION_LANDSCAPE
                    val fallbackRatio = if (isLandscape) {
                        DEFAULT_LANDSCAPE_VIDEO_ASPECT_RATIO
                    } else {
                        DEFAULT_PORTRAIT_VIDEO_ASPECT_RATIO
                    }
                    val resolutionInfo = newVideoCapture.resolutionInfo ?: preview.resolutionInfo
                    _previewAspectRatio.value = if (resolutionInfo != null) {
                        computeDisplayAspectRatio(
                            width = resolutionInfo.resolution.width,
                            height = resolutionInfo.resolution.height,
                            rotationDegrees = resolutionInfo.rotationDegrees,
                            fallback = fallbackRatio,
                        )
                    } else {
                        fallbackRatio
                    }

                    videoCapture = newVideoCapture
                    imageCapture = boundImageCapture
                    _isCameraReady.value = true
                    _errorMessage.value = null
                } catch (e: Exception) {
                    Log.e(TAG, "Failed to bind camera use cases", e)
                    videoCapture = null
                    imageCapture = null
                    _isCameraReady.value = false
                    _errorMessage.value = "Unable to start camera preview: ${e.message ?: "unknown error"}"
                }
            },
            ContextCompat.getMainExecutor(appContext),
        )
    }

    fun unbindCamera(context: Context) {
        bindGeneration.incrementAndGet()
        stopRecording()
        videoCapture = null
        imageCapture = null
        _isCameraReady.value = false

        val appContext = context.applicationContext
        val cameraProviderFuture = ProcessCameraProvider.getInstance(appContext)
        cameraProviderFuture.addListener(
            {
                try {
                    cameraProviderFuture.get().unbindAll()
                } catch (e: Exception) {
                    Log.w(TAG, "Failed to unbind camera", e)
                }
            },
            ContextCompat.getMainExecutor(appContext),
        )
    }

    fun toggleCamera() {
        if (_isRecording.value || _isStarting.value || !_canSwitchCamera.value) return
        _useFrontCamera.value = !_useFrontCamera.value
    }

    fun toggleIncludeAudio() {
        if (_isRecording.value || _isStarting.value) return
        _includeAudio.value = !_includeAudio.value
    }

    fun clearError() {
        _errorMessage.value = null
    }

    fun startRecording(context: Context, hasMicPermission: Boolean) {
        val appContext = context.applicationContext
        if (activeRecording != null || _isStarting.value) return

        if (ContextCompat.checkSelfPermission(appContext, Manifest.permission.CAMERA) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            _errorMessage.value = "Camera permission is required to record video."
            return
        }

        val capture = videoCapture
        if (capture == null) {
            _errorMessage.value = "Camera is still initializing. Please wait a moment."
            return
        }

        val videosDir = File(appContext.filesDir, VIDEOS_DIR_NAME)
        if (!videosDir.exists() && !videosDir.mkdirs()) {
            _errorMessage.value = "Unable to create videos directory."
            return
        }

        val timestamp = SimpleDateFormat("yyyyMMdd_HHmmss_SSS", Locale.US).format(Date())
        var finalFile = File(videosDir, "video_$timestamp.mp4")
        var suffix = 1
        while (finalFile.exists()) {
            finalFile = File(videosDir, "video_${timestamp}_$suffix.mp4")
            suffix++
        }
        // Leading dot keeps in-progress recordings invisible to Drive sync and library scan.
        val tempFile = File(videosDir, ".${finalFile.name}")
        if (tempFile.exists()) tempFile.delete()

        val outputOptions = FileOutputOptions.Builder(tempFile).build()
        _errorMessage.value = null
        _isStarting.value = true
        _recordingDurationMs.value = 0L
        activeTempFile = tempFile
        activeFinalFile = finalFile

        try {
            // PendingRecording is immutable — reassign when enabling audio.
            var pendingRecording = capture.output.prepareRecording(appContext, outputOptions)
            val canRecordAudio = _includeAudio.value &&
                hasMicPermission &&
                ContextCompat.checkSelfPermission(appContext, Manifest.permission.RECORD_AUDIO) ==
                PackageManager.PERMISSION_GRANTED
            if (canRecordAudio) {
                pendingRecording = pendingRecording.withAudioEnabled()
            }

            activeRecording = pendingRecording.start(ContextCompat.getMainExecutor(appContext)) { event ->
                when (event) {
                    is VideoRecordEvent.Start -> {
                        _isStarting.value = false
                        _isRecording.value = true
                        _recordingDurationMs.value = 0L
                    }

                    is VideoRecordEvent.Status -> {
                        _recordingDurationMs.value =
                            event.recordingStats.recordedDurationNanos / 1_000_000L
                    }

                    is VideoRecordEvent.Finalize -> {
                        handleFinalize(appContext, event, tempFile, finalFile)
                    }
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed to start video recording", e)
            tempFile.delete()
            activeRecording = null
            activeTempFile = null
            activeFinalFile = null
            _isStarting.value = false
            _isRecording.value = false
            _errorMessage.value = "Unable to start recording: ${e.message ?: "unknown error"}"
        }
    }

    fun stopRecording() {
        val recording = activeRecording ?: return
        try {
            recording.stop()
        } catch (e: Exception) {
            Log.w(TAG, "Error stopping active video recording", e)
        }
    }

    private fun handleFinalize(
        appContext: Context,
        event: VideoRecordEvent.Finalize,
        tempFile: File,
        finalFile: File,
    ) {
        activeRecording = null
        if (activeTempFile == tempFile) {
            activeTempFile = null
            activeFinalFile = null
        }
        _isStarting.value = false
        _isRecording.value = false

        val hasUsableFile = tempFile.exists() && tempFile.length() > 0L
        val error = event.error
        val isSuccess = error == VideoRecordEvent.Finalize.ERROR_NONE && hasUsableFile

        if (!isSuccess) {
            tempFile.delete()
            val message = when (error) {
                VideoRecordEvent.Finalize.ERROR_NO_VALID_DATA ->
                    "Recording was too short to save. Try holding a little longer."
                VideoRecordEvent.Finalize.ERROR_SOURCE_INACTIVE ->
                    "Recording stopped because the camera became inactive."
                VideoRecordEvent.Finalize.ERROR_INSUFFICIENT_STORAGE ->
                    "Not enough storage space to save the video."
                VideoRecordEvent.Finalize.ERROR_NONE ->
                    "Recorded video file was empty."
                else ->
                    "Recording failed (error $error)."
            }
            _errorMessage.value = message
            Log.w(TAG, "Video recording finalize error=$error cause=${event.cause}")
            return
        }

        if (!tempFile.renameTo(finalFile)) {
            tempFile.delete()
            _errorMessage.value = "Unable to finalize saved video file."
            return
        }

        _lastSavedFilePath.value = finalFile.absolutePath
        _selectedVideoPath.value = finalFile.absolutePath
        _errorMessage.value = null
        refreshVideos(appContext, selectPath = finalFile.absolutePath)
        DriveSyncManager.onLocalRecordingSaved(appContext)
    }

    fun selectVideo(video: SavedVideo) {
        if (_isRecording.value || _isStarting.value) return
        _selectedVideoPath.value = video.path
        _errorMessage.value = null
    }

    fun refreshVideos(context: Context, selectPath: String? = null) {
        val appContext = context.applicationContext
        Thread {
            val loaded = scanVideos(appContext)
            _videos.value = loaded

            val desiredPath = selectPath ?: _selectedVideoPath.value
            val matched = desiredPath?.let { target -> loaded.firstOrNull { it.path == target } }
            _selectedVideoPath.value = when {
                matched != null -> matched.path
                loaded.isNotEmpty() -> loaded.first().path
                else -> null
            }
        }.apply {
            name = "VideoLibraryScan"
            isDaemon = true
            start()
        }
    }

    private fun scanVideos(context: Context): List<SavedVideo> {
        val videosDir = File(context.filesDir, VIDEOS_DIR_NAME)
        val files = videosDir.listFiles { file ->
            file.isFile &&
                !file.name.startsWith(".") &&
                file.length() > 0L &&
                file.extension.equals("mp4", ignoreCase = true)
        } ?: return emptyList()

        return files
            .sortedWith(
                compareByDescending<File> { it.lastModified() }
                    .thenByDescending { it.name },
            )
            .map { file ->
                val metadata = readVideoMetadata(file)
                SavedVideo(
                    file = file,
                    durationMs = metadata.durationMs,
                    sizeBytes = file.length(),
                    width = metadata.width,
                    height = metadata.height,
                )
            }
    }

    private data class VideoMetadata(
        val durationMs: Long = 0L,
        val width: Int = 0,
        val height: Int = 0,
    )

    private fun readVideoMetadata(file: File): VideoMetadata {
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(file.absolutePath)
            val durationMs = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
                ?.toLongOrNull() ?: 0L
            val rawWidth = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)
                ?.toIntOrNull() ?: 0
            val rawHeight = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)
                ?.toIntOrNull() ?: 0
            val rotation = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)
                ?.toIntOrNull() ?: 0
            val (width, height) = if (rotation == 90 || rotation == 270) {
                rawHeight to rawWidth
            } else {
                rawWidth to rawHeight
            }
            VideoMetadata(durationMs = durationMs, width = width, height = height)
        } catch (e: Exception) {
            Log.w(TAG, "Unable to read metadata for ${file.name}", e)
            VideoMetadata()
        } finally {
            try {
                retriever.release()
            } catch (_: Exception) {
            }
        }
    }

    fun takePhoto(context: Context) {
        val appContext = context.applicationContext
        if (_isCapturingPhoto.value || _isRecording.value || _isStarting.value) return

        if (ContextCompat.checkSelfPermission(appContext, Manifest.permission.CAMERA) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            _errorMessage.value = "Camera permission is required to take photos."
            return
        }

        val capture = imageCapture
        if (capture == null) {
            _errorMessage.value = if (_isCameraReady.value) {
                "Photo capture is not available alongside video on this camera."
            } else {
                "Camera is still initializing. Please wait a moment."
            }
            return
        }

        val photosDir = File(appContext.filesDir, PHOTOS_DIR_NAME)
        if (!photosDir.exists() && !photosDir.mkdirs()) {
            _errorMessage.value = "Unable to create photos directory."
            return
        }

        val timestamp = SimpleDateFormat("yyyyMMdd_HHmmss_SSS", Locale.US).format(Date())
        var finalFile = File(photosDir, "photo_$timestamp.jpg")
        var suffix = 1
        while (finalFile.exists()) {
            finalFile = File(photosDir, "photo_${timestamp}_$suffix.jpg")
            suffix++
        }
        val tempFile = File(photosDir, ".${finalFile.name}")
        if (tempFile.exists()) tempFile.delete()

        val outputOptions = ImageCapture.OutputFileOptions.Builder(tempFile).build()
        _isCapturingPhoto.value = true
        _errorMessage.value = null

        capture.takePicture(
            outputOptions,
            ContextCompat.getMainExecutor(appContext),
            object : ImageCapture.OnImageSavedCallback {
                override fun onImageSaved(outputFileResults: ImageCapture.OutputFileResults) {
                    _isCapturingPhoto.value = false
                    if (!tempFile.exists() || tempFile.length() == 0L || !tempFile.renameTo(finalFile)) {
                        tempFile.delete()
                        _errorMessage.value = "Unable to finalize saved photo file."
                        return
                    }
                    _lastSavedFilePath.value = finalFile.absolutePath
                    _selectedPhotoPath.value = finalFile.absolutePath
                    _errorMessage.value = null
                    refreshPhotos(appContext, selectPath = finalFile.absolutePath)
                    DriveSyncManager.onLocalRecordingSaved(appContext)
                }

                override fun onError(exception: ImageCaptureException) {
                    _isCapturingPhoto.value = false
                    tempFile.delete()
                    Log.w(TAG, "Photo capture failed", exception)
                    _errorMessage.value = "Photo capture failed: ${exception.message ?: "unknown error"}"
                }
            },
        )
    }

    fun selectPhoto(photo: SavedPhoto) {
        if (_isRecording.value || _isStarting.value || _isCapturingPhoto.value) return
        _selectedPhotoPath.value = photo.path
        _errorMessage.value = null
    }

    fun importPhotos(context: Context, uris: List<Uri>) {
        if (uris.isEmpty()) return
        val appContext = context.applicationContext
        Thread {
            val photosDir = File(appContext.filesDir, PHOTOS_DIR_NAME)
            if (!photosDir.exists() && !photosDir.mkdirs()) {
                _errorMessage.value = "Unable to create photos directory."
                return@Thread
            }
            var lastImportedPath: String? = null
            var importedCount = 0
            for (uri in uris) {
                try {
                    val bytes = appContext.contentResolver.openInputStream(uri)?.use { it.readBytes() }
                        ?: continue
                    if (bytes.isEmpty()) continue
                    val sourceName = resolveDisplayName(appContext, uri)
                    val preferredName = sourceName?.takeIf {
                        Regex("^photo_\\d{8}_\\d{6}_\\d{3}(?:_\\d+)?\\.jpg$", RegexOption.IGNORE_CASE)
                            .matches(it)
                    }
                    var finalFile = if (preferredName != null) {
                        File(photosDir, preferredName)
                    } else {
                        val timestamp = SimpleDateFormat("yyyyMMdd_HHmmss_SSS", Locale.US).format(Date())
                        File(photosDir, "photo_$timestamp.jpg")
                    }
                    if (finalFile.exists() && preferredName != null && finalFile.length() == bytes.size.toLong()) {
                        lastImportedPath = finalFile.absolutePath
                        importedCount++
                        continue
                    }
                    val stem = finalFile.nameWithoutExtension
                    var suffix = 1
                    while (finalFile.exists()) {
                        finalFile = File(photosDir, "${stem}_$suffix.jpg")
                        suffix++
                    }
                    val tempFile = File(photosDir, ".${finalFile.name}")
                    val isJpeg = bytes.size >= 2 && bytes[0] == 0xFF.toByte() && bytes[1] == 0xD8.toByte()
                    if (isJpeg) {
                        tempFile.writeBytes(bytes)
                    } else {
                        val decoded = BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: continue
                        try {
                            tempFile.outputStream().use { out ->
                                decoded.compress(Bitmap.CompressFormat.JPEG, 95, out)
                            }
                        } finally {
                            decoded.recycle()
                        }
                    }
                    if (tempFile.exists() && tempFile.length() > 0L && tempFile.renameTo(finalFile)) {
                        lastImportedPath = finalFile.absolutePath
                        importedCount++
                    } else {
                        tempFile.delete()
                    }
                } catch (e: Exception) {
                    Log.w(TAG, "Failed to import photo from $uri", e)
                }
            }
            if (importedCount > 0 && lastImportedPath != null) {
                _lastSavedFilePath.value = lastImportedPath
                _selectedPhotoPath.value = lastImportedPath
                _errorMessage.value = null
                refreshPhotos(appContext, selectPath = lastImportedPath)
                DriveSyncManager.onLocalRecordingSaved(appContext)
            } else {
                _errorMessage.value = "Unable to import selected photo(s)."
            }
        }.apply {
            name = "PhotoImport"
            isDaemon = true
            start()
        }
    }

    private fun resolveDisplayName(context: Context, uri: Uri): String? {
        return try {
            context.contentResolver.query(
                uri,
                arrayOf(OpenableColumns.DISPLAY_NAME),
                null,
                null,
                null,
            )?.use { cursor ->
                if (cursor.moveToFirst()) cursor.getString(0) else null
            }
        } catch (_: Exception) {
            null
        }
    }

    fun refreshPhotos(context: Context, selectPath: String? = null) {
        val appContext = context.applicationContext
        Thread {
            val loaded = scanPhotos(appContext)
            _photos.value = loaded

            val desiredPath = selectPath ?: _selectedPhotoPath.value
            val matched = desiredPath?.let { target -> loaded.firstOrNull { it.path == target } }
            _selectedPhotoPath.value = when {
                matched != null -> matched.path
                loaded.isNotEmpty() -> loaded.first().path
                else -> null
            }
        }.apply {
            name = "PhotoLibraryScan"
            isDaemon = true
            start()
        }
    }

    private fun scanPhotos(context: Context): List<SavedPhoto> {
        val photosDir = File(context.filesDir, PHOTOS_DIR_NAME)
        val files = photosDir.listFiles { file ->
            file.isFile &&
                !file.name.startsWith(".") &&
                file.length() > 0L &&
                file.extension.equals("jpg", ignoreCase = true)
        } ?: return emptyList()

        return files
            .sortedWith(
                compareByDescending<File> { it.lastModified() }
                    .thenByDescending { it.name },
            )
            .map { file ->
                val (width, height) = readPhotoDimensions(file)
                SavedPhoto(
                    file = file,
                    sizeBytes = file.length(),
                    width = width,
                    height = height,
                )
            }
    }

    private fun readPhotoDimensions(file: File): Pair<Int, Int> {
        return try {
            val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(file.absolutePath, options)
            val rawW = options.outWidth.coerceAtLeast(0)
            val rawH = options.outHeight.coerceAtLeast(0)
            val rotation = readExifRotationDegrees(file)
            if (rotation == 90 || rotation == 270) rawH to rawW else rawW to rawH
        } catch (e: Exception) {
            Log.w(TAG, "Unable to read photo dimensions for ${file.name}", e)
            0 to 0
        }
    }

    companion object {
        const val VIDEOS_DIR_NAME = "videos"
        const val PHOTOS_DIR_NAME = "photos"
        private const val TAG = "VideoRecorder"
    }
}

internal fun readExifRotationDegrees(file: File): Int {
    return try {
        when (ExifInterface(file.absolutePath).getAttributeInt(
            ExifInterface.TAG_ORIENTATION,
            ExifInterface.ORIENTATION_NORMAL,
        )) {
            ExifInterface.ORIENTATION_ROTATE_90 -> 90
            ExifInterface.ORIENTATION_ROTATE_180 -> 180
            ExifInterface.ORIENTATION_ROTATE_270 -> 270
            else -> 0
        }
    } catch (_: Exception) {
        0
    }
}

internal fun decodePhotoBitmap(file: File, maxDimension: Int = 1920): Bitmap? {
    return try {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, bounds)
        var sampleSize = 1
        val largest = maxOf(bounds.outWidth, bounds.outHeight)
        while (largest / sampleSize > maxDimension) {
            sampleSize *= 2
        }
        val decoded = BitmapFactory.decodeFile(
            file.absolutePath,
            BitmapFactory.Options().apply { inSampleSize = sampleSize },
        ) ?: return null
        val rotation = readExifRotationDegrees(file)
        if (rotation == 0) {
            decoded
        } else {
            val matrix = Matrix().apply { postRotate(rotation.toFloat()) }
            Bitmap.createBitmap(decoded, 0, 0, decoded.width, decoded.height, matrix, true)
                .also { if (it !== decoded) decoded.recycle() }
        }
    } catch (_: Exception) {
        null
    }
}
