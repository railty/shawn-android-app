package com.railty.shawnandroidapp

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import android.os.Build
import android.os.Process
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.PI
import kotlin.math.roundToInt
import kotlin.math.sin

class TonePlayer(
    initialFrequencyHz: Double = ToneConfig.defaultFrequencyHz.toDouble(),
    initialAmplitude: Double = ToneConfig.defaultVolume.toDouble(),
) {
    @Volatile
    var frequencyHz: Double = initialFrequencyHz

    @Volatile
    var amplitude: Double = initialAmplitude

    private val lock = Any()
    private var activeFlag: AtomicBoolean? = null

    val nativeSampleRate: Int by lazy {
        runCatching {
            AudioTrack.getNativeOutputSampleRate(AudioManager.STREAM_MUSIC)
        }.getOrDefault(48000).coerceAtLeast(44100)
    }

    val nyquistFrequencyHz: Int
        get() = nativeSampleRate / 2

    fun start() {
        synchronized(lock) {
            if (activeFlag != null) return
            val keepPlaying = AtomicBoolean(true)
            activeFlag = keepPlaying
            Thread {
                playLoop(keepPlaying)
            }.apply {
                name = "TonePlayer"
                isDaemon = true
                start()
            }
        }
    }

    fun stop() {
        synchronized(lock) {
            activeFlag?.set(false)
            activeFlag = null
        }
    }

    private fun playLoop(keepPlaying: AtomicBoolean) {
        Process.setThreadPriority(Process.THREAD_PRIORITY_AUDIO)

        val sampleRate = nativeSampleRate
        val nyquistHz = sampleRate / 2.0
        val channelConfig = AudioFormat.CHANNEL_OUT_MONO
        val encoding = AudioFormat.ENCODING_PCM_16BIT

        val minBufferBytes = AudioTrack.getMinBufferSize(sampleRate, channelConfig, encoding)
        val bufferSizeBytes = if (minBufferBytes > 0) minBufferBytes else (sampleRate / 10) * 2

        val audioAttributes = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_MEDIA)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
            .build()

        val audioFormat = AudioFormat.Builder()
            .setSampleRate(sampleRate)
            .setEncoding(encoding)
            .setChannelMask(channelConfig)
            .build()

        val builder = AudioTrack.Builder()
            .setAudioAttributes(audioAttributes)
            .setAudioFormat(audioFormat)
            .setBufferSizeInBytes(bufferSizeBytes)
            .setTransferMode(AudioTrack.MODE_STREAM)

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            builder.setPerformanceMode(AudioTrack.PERFORMANCE_MODE_LOW_LATENCY)
        }

        val track = try {
            builder.build()
        } catch (_: Exception) {
            return
        }

        if (track.state != AudioTrack.STATE_INITIALIZED) {
            track.release()
            return
        }

        try {
            val chunkSamples = (sampleRate / 100).coerceAtLeast(256)
            val buffer = ShortArray(chunkSamples)
            val twoPi = 2.0 * PI
            val fadeSamples = (sampleRate * 0.008).toInt().coerceAtLeast(1)
            val gainStep = 1.0 / fadeSamples

            var phase = 0.0
            var currentGain = 0.0

            track.play()

            while (keepPlaying.get()) {
                val freq = frequencyHz.coerceAtLeast(0.0)
                val isPlayable = freq > 0.0 && freq < nyquistHz
                val targetGain = if (isPlayable) amplitude.coerceIn(0.0, 1.0) else 0.0
                val phaseIncrement = if (isPlayable) (twoPi * freq) / sampleRate else 0.0

                for (i in buffer.indices) {
                    currentGain = when {
                        currentGain < targetGain -> (currentGain + gainStep).coerceAtMost(targetGain)
                        currentGain > targetGain -> (currentGain - gainStep).coerceAtLeast(targetGain)
                        else -> currentGain
                    }
                    buffer[i] = (sin(phase) * Short.MAX_VALUE * currentGain).roundToInt().toShort()
                    phase += phaseIncrement
                    if (phase >= twoPi) phase -= twoPi
                }

                val written = track.write(buffer, 0, buffer.size, AudioTrack.WRITE_BLOCKING)
                if (written < 0) break
            }

            if (currentGain > 0.0) {
                val freq = frequencyHz.coerceIn(0.0, nyquistHz)
                val phaseIncrement = (twoPi * freq) / sampleRate
                val fadeOutSamples = (fadeSamples * currentGain).toInt().coerceAtLeast(1)
                val fadeOutBuffer = ShortArray(fadeOutSamples)
                for (i in fadeOutBuffer.indices) {
                    currentGain = (currentGain - gainStep).coerceAtLeast(0.0)
                    fadeOutBuffer[i] = (sin(phase) * Short.MAX_VALUE * currentGain).roundToInt().toShort()
                    phase += phaseIncrement
                    if (phase >= twoPi) phase -= twoPi
                }
                track.write(fadeOutBuffer, 0, fadeOutBuffer.size, AudioTrack.WRITE_BLOCKING)
            }

            track.stop()
        } catch (_: IllegalStateException) {
            // Track was stopped or released
        } finally {
            track.release()
        }
    }
}
