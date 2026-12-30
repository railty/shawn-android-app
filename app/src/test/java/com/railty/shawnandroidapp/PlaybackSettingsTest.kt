package com.railty.shawnandroidapp

import org.junit.Assert.assertEquals
import org.junit.Test

class PlaybackSettingsTest {
    @Test
    fun computePlaybackGain_autoBoostCapsAtConfiguredMax() {
        val settings = PlaybackGainSettings(
            autoBoostEnabled = true,
            maxAutoBoost = 8f,
        )
        // Very quiet clip would otherwise want >20x boost; must clamp to 8x.
        assertEquals(8.0, computePlaybackGain(peakSample = 500, settings = settings), 1e-6)
    }

    @Test
    fun computePlaybackGain_autoBoostDoesNotAttenuateLoudClip() {
        val settings = PlaybackGainSettings(
            autoBoostEnabled = true,
            maxAutoBoost = 20f,
        )
        assertEquals(1.0, computePlaybackGain(peakSample = Short.MAX_VALUE.toInt(), settings = settings), 1e-6)
    }

    @Test
    fun computePlaybackGain_manualModeUsesFixedGain() {
        val settings = PlaybackGainSettings(
            autoBoostEnabled = false,
            maxAutoBoost = 20f,
            manualGain = 3.5f,
        )
        assertEquals(3.5, computePlaybackGain(peakSample = 500, settings = settings), 1e-6)
        assertEquals(3.5, computePlaybackGain(peakSample = Short.MAX_VALUE.toInt(), settings = settings), 1e-6)
    }

    @Test
    fun computePlaybackGain_zeroPeakReturnsUnityGain() {
        val settings = PlaybackGainSettings(autoBoostEnabled = false, manualGain = 10f)
        assertEquals(1.0, computePlaybackGain(peakSample = 0, settings = settings), 1e-6)
    }
}
