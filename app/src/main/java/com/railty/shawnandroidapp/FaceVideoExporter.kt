package com.railty.shawnandroidapp

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.media.MediaMuxer
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.util.Log
import android.view.Surface
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class RecordedFaceStep(
    val timestampMs: Long,
    val primaryFramePath: String,
    val secondaryFramePath: String? = null,
)

data class ExportedFaceVideo(
    val file: File,
    val mimeType: String,
    val extension: String,
    val galleryUri: Uri?,
    val displayName: String,
)

/**
 * Encodes a recorded sequence of real photo frames into a video file (one per face).
 * Prefers WebM (VP8) via MediaMuxer.MUXER_OUTPUT_WEBM and falls back to MP4 (H.264)
 * when a device lacks a Surface-capable VP8 encoder.
 */
object FaceVideoExporter {
    private const val TAG = "FaceVideoExporter"
    private const val TIMEOUT_US = 10_000L
    private const val TARGET_BITRATE = 1_500_000
    private const val FRAME_RATE = FilmSchedule.TARGET_FPS

    suspend fun exportFaceSequence(
        context: Context,
        faceTag: String,
        framePaths: List<String>,
        timestampsMs: List<Long>,
        onProgress: (Float) -> Unit = {},
    ): Result<ExportedFaceVideo> = withContext(Dispatchers.IO) {
        if (framePaths.isEmpty()) {
            return@withContext Result.failure(IllegalArgumentException("No frames recorded to export."))
        }

        val sampleBounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(framePaths.first(), sampleBounds)
        val rawW = sampleBounds.outWidth.coerceAtLeast(160)
        val rawH = sampleBounds.outHeight.coerceAtLeast(160)
        val scale = minOf(1f, 512f / maxOf(rawW, rawH).toFloat())
        val width = ((rawW * scale).toInt() / 2 * 2).coerceAtLeast(160)
        val height = ((rawH * scale).toInt() / 2 * 2).coerceAtLeast(160)

        val outDir = File(context.getExternalFilesDir(Environment.DIRECTORY_MOVIES), "FaceChanger")
            .apply { mkdirs() }
        val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        val baseName = "face_${faceTag}_$stamp"

        val attempts = listOf(
            Triple(MediaFormat.MIMETYPE_VIDEO_VP8, MediaMuxer.OutputFormat.MUXER_OUTPUT_WEBM, "webm"),
            Triple(MediaFormat.MIMETYPE_VIDEO_AVC, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4, "mp4"),
        )

        var lastError: Exception? = null
        for ((mime, muxerFormat, ext) in attempts) {
            val file = File(outDir, "$baseName.$ext")
            try {
                encodeFrames(
                    outputFile = file,
                    mimeType = mime,
                    muxerFormat = muxerFormat,
                    width = width,
                    height = height,
                    framePaths = framePaths,
                    timestampsMs = timestampsMs,
                    onProgress = onProgress,
                )
                val galleryMime = if (ext == "webm") "video/webm" else "video/mp4"
                val galleryUri = saveToMediaStore(context, file, "$baseName.$ext", galleryMime)
                return@withContext Result.success(
                    ExportedFaceVideo(
                        file = file,
                        mimeType = galleryMime,
                        extension = ext,
                        galleryUri = galleryUri,
                        displayName = "$baseName.$ext",
                    ),
                )
            } catch (e: Exception) {
                Log.w(TAG, "Encoding as $ext ($mime) failed, trying fallback if available", e)
                if (file.exists()) file.delete()
                lastError = e
            }
        }
        Result.failure(lastError ?: IllegalStateException("Video export failed."))
    }

    /**
     * Encodes a filmed frame sequence as MP4 (H.264) inside app-private files/videos so
     * both the Video tab and Google Drive sync pick it up automatically. Uses a hidden
     * temp file until encoding finishes so DriveSyncManager never uploads a partial file.
     */
    suspend fun saveMp4ForDriveSync(
        context: Context,
        namePrefix: String,
        framePaths: List<String>,
        timestampsMs: List<Long>,
        onProgress: (Float) -> Unit = {},
    ): Result<File> = withContext(Dispatchers.IO) {
        if (framePaths.isEmpty()) {
            return@withContext Result.failure(IllegalArgumentException("No frames to save."))
        }

        val videosDir = File(context.filesDir, VideoRecorder.VIDEOS_DIR_NAME).apply { mkdirs() }
        val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        var finalFile = File(videosDir, "${namePrefix}_$stamp.mp4")
        var suffix = 2
        while (finalFile.exists()) {
            finalFile = File(videosDir, "${namePrefix}_${stamp}_$suffix.mp4")
            suffix++
        }
        val tempFile = File(videosDir, ".${finalFile.name}")

        val sampleBounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(framePaths.first(), sampleBounds)
        val rawW = sampleBounds.outWidth.coerceAtLeast(160)
        val rawH = sampleBounds.outHeight.coerceAtLeast(160)
        val scale = minOf(1f, 512f / maxOf(rawW, rawH).toFloat())
        val width = ((rawW * scale).toInt() / 2 * 2).coerceAtLeast(160)
        val height = ((rawH * scale).toInt() / 2 * 2).coerceAtLeast(160)

        try {
            encodeFrames(
                outputFile = tempFile,
                mimeType = MediaFormat.MIMETYPE_VIDEO_AVC,
                muxerFormat = MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4,
                width = width,
                height = height,
                framePaths = framePaths,
                timestampsMs = timestampsMs,
                onProgress = onProgress,
            )
            if (!tempFile.renameTo(finalFile)) {
                tempFile.copyTo(finalFile, overwrite = true)
                tempFile.delete()
            }
            Result.success(finalFile)
        } catch (e: Exception) {
            Log.e(TAG, "Failed to save MP4 for Drive sync", e)
            if (tempFile.exists()) tempFile.delete()
            Result.failure(e)
        }
    }

    private fun encodeFrames(
        outputFile: File,
        mimeType: String,
        muxerFormat: Int,
        width: Int,
        height: Int,
        framePaths: List<String>,
        timestampsMs: List<Long>,
        onProgress: (Float) -> Unit,
    ) {
        val format = MediaFormat.createVideoFormat(mimeType, width, height).apply {
            setInteger(
                MediaFormat.KEY_COLOR_FORMAT,
                MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface,
            )
            setInteger(MediaFormat.KEY_BIT_RATE, TARGET_BITRATE)
            setInteger(MediaFormat.KEY_FRAME_RATE, FRAME_RATE)
            setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)
        }

        val codec = MediaCodec.createEncoderByType(mimeType)
        val muxer = MediaMuxer(outputFile.absolutePath, muxerFormat)
        var surface: Surface? = null
        var muxerStarted = false
        var trackIndex = -1
        val bufferInfo = MediaCodec.BufferInfo()
        val paint = Paint(Paint.FILTER_BITMAP_FLAG)

        try {
            codec.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            surface = codec.createInputSurface()
            codec.start()

            fun drain(endOfStream: Boolean) {
                if (endOfStream) {
                    codec.signalEndOfInputStream()
                }
                while (true) {
                    val outputIndex = codec.dequeueOutputBuffer(bufferInfo, TIMEOUT_US)
                    when {
                        outputIndex == MediaCodec.INFO_TRY_AGAIN_LATER -> {
                            if (!endOfStream) break
                        }
                        outputIndex == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                            if (muxerStarted) {
                                throw IllegalStateException("Encoder output format changed twice.")
                            }
                            trackIndex = muxer.addTrack(codec.outputFormat)
                            muxer.start()
                            muxerStarted = true
                        }
                        outputIndex >= 0 -> {
                            val encoded = codec.getOutputBuffer(outputIndex)
                                ?: throw IllegalStateException("Encoder output buffer was null.")
                            if ((bufferInfo.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) != 0) {
                                bufferInfo.size = 0
                            }
                            if (bufferInfo.size > 0 && muxerStarted) {
                                encoded.position(bufferInfo.offset)
                                encoded.limit(bufferInfo.offset + bufferInfo.size)
                                muxer.writeSampleData(trackIndex, encoded, bufferInfo)
                            }
                            codec.releaseOutputBuffer(outputIndex, false)
                            if ((bufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                                break
                            }
                        }
                    }
                }
            }

            var lastPath: String? = null
            var lastBitmap: Bitmap? = null
            val destRect = Rect()
            val frameStepMs = (1000L / FRAME_RATE).coerceAtLeast(1L)

            try {
                for (i in framePaths.indices) {
                    val path = framePaths[i]
                    val bitmap = if (path == lastPath && lastBitmap != null && !lastBitmap.isRecycled) {
                        lastBitmap
                    } else {
                        lastBitmap?.recycle()
                        val decoded = BitmapFactory.decodeFile(path)
                        lastPath = path
                        lastBitmap = decoded
                        decoded
                    }

                    val canvas = surface.lockHardwareCanvas()
                    try {
                        canvas.drawColor(Color.BLACK)
                        if (bitmap != null) {
                            computeCenterFitRect(bitmap.width, bitmap.height, width, height, destRect)
                            canvas.drawBitmap(bitmap, null, destRect, paint)
                        }
                    } finally {
                        surface.unlockCanvasAndPost(canvas)
                    }

                    drain(false)

                    val sleepMs = if (i < timestampsMs.lastIndex) {
                        (timestampsMs[i + 1] - timestampsMs[i]).coerceIn(10L, 120L)
                    } else {
                        frameStepMs
                    }
                    Thread.sleep(minOf(sleepMs, 50L))
                    onProgress((i + 1).toFloat() / framePaths.size)
                }
            } finally {
                lastBitmap?.recycle()
            }

            drain(true)
        } finally {
            try {
                surface?.release()
            } catch (_: Exception) {
            }
            try {
                codec.stop()
            } catch (_: Exception) {
            }
            try {
                codec.release()
            } catch (_: Exception) {
            }
            try {
                if (muxerStarted) {
                    muxer.stop()
                }
            } catch (_: Exception) {
            }
            try {
                muxer.release()
            } catch (_: Exception) {
            }
        }
    }

    private fun computeCenterFitRect(
        srcW: Int,
        srcH: Int,
        dstW: Int,
        dstH: Int,
        outRect: Rect,
    ) {
        val scale = minOf(dstW.toFloat() / srcW.coerceAtLeast(1), dstH.toFloat() / srcH.coerceAtLeast(1))
        val drawW = (srcW * scale).toInt()
        val drawH = (srcH * scale).toInt()
        val left = (dstW - drawW) / 2
        val top = (dstH - drawH) / 2
        outRect.set(left, top, left + drawW, top + drawH)
    }

    private fun saveToMediaStore(
        context: Context,
        sourceFile: File,
        displayName: String,
        mimeType: String,
    ): Uri? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return null
        return try {
            val resolver = context.contentResolver
            val values = ContentValues().apply {
                put(MediaStore.Video.Media.DISPLAY_NAME, displayName)
                put(MediaStore.Video.Media.MIME_TYPE, mimeType)
                put(
                    MediaStore.Video.Media.RELATIVE_PATH,
                    "${Environment.DIRECTORY_MOVIES}/FaceChanger",
                )
                put(MediaStore.Video.Media.IS_PENDING, 1)
            }
            val uri = resolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values)
                ?: return null
            resolver.openOutputStream(uri)?.use { out ->
                FileInputStream(sourceFile).use { input ->
                    input.copyTo(out)
                }
            }
            values.clear()
            values.put(MediaStore.Video.Media.IS_PENDING, 0)
            resolver.update(uri, values, null, null)
            uri
        } catch (e: Exception) {
            Log.w(TAG, "Could not save video to MediaStore gallery", e)
            null
        }
    }
}
