package com.railty.shawnandroidapp

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Matrix
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Extracts real frames from a picked video clip at up to 20 fps, runs MediaPipe Face Landmarker
 * on each frame, stores every frame as a JPEG, and calibrates the clip's expression ranges.
 */
object FaceVideoImporter {
    private const val MAX_CLIP_DURATION_MS = 25_000L
    private const val MAX_FRAME_DIM = 512

    suspend fun importClip(
        context: Context,
        uri: Uri,
        clipId: String,
        label: String,
        engine: FaceLandmarkerEngine,
        store: FaceClipStore,
        onProgress: (Float, String) -> Unit,
    ): Result<FaceClipData> = withContext(Dispatchers.IO) {
        val retriever = MediaMetadataRetriever()
        try {
            retriever.setDataSource(context, uri)
            val durationMs = retriever.extractMetadata(
                MediaMetadataRetriever.METADATA_KEY_DURATION,
            )?.toLongOrNull() ?: 0L

            if (durationMs <= 0L) {
                return@withContext Result.failure(
                    IllegalArgumentException("Could not read duration from this video clip."),
                )
            }

            val clippedDurationMs = min(durationMs, MAX_CLIP_DURATION_MS)
            val intervalMs = FilmSchedule.FRAME_INTERVAL_MS
            val totalSteps = ((clippedDurationMs / intervalMs).toInt()).coerceAtLeast(1)
            val clipDir = store.prepareClipDir(clipId)
            val rawFrames = ArrayList<FaceFrameRecord>(totalSteps)
            var frameWidth = 0
            var frameHeight = 0

            for (step in 0 until totalSteps) {
                val timestampMs = step * intervalMs
                val rawBitmap = extractScaledFrame(retriever, timestampMs * 1000L)
                if (rawBitmap != null) {
                    val analyzed = engine.analyze(rawBitmap)
                    if (analyzed != null) {
                        val saved = store.saveFrame(clipDir, rawFrames.size, rawBitmap)
                        if (frameWidth == 0) {
                            frameWidth = rawBitmap.width
                            frameHeight = rawBitmap.height
                        }
                        rawFrames.add(
                            FaceFrameRecord(
                                index = rawFrames.size,
                                timestampMs = timestampMs,
                                imagePath = saved.absolutePath,
                                raw = analyzed,
                            ),
                        )
                    }
                    rawBitmap.recycle()
                }
                val progress = (step + 1).toFloat() / totalSteps
                if (step % 2 == 0 || step == totalSteps - 1) {
                    onProgress(
                        progress,
                        "Sorting frame ${step + 1}/$totalSteps (${rawFrames.size} faces found)…",
                    )
                }
            }

            if (rawFrames.size < 3) {
                return@withContext Result.failure(
                    IllegalStateException(
                        "Found too few face frames (${rawFrames.size}). Pick a clear, front-lit clip.",
                    ),
                )
            }

            val calibrated = ExpressionCalibrator.calibrateClip(
                clipId = clipId,
                label = label,
                rawFrames = rawFrames,
                width = frameWidth,
                height = frameHeight,
            )
            Result.success(calibrated)
        } catch (e: Exception) {
            Result.failure(e)
        } finally {
            try {
                retriever.release()
            } catch (_: Exception) {
            }
        }
    }

    private fun extractScaledFrame(
        retriever: MediaMetadataRetriever,
        timeUs: Long,
    ): Bitmap? {
        val frame = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            retriever.getScaledFrameAtTime(
                timeUs,
                MediaMetadataRetriever.OPTION_CLOSEST,
                MAX_FRAME_DIM,
                MAX_FRAME_DIM,
            )
        } else {
            retriever.getFrameAtTime(timeUs, MediaMetadataRetriever.OPTION_CLOSEST)
                ?.let { scaleDown(it, MAX_FRAME_DIM) }
        } ?: return null

        return if (frame.width > MAX_FRAME_DIM || frame.height > MAX_FRAME_DIM) {
            scaleDown(frame, MAX_FRAME_DIM)
        } else {
            frame
        }
    }

    internal fun scaleDown(source: Bitmap, maxDim: Int): Bitmap {
        val w = source.width
        val h = source.height
        val largest = maxOf(w, h)
        if (largest <= maxDim) return source
        val scale = maxDim.toFloat() / largest.toFloat()
        val newW = (w * scale).roundToInt().coerceAtLeast(1)
        val newH = (h * scale).roundToInt().coerceAtLeast(1)
        val scaled = Bitmap.createScaledBitmap(source, newW, newH, true)
        if (scaled !== source) source.recycle()
        return scaled
    }

    /**
     * Rotates and optionally horizontally mirrors a camera-captured frame into an upright
     * scaled Bitmap ready for MediaPipe and JPEG storage.
     */
    fun normalizeCameraBitmap(
        source: Bitmap,
        rotationDegrees: Int,
        mirrorHorizontal: Boolean,
        maxDim: Int = MAX_FRAME_DIM,
    ): Bitmap {
        val matrix = Matrix()
        if (rotationDegrees != 0) {
            matrix.postRotate(rotationDegrees.toFloat())
        }
        val rotatedW = if (rotationDegrees % 180 != 0) source.height else source.width
        val rotatedH = if (rotationDegrees % 180 != 0) source.width else source.height
        val largest = maxOf(rotatedW, rotatedH).coerceAtLeast(1)
        val scale = if (largest > maxDim) maxDim.toFloat() / largest else 1f
        if (scale != 1f) {
            matrix.postScale(scale, scale)
        }
        if (mirrorHorizontal) {
            matrix.postScale(-1f, 1f)
        }
        val result = Bitmap.createBitmap(
            source,
            0,
            0,
            source.width,
            source.height,
            matrix,
            true,
        )
        return if (result !== source) result else source.copy(Bitmap.Config.ARGB_8888, false)
    }
}
