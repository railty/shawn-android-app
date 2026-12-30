package com.railty.shawnandroidapp

object ToneConfig {
    val defaultVolume: Float = BuildConfig.DEFAULT_VOLUME.coerceIn(0f, 1f)
    val minFrequencyHz: Float = BuildConfig.MIN_FREQUENCY_HZ.coerceAtLeast(0f)
    val maxFrequencyHz: Float = BuildConfig.MAX_FREQUENCY_HZ.coerceAtLeast(minFrequencyHz + 1f)
    val defaultFrequencyHz: Float =
        BuildConfig.DEFAULT_FREQUENCY_HZ.coerceIn(minFrequencyHz, maxFrequencyHz)
    val frequencyStepDeltas: List<Int> = listOf(-100, -10, 10, 100)
}
