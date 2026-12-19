package com.example.test1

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
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sqrt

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

    @Volatile
    private var lastClip: RecordedClip? = null

    private val _waveform = MutableStateFlow(List(barCount) { 0f })
    val waveform: StateFlow<List<Float>> = _waveform.asStateFlow()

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
            stopPlaybackLocked()
        }
    }

    private fun stopPlaybackLocked() {
        activePlayFlag?.set(false)
        activePlayFlag = null
        _isPlayingBack.value = false
    }

    private fun recordLoop(context: Context, keepRecording: AtomicBoolean) {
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
            lastClip = RecordedClip(
                sampleRate = sampleRate,
                samples = combined,
                peakSample = peakSample,
            )
            _recordedDurationSec.value = totalSamples.toFloat() / sampleRate.toFloat()
            _recordedPeakPercent.value = peakPercent
            _hasRecording.value = true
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

        // Auto-boost quiet recordings (up to 20x) so low-gain USB/emulator mics are audible
        val gain = if (clip.peakSample > 0) {
            ((0.85 * Short.MAX_VALUE) / clip.peakSample).coerceIn(1.0, 20.0)
        } else {
            1.0
        }
        Log.d(TAG, "Playback starting: ${clip.samples.size} samples, peak=${clip.peakSample}, gain=$gain")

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

    companion object {
        private const val TAG = "MicRecorder"
    }
}
