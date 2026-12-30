package com.railty.shawnandroidapp

import android.content.Context
import android.graphics.Bitmap
import android.util.Log
import com.google.mediapipe.framework.image.BitmapImageBuilder
import com.google.mediapipe.tasks.core.BaseOptions
import com.google.mediapipe.tasks.vision.core.RunningMode
import com.google.mediapipe.tasks.vision.facelandmarker.FaceLandmarker
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL

/**
 * Wraps Google's official MediaPipe Face Landmarker with blendshapes and facial
 * transformation matrixes enabled. Downloads the official task model once from
 * Google's MediaPipe model host into app-private storage.
 */
class FaceLandmarkerEngine(context: Context) {
    private val appContext = context.applicationContext
    private val lock = Any()
    private var landmarker: FaceLandmarker? = null

    val isReady: Boolean
        get() = synchronized(lock) { landmarker != null }

    fun getModelFile(): File {
        val dir = File(appContext.filesDir, "models")
        if (!dir.exists()) dir.mkdirs()
        return File(dir, MODEL_FILE_NAME)
    }

    suspend fun ensureInitialized(
        onProgress: (Float, String) -> Unit = { _, _ -> },
    ): Result<Unit> = withContext(Dispatchers.IO) {
        synchronized(lock) {
            if (landmarker != null) return@withContext Result.success(Unit)
        }
        try {
            val modelFile = getModelFile()
            if (!modelFile.exists() || modelFile.length() < MIN_VALID_MODEL_BYTES) {
                onProgress(0f, "Downloading MediaPipe Face Landmarker model…")
                downloadModel(modelFile) { progress ->
                    onProgress(
                        progress,
                        "Downloading Face Landmarker… ${(progress * 100).toInt()}%",
                    )
                }
            }
            onProgress(1f, "Initializing Face Landmarker…")
            val created = createLandmarker(modelFile)
            synchronized(lock) {
                landmarker?.close()
                landmarker = created
            }
            Result.success(Unit)
        } catch (e: Exception) {
            Log.e(TAG, "Failed to initialize FaceLandmarker", e)
            Result.failure(e)
        }
    }

    private fun downloadModel(
        destination: File,
        onProgress: (Float) -> Unit,
    ) {
        val tmpFile = File(destination.parentFile, "${destination.name}.tmp")
        var connection: HttpURLConnection? = null
        try {
            connection = (URL(OFFICIAL_MODEL_URL).openConnection() as HttpURLConnection).apply {
                connectTimeout = 15_000
                readTimeout = 30_000
                instanceFollowRedirects = true
            }
            connection.connect()
            val code = connection.responseCode
            if (code !in 200..299) {
                throw IllegalStateException("Model download failed (HTTP $code).")
            }
            val totalBytes = connection.contentLengthLong.coerceAtLeast(0L)
            connection.inputStream.use { input ->
                FileOutputStream(tmpFile).use { output ->
                    val buffer = ByteArray(32 * 1024)
                    var copied = 0L
                    var read = input.read(buffer)
                    while (read != -1) {
                        output.write(buffer, 0, read)
                        copied += read
                        if (totalBytes > 0L) {
                            onProgress((copied.toFloat() / totalBytes).coerceIn(0f, 1f))
                        }
                        read = input.read(buffer)
                    }
                    output.flush()
                }
            }
            if (tmpFile.length() < MIN_VALID_MODEL_BYTES) {
                throw IllegalStateException("Downloaded model file appears incomplete.")
            }
            if (destination.exists()) destination.delete()
            if (!tmpFile.renameTo(destination)) {
                tmpFile.copyTo(destination, overwrite = true)
                tmpFile.delete()
            }
        } catch (e: Exception) {
            if (tmpFile.exists()) tmpFile.delete()
            throw e
        } finally {
            connection?.disconnect()
        }
    }

    private fun createLandmarker(modelFile: File): FaceLandmarker {
        val baseOptions = BaseOptions.builder()
            .setModelAssetPath(modelFile.absolutePath)
            .build()
        val options = FaceLandmarker.FaceLandmarkerOptions.builder()
            .setBaseOptions(baseOptions)
            .setRunningMode(RunningMode.IMAGE)
            .setNumFaces(1)
            .setMinFaceDetectionConfidence(0.45f)
            .setMinFacePresenceConfidence(0.45f)
            .setMinTrackingConfidence(0.45f)
            .setOutputFaceBlendshapes(true)
            .setOutputFacialTransformationMatrixes(true)
            .build()
        return FaceLandmarker.createFromOptions(appContext, options)
    }

    /**
     * Synchronously analyzes a single upright ARGB_8888 Bitmap and extracts raw expressions.
     * Returns null when no face is detected or the engine is not initialized.
     */
    fun analyze(bitmap: Bitmap): RawExpressionVector? {
        val active = synchronized(lock) { landmarker } ?: return null
        val argbBitmap = if (bitmap.config == Bitmap.Config.ARGB_8888) {
            bitmap
        } else {
            bitmap.copy(Bitmap.Config.ARGB_8888, false)
        }
        return try {
            val mpImage = BitmapImageBuilder(argbBitmap).build()
            val result = synchronized(lock) {
                active.detect(mpImage)
            }
            if (result.faceLandmarks().isEmpty()) return null

            val blendshapesMap = buildMap<String, Float> {
                val categories = result.faceBlendshapes().orElse(emptyList()).firstOrNull()
                if (categories != null) {
                    for (cat in categories) {
                        put(cat.categoryName(), cat.score())
                    }
                }
            }

            val matrix = result.facialTransformationMatrixes()
                .orElse(emptyList())
                .firstOrNull()

            val landmarks = result.faceLandmarks().first()
            val fallbackYaw = if (landmarks.size > 454) {
                BlendshapeExtractor.estimateYawFromLandmarks(
                    noseX = landmarks[1].x(),
                    leftCheekX = landmarks[234].x(),
                    rightCheekX = landmarks[454].x(),
                )
            } else {
                0f
            }

            BlendshapeExtractor.extract(
                blendshapes = blendshapesMap,
                transformMatrix = matrix,
                fallbackYawDeg = fallbackYaw,
            )
        } catch (e: Exception) {
            Log.w(TAG, "Face analysis failed on frame", e)
            null
        } finally {
            if (argbBitmap !== bitmap) {
                argbBitmap.recycle()
            }
        }
    }

    fun close() {
        synchronized(lock) {
            try {
                landmarker?.close()
            } catch (_: Exception) {
            }
            landmarker = null
        }
    }

    companion object {
        private const val TAG = "FaceLandmarkerEngine"
        private const val MODEL_FILE_NAME = "face_landmarker.task"
        private const val MIN_VALID_MODEL_BYTES = 100_000L
        const val OFFICIAL_MODEL_URL =
            "https://storage.googleapis.com/mediapipe-models/face_landmarker/face_landmarker/float16/1/face_landmarker.task"
    }
}
