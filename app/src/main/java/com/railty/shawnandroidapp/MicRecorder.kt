package com.railty.shawnandroidapp

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.AudioTrack
import android.media.MediaRecorder
import android.os.Process
import android.util.Log
import androidx.core.content.ContextCompat
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sqrt

data class SavedRecording(
    val file: File,
    val sampleRate: Int,
    val durationSec: Float,
    val sizeBytes: Long,
) {
    val name: String get() = file.name
    val path: String get() = file.absolutePath
}

internal data class WavMetadata(
    val sampleRate: Int,
    val dataSizeBytes: Int,
) {
    val durationSec: Float
        get() = if (sampleRate > 0) (dataSizeBytes / 2).toFloat() / sampleRate.toFloat() else 0f
}

internal class WavAudioData(
    val sampleRate: Int,
    val samples: ShortArray,
)

class MicRecorder(
    private val barCount: Int = 60,
    private val maxRecordingSeconds: Int = 60,
) {
    private class RecordedClip(
        val sampleRate: Int,
        val samples: ShortArray,
        val peakSample: Int,
    )

    private val lock = Any()
    private var activeRecordFlag: AtomicBoolean? = null
    private var activePlayFlag: AtomicBoolean? = null
    private val selectionGeneration = AtomicInteger(0)

    @Volatile
    private var lastClip: RecordedClip? = null

    @Volatile
    var playbackGainSettings: PlaybackGainSettings = PlaybackGainSettings()

    private val _waveform = MutableStateFlow(List(barCount) { 0f })
    val waveform: StateFlow<List<Float>> = _waveform.asStateFlow()

    private val _isRecording = MutableStateFlow(value = false)
    val isRecording: StateFlow<Boolean> = _isRecording.asStateFlow()

    private val _hasRecording = MutableStateFlow(value = false)
    val hasRecording: StateFlow<Boolean> = _hasRecording.asStateFlow()

    private val _recordedDurationSec = MutableStateFlow(0f)
    val recordedDurationSec: StateFlow<Float> = _recordedDurationSec.asStateFlow()

    private val _recordedPeakPercent = MutableStateFlow(0)
    val recordedPeakPercent: StateFlow<Int> = _recordedPeakPercent.asStateFlow()

    private val _isPlayingBack = MutableStateFlow(value = false)
    val isPlayingBack: StateFlow<Boolean> = _isPlayingBack.asStateFlow()

    private val _errorMessage = MutableStateFlow<String?>(null)
    val errorMessage: StateFlow<String?> = _errorMessage.asStateFlow()

    private val _lastSavedFilePath = MutableStateFlow<String?>(null)
    val lastSavedFilePath: StateFlow<String?> = _lastSavedFilePath.asStateFlow()

    private val _recordings = MutableStateFlow<List<SavedRecording>>(emptyList())
    val recordings: StateFlow<List<SavedRecording>> = _recordings.asStateFlow()

    private val _selectedRecordingPath = MutableStateFlow<String?>(null)
    val selectedRecordingPath: StateFlow<String?> = _selectedRecordingPath.asStateFlow()

    fun start(context: Context) {
        val appContext = context.applicationContext
        if (ContextCompat.checkSelfPermission(appContext, Manifest.permission.RECORD_AUDIO) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            _errorMessage.value = "Microphone permission is required."
            return
        }

        synchronized(lock) {
            if (activeRecordFlag != null) return
            stopPlaybackLocked()

            _errorMessage.value = null
            _waveform.value = List(barCount) { 0f }

            val keepRecording = AtomicBoolean(true)
            activeRecordFlag = keepRecording
            _isRecording.value = true
            Thread {
                recordLoop(appContext, keepRecording)
            }.apply {
                name = "MicRecorder"
                isDaemon = true
                start()
            }
        }
    }

    fun stop() {
        synchronized(lock) {
            activeRecordFlag?.set(false)
            activeRecordFlag = null
            _isRecording.value = false
        }
    }

    fun togglePlayback() {
        synchronized(lock) {
            if (activePlayFlag != null) {
                stopPlaybackLocked()
                return
            }
            if (activeRecordFlag != null) return
            val clip = lastClip ?: return

            val keepPlaying = AtomicBoolean(true)
            activePlayFlag = keepPlaying
            _isPlayingBack.value = true
            _errorMessage.value = null

            Thread {
                playbackLoop(clip, keepPlaying)
            }.apply {
                name = "MicPlayback"
                isDaemon = true
                start()
            }
        }
    }

    fun stopAll() {
        synchronized(lock) {
            activeRecordFlag?.set(false)
            activeRecordFlag = null
            _isRecording.value = false
            stopPlaybackLocked()
        }
    }

    fun refreshRecordings(context: Context) {
        val appContext = context.applicationContext
        Thread {
            val loaded = scanRecordings(appContext)
            _recordings.value = loaded
            val action = synchronized(lock) {
                if (activeRecordFlag != null) {
                    RefreshAction.NONE
                } else {
                    val currentPath = _selectedRecordingPath.value
                    val currentStillExists = currentPath != null && loaded.any { it.path == currentPath }
                    when {
                        currentStillExists -> RefreshAction.NONE
                        loaded.isNotEmpty() -> {
                            if (currentPath != null) stopPlaybackLocked()
                            RefreshAction.SELECT_FIRST
                        }
                        currentPath != null || lastClip != null -> {
                            stopPlaybackLocked()
                            lastClip = null
                            _selectedRecordingPath.value = null
                            _lastSavedFilePath.value = null
                            _recordedDurationSec.value = 0f
                            _recordedPeakPercent.value = 0
                            _hasRecording.value = false
                            _waveform.value = List(barCount) { 0f }
                            RefreshAction.NONE
                        }
                        else -> RefreshAction.NONE
                    }
                }
            }
            if (action == RefreshAction.SELECT_FIRST) {
                loadRecording(loaded.first(), selectionGeneration.incrementAndGet())
            }
        }.apply {
            name = "MicRecordingsScan"
            isDaemon = true
            start()
        }
    }

    private enum class RefreshAction {
        NONE,
        SELECT_FIRST,
    }

    fun selectRecording(recording: SavedRecording) {
        val requestId = synchronized(lock) {
            if (activeRecordFlag != null) return
            stopPlaybackLocked()
            _errorMessage.value = null
            _selectedRecordingPath.value = recording.path
            selectionGeneration.incrementAndGet()
        }

        Thread {
            loadRecording(recording, requestId)
        }.apply {
            name = "MicRecordingLoad"
            isDaemon = true
            start()
        }
    }

    private fun loadRecording(recording: SavedRecording, requestId: Int) {
        val wavData = try {
            FileInputStream(recording.file).use { input ->
                readPcm16MonoWav(input)
            }
        } catch (e: IOException) {
            Log.e(TAG, "Failed to read WAV recording: ${recording.path}", e)
            null
        }

        if (selectionGeneration.get() != requestId) return

        if (wavData == null) {
            _errorMessage.value = "Unable to load recording: ${recording.name}"
            return
        }

        var peakSample = 0
        for (sample in wavData.samples) {
            val absSample = abs(sample.toInt())
            if (absSample > peakSample) peakSample = absSample
        }
        val peakPercent = ((peakSample * 100.0) / Short.MAX_VALUE).roundToInt().coerceIn(0, 100)
        val durationSec = if (wavData.sampleRate > 0) {
            wavData.samples.size.toFloat() / wavData.sampleRate.toFloat()
        } else {
            0f
        }

        synchronized(lock) {
            if (selectionGeneration.get() != requestId || activeRecordFlag != null) return
            lastClip = RecordedClip(
                sampleRate = wavData.sampleRate,
                samples = wavData.samples,
                peakSample = peakSample,
            )
            _selectedRecordingPath.value = recording.path
            _lastSavedFilePath.value = recording.path
            _recordedDurationSec.value = durationSec
            _recordedPeakPercent.value = peakPercent
            _hasRecording.value = true
            _waveform.value = buildWaveformPreview(wavData.samples)
        }
    }

    private fun buildWaveformPreview(samples: ShortArray): List<Float> {
        if (samples.isEmpty() || barCount <= 0) return List(barCount.coerceAtLeast(0)) { 0f }
        val result = ArrayList<Float>(barCount)
        for (bar in 0 until barCount) {
            val start = (bar.toLong() * samples.size / barCount).toInt()
            val end = (((bar + 1).toLong() * samples.size) / barCount).toInt()
                .coerceAtLeast(start + 1)
                .coerceAtMost(samples.size)
            var sumSquares = 0.0
            for (i in start until end) {
                val normalized = samples[i].toDouble() / Short.MAX_VALUE
                sumSquares += normalized * normalized
            }
            val rms = sqrt(sumSquares / (end - start))
            result.add(sqrt((rms * 3.0).coerceIn(0.0, 1.0)).toFloat())
        }
        return result
    }

    private fun scanRecordings(context: Context): List<SavedRecording> {
        val recordingsDir = File(context.filesDir, RECORDINGS_DIR_NAME)
        val files = recordingsDir.listFiles { file ->
            file.isFile &&
                !file.name.startsWith(".") &&
                file.extension.equals("wav", ignoreCase = true)
        } ?: return emptyList()

        return files
            .sortedWith(
                compareByDescending<File> { it.lastModified() }
                    .thenByDescending { it.name }
            )
            .mapNotNull { file ->
                val metadata = try {
                    FileInputStream(file).use { input ->
                        readWavMetadata(input)
                    }
                } catch (_: IOException) {
                    null
                } ?: return@mapNotNull null

                SavedRecording(
                    file = file,
                    sampleRate = metadata.sampleRate,
                    durationSec = metadata.durationSec,
                    sizeBytes = file.length(),
                )
            }
    }

    private fun stopPlaybackLocked() {
        activePlayFlag?.set(false)
        activePlayFlag = null
        _isPlayingBack.value = false
    }

    private fun recordLoop(context: Context, keepRecording: AtomicBoolean) {
        try {
            recordLoopInternal(context, keepRecording)
        } finally {
            clearRecordFlag(keepRecording)
        }
    }

    private fun clearRecordFlag(flag: AtomicBoolean) {
        synchronized(lock) {
            if (activeRecordFlag === flag) {
                activeRecordFlag = null
                _isRecording.value = false
            }
        }
    }

    private fun recordLoopInternal(context: Context, keepRecording: AtomicBoolean) {
        Process.setThreadPriority(Process.THREAD_PRIORITY_AUDIO)

        if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            return
        }

        val (sampleRate, recorder) = createAudioRecord() ?: run {
            _errorMessage.value = "Unable to access microphone. Check emulator mic settings."
            return
        }

        val chunkSamples = (sampleRate / 33).coerceAtLeast(256) // ~30 ms per waveform bar
        val maxSamples = sampleRate * maxRecordingSeconds
        val readBuffer = ShortArray(chunkSamples)
        val recordedChunks = ArrayList<ShortArray>()
        var totalSamples = 0
        var peakSample = 0

        val samples = ArrayDeque<Float>(barCount).apply {
            repeat(barCount) { addLast(0f) }
        }

        try {
            recorder.startRecording()

            while (keepRecording.get() && (totalSamples < maxSamples)) {
                val readCount = recorder.read(readBuffer, 0, readBuffer.size)
                if (readCount > 0) {
                    val remaining = maxSamples - totalSamples
                    val keepCount = readCount.coerceAtMost(remaining)
                    if (keepCount > 0) {
                        recordedChunks.add(readBuffer.copyOf(keepCount))
                        totalSamples += keepCount
                    }

                    var sumSquares = 0.0
                    for (i in 0 until readCount) {
                        val raw = readBuffer[i].toInt()
                        val absRaw = abs(raw)
                        if (absRaw > peakSample) peakSample = absRaw
                        val normalizedSample = raw.toDouble() / Short.MAX_VALUE
                        sumSquares += normalizedSample * normalizedSample
                    }
                    val rms = sqrt(sumSquares / readCount)
                    val amplitude = sqrt((rms * 3.0).coerceIn(0.0, 1.0)).toFloat()

                    if (samples.size >= barCount) {
                        samples.removeFirst()
                    }
                    samples.addLast(amplitude)
                    _waveform.value = samples.toList()
                } else if (readCount < 0) {
                    break
                }
            }

            if (recorder.recordingState == AudioRecord.RECORDSTATE_RECORDING) {
                recorder.stop()
            }
        } catch (_: IllegalStateException) {
            // Recorder was stopped or released
        } finally {
            recorder.release()
        }

        if (totalSamples > 0) {
            val combined = ShortArray(totalSamples)
            var offset = 0
            for (chunk in recordedChunks) {
                chunk.copyInto(combined, destinationOffset = offset)
                offset += chunk.size
            }
            val peakPercent = ((peakSample * 100.0) / Short.MAX_VALUE).roundToInt().coerceIn(0, 100)
            Log.d(
                TAG,
                "Recorded $totalSamples samples @ ${sampleRate}Hz, peak=$peakSample ($peakPercent%)",
            )
            val savedFile = saveClipAsWav(context, combined, sampleRate)
            savedFile?.let { file ->
                Log.d(TAG, "Saved WAV: ${file.absolutePath} (${file.length()} bytes)")
            }

            selectionGeneration.incrementAndGet()
            lastClip = RecordedClip(
                sampleRate = sampleRate,
                samples = combined,
                peakSample = peakSample,
            )
            _lastSavedFilePath.value = savedFile?.absolutePath
            _selectedRecordingPath.value = savedFile?.absolutePath
            _recordedDurationSec.value = totalSamples.toFloat() / sampleRate.toFloat()
            _recordedPeakPercent.value = peakPercent
            _hasRecording.value = true
            _recordings.value = scanRecordings(context)

            if (savedFile != null) {
                DriveSyncManager.onLocalRecordingSaved(context)
            }
        }
    }

    private fun playbackLoop(clip: RecordedClip, keepPlaying: AtomicBoolean) {
        Process.setThreadPriority(Process.THREAD_PRIORITY_AUDIO)

        val channelConfig = AudioFormat.CHANNEL_OUT_MONO
        val encoding = AudioFormat.ENCODING_PCM_16BIT
        val minBufferBytes = AudioTrack.getMinBufferSize(clip.sampleRate, channelConfig, encoding)
        val bufferSizeBytes = if (minBufferBytes > 0) minBufferBytes else (clip.sampleRate / 10) * 2

        val audioAttributes = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_MEDIA)
            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
            .build()

        val audioFormat = AudioFormat.Builder()
            .setSampleRate(clip.sampleRate)
            .setEncoding(encoding)
            .setChannelMask(channelConfig)
            .build()

        val track = try {
            AudioTrack.Builder()
                .setAudioAttributes(audioAttributes)
                .setAudioFormat(audioFormat)
                .setBufferSizeInBytes(bufferSizeBytes)
                .setTransferMode(AudioTrack.MODE_STREAM)
                .build()
        } catch (_: Exception) {
            _errorMessage.value = "Unable to start audio playback."
            clearPlaybackFlag(keepPlaying)
            return
        }

        if (track.state != AudioTrack.STATE_INITIALIZED) {
            track.release()
            _errorMessage.value = "Unable to initialize audio playback."
            clearPlaybackFlag(keepPlaying)
            return
        }

        val gainSettings = playbackGainSettings
        val gain = computePlaybackGain(clip.peakSample, gainSettings)
        Log.d(
            TAG,
            "Playback starting: ${clip.samples.size} samples, peak=${clip.peakSample}, autoBoost=${gainSettings.autoBoostEnabled}, gain=$gain",
        )

        val playbackBars = ArrayDeque<Float>(barCount).apply {
            repeat(barCount) { addLast(0f) }
        }
        _waveform.value = playbackBars.toList()

        try {
            track.play()
            val chunkSamples = (clip.sampleRate / 33).coerceAtLeast(256) // ~30 ms chunks
            val playBuffer = ShortArray(chunkSamples)
            var offset = 0

            while (keepPlaying.get() && (offset < clip.samples.size)) {
                val count = (clip.samples.size - offset).coerceAtMost(chunkSamples)
                var sumSquares = 0.0
                for (i in 0 until count) {
                    val boosted = (clip.samples[offset + i] * gain)
                        .roundToInt()
                        .coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
                    playBuffer[i] = boosted.toShort()
                    val normalized = boosted.toDouble() / Short.MAX_VALUE
                    sumSquares += normalized * normalized
                }

                val rms = sqrt(sumSquares / count)
                val amplitude = sqrt((rms * 3.0).coerceIn(0.0, 1.0)).toFloat()
                if (playbackBars.size >= barCount) {
                    playbackBars.removeFirst()
                }
                playbackBars.addLast(amplitude)
                _waveform.value = playbackBars.toList()

                val written = track.write(playBuffer, 0, count, AudioTrack.WRITE_BLOCKING)
                if (written < 0) break
                offset += written
            }

            if (keepPlaying.get()) {
                track.stop()
                // Wait briefly for the remaining hardware buffer to finish playing before releasing
                val deadlineMs = System.currentTimeMillis() + 600L
                while (keepPlaying.get() &&
                    track.playbackHeadPosition < clip.samples.size &&
                    System.currentTimeMillis() < deadlineMs
                ) {
                    try {
                        Thread.sleep(20)
                    } catch (_: InterruptedException) {
                        break
                    }
                }
            } else {
                track.pause()
                track.flush()
            }
        } catch (_: IllegalStateException) {
            // Track was stopped or released
        } finally {
            track.release()
            clearPlaybackFlag(keepPlaying)
        }
    }

    private fun clearPlaybackFlag(flag: AtomicBoolean) {
        synchronized(lock) {
            if (activePlayFlag === flag) {
                activePlayFlag = null
                _isPlayingBack.value = false
            }
        }
    }

    @Throws(SecurityException::class)
    private fun createAudioRecord(): Pair<Int, AudioRecord>? {
        val channelConfig = AudioFormat.CHANNEL_IN_MONO
        val encoding = AudioFormat.ENCODING_PCM_16BIT

        for (rate in intArrayOf(44100, 16000)) {
            val minBufferBytes = AudioRecord.getMinBufferSize(rate, channelConfig, encoding)
            if (minBufferBytes <= 0) continue

            val bufferSize = (minBufferBytes * 2).coerceAtLeast((rate / 10) * 2)
            val recorder = try {
                AudioRecord(
                    MediaRecorder.AudioSource.MIC,
                    rate,
                    channelConfig,
                    encoding,
                    bufferSize,
                )
            } catch (_: Exception) {
                null
            }

            if (recorder != null && recorder.state == AudioRecord.STATE_INITIALIZED) {
                return rate to recorder
            }
            recorder?.release()
        }
        return null
    }

    private fun saveClipAsWav(context: Context, samples: ShortArray, sampleRate: Int): File? {
        val recordingsDir = File(context.filesDir, RECORDINGS_DIR_NAME)
        if (!recordingsDir.exists() && !recordingsDir.mkdirs()) {
            _errorMessage.value = "Unable to create recordings directory."
            return null
        }

        val timestamp = SimpleDateFormat("yyyyMMdd_HHmmss_SSS", Locale.US).format(Date())
        var targetFile = File(recordingsDir, "recording_$timestamp.wav")
        var suffix = 1
        while (targetFile.exists()) {
            targetFile = File(recordingsDir, "recording_${timestamp}_$suffix.wav")
            suffix++
        }
        val tempFile = File(recordingsDir, ".${targetFile.name}.tmp")

        return try {
            FileOutputStream(tempFile).use { output ->
                writePcm16MonoWav(output, samples, sampleRate)
            }
            if (tempFile.renameTo(targetFile)) {
                targetFile
            } else {
                tempFile.delete()
                _errorMessage.value = "Unable to finalize saved recording."
                null
            }
        } catch (e: IOException) {
            tempFile.delete()
            Log.e(TAG, "Failed to save WAV recording", e)
            _errorMessage.value = "Unable to save recording to storage."
            null
        }
    }

    companion object {
        private const val TAG = "MicRecorder"
        const val RECORDINGS_DIR_NAME = "recordings"
    }
}

internal fun writePcm16MonoWav(
    output: OutputStream,
    samples: ShortArray,
    sampleRate: Int,
) {
    val channels = 1
    val bitsPerSample = 16
    val blockAlign = channels * (bitsPerSample / 8)
    val byteRate = sampleRate * blockAlign
    val dataSizeBytes = samples.size * blockAlign
    val riffChunkSize = 36 + dataSizeBytes

    val header = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN).apply {
        put('R'.code.toByte())
        put('I'.code.toByte())
        put('F'.code.toByte())
        put('F'.code.toByte())
        putInt(riffChunkSize)
        put('W'.code.toByte())
        put('A'.code.toByte())
        put('V'.code.toByte())
        put('E'.code.toByte())
        put('f'.code.toByte())
        put('m'.code.toByte())
        put('t'.code.toByte())
        put(' '.code.toByte())
        putInt(16) // Subchunk1Size for PCM
        putShort(1) // AudioFormat = 1 (PCM)
        putShort(channels.toShort())
        putInt(sampleRate)
        putInt(byteRate)
        putShort(blockAlign.toShort())
        putShort(bitsPerSample.toShort())
        put('d'.code.toByte())
        put('a'.code.toByte())
        put('t'.code.toByte())
        put('a'.code.toByte())
        putInt(dataSizeBytes)
    }

    val buffered = BufferedOutputStream(output)
    buffered.write(header.array())

    val chunkShorts = 4096
    val pcmBuffer = ByteBuffer.allocate(chunkShorts * 2).order(ByteOrder.LITTLE_ENDIAN)
    var offset = 0
    while (offset < samples.size) {
        val count = (samples.size - offset).coerceAtMost(chunkShorts)
        pcmBuffer.clear()
        for (i in 0 until count) {
            pcmBuffer.putShort(samples[offset + i])
        }
        buffered.write(pcmBuffer.array(), 0, count * 2)
        offset += count
    }
    buffered.flush()
}

private const val MAX_WAV_DATA_BYTES = 64 * 1024 * 1024

internal fun readWavMetadata(input: InputStream): WavMetadata? {
    val riffHeader = ByteArray(12)
    if (!readFully(input, riffHeader, 12)) return null
    if (!isAsciiTag(riffHeader, 0, "RIFF") || !isAsciiTag(riffHeader, 8, "WAVE")) {
        return null
    }

    var sampleRate = 0
    var dataSizeBytes = -1
    val chunkHeader = ByteArray(8)

    while (readFully(input, chunkHeader, 8)) {
        val headerBuf = ByteBuffer.wrap(chunkHeader).order(ByteOrder.LITTLE_ENDIAN)
        val chunkSizeLong = headerBuf.getInt(4).toLong() and 0xFFFFFFFFL
        val isFmt = isAsciiTag(chunkHeader, 0, "fmt ")
        val isData = isAsciiTag(chunkHeader, 0, "data")

        if (isFmt) {
            if (chunkSizeLong < 16 || chunkSizeLong > 1024) return null
            val fmtBytes = ByteArray(chunkSizeLong.toInt())
            if (!readFully(input, fmtBytes, fmtBytes.size)) return null
            val fmtBuf = ByteBuffer.wrap(fmtBytes).order(ByteOrder.LITTLE_ENDIAN)
            val audioFormat = fmtBuf.getShort(0).toInt() and 0xFFFF
            val channels = fmtBuf.getShort(2).toInt() and 0xFFFF
            val rate = fmtBuf.getInt(4)
            val bitsPerSample = fmtBuf.getShort(14).toInt() and 0xFFFF
            if (audioFormat != 1 || channels != 1 || bitsPerSample != 16 || rate <= 0) {
                return null
            }
            sampleRate = rate
            if ((chunkSizeLong and 1L) != 0L && !skipFully(input, 1L)) return null
        } else if (isData) {
            if (chunkSizeLong > MAX_WAV_DATA_BYTES || (chunkSizeLong and 1L) != 0L) return null
            dataSizeBytes = chunkSizeLong.toInt()
            if (sampleRate > 0) break
            if (!skipFully(input, chunkSizeLong)) return null
        } else {
            val paddedSize = chunkSizeLong + (chunkSizeLong and 1L)
            if (!skipFully(input, paddedSize)) return null
        }

        if (sampleRate > 0 && dataSizeBytes >= 0) break
    }

    return if (sampleRate > 0 && dataSizeBytes >= 0) {
        WavMetadata(sampleRate = sampleRate, dataSizeBytes = dataSizeBytes)
    } else {
        null
    }
}

internal fun readPcm16MonoWav(input: InputStream): WavAudioData? {
    val riffHeader = ByteArray(12)
    if (!readFully(input, riffHeader, 12)) return null
    if (!isAsciiTag(riffHeader, 0, "RIFF") || !isAsciiTag(riffHeader, 8, "WAVE")) {
        return null
    }

    var sampleRate = 0
    var dataBytes: ByteArray? = null
    val chunkHeader = ByteArray(8)

    while (readFully(input, chunkHeader, 8)) {
        val headerBuf = ByteBuffer.wrap(chunkHeader).order(ByteOrder.LITTLE_ENDIAN)
        val chunkSizeLong = headerBuf.getInt(4).toLong() and 0xFFFFFFFFL
        val isFmt = isAsciiTag(chunkHeader, 0, "fmt ")
        val isData = isAsciiTag(chunkHeader, 0, "data")

        if (isFmt) {
            if (chunkSizeLong < 16 || chunkSizeLong > 1024) return null
            val fmtBytes = ByteArray(chunkSizeLong.toInt())
            if (!readFully(input, fmtBytes, fmtBytes.size)) return null
            val fmtBuf = ByteBuffer.wrap(fmtBytes).order(ByteOrder.LITTLE_ENDIAN)
            val audioFormat = fmtBuf.getShort(0).toInt() and 0xFFFF
            val channels = fmtBuf.getShort(2).toInt() and 0xFFFF
            val rate = fmtBuf.getInt(4)
            val bitsPerSample = fmtBuf.getShort(14).toInt() and 0xFFFF
            if (audioFormat != 1 || channels != 1 || bitsPerSample != 16 || rate <= 0) {
                return null
            }
            sampleRate = rate
            if ((chunkSizeLong and 1L) != 0L && !skipFully(input, 1L)) return null
        } else if (isData) {
            if (chunkSizeLong > MAX_WAV_DATA_BYTES || (chunkSizeLong and 1L) != 0L) return null
            val payload = ByteArray(chunkSizeLong.toInt())
            if (!readFully(input, payload, payload.size)) return null
            dataBytes = payload
        } else {
            val paddedSize = chunkSizeLong + (chunkSizeLong and 1L)
            if (!skipFully(input, paddedSize)) return null
        }

        if (sampleRate > 0 && dataBytes != null) break
    }

    val payload = dataBytes ?: return null
    if (sampleRate <= 0) return null

    val sampleCount = payload.size / 2
    val samples = ShortArray(sampleCount)
    val buffer = ByteBuffer.wrap(payload).order(ByteOrder.LITTLE_ENDIAN)
    for (i in 0 until sampleCount) {
        samples[i] = buffer.short
    }
    return WavAudioData(sampleRate = sampleRate, samples = samples)
}

private fun isAsciiTag(bytes: ByteArray, offset: Int, tag: String): Boolean {
    if (offset + tag.length > bytes.size) return false
    for (i in tag.indices) {
        if (bytes[offset + i] != tag[i].code.toByte()) return false
    }
    return true
}

private fun readFully(input: InputStream, target: ByteArray, length: Int): Boolean {
    var totalRead = 0
    while (totalRead < length) {
        val count = input.read(target, totalRead, length - totalRead)
        if (count < 0) return false
        totalRead += count
    }
    return true
}

private fun skipFully(input: InputStream, bytesToSkip: Long): Boolean {
    var remaining = bytesToSkip
    while (remaining > 0L) {
        val skipped = input.skip(remaining)
        if (skipped > 0L) {
            remaining -= skipped
        } else {
            if (input.read() < 0) return false
            remaining -= 1L
        }
    }
    return true
}
