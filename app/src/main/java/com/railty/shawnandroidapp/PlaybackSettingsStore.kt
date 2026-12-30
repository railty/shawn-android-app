package com.railty.shawnandroidapp

import android.content.Context
import androidx.core.content.edit
import kotlin.math.roundToInt

data class PlaybackGainSettings(
    val autoBoostEnabled: Boolean = DEFAULT_AUTO_BOOST_ENABLED,
    val maxAutoBoost: Float = DEFAULT_MAX_AUTO_BOOST,
    val manualGain: Float = DEFAULT_MANUAL_GAIN,
) {
    companion object {
        const val DEFAULT_AUTO_BOOST_ENABLED = true
        const val DEFAULT_MAX_AUTO_BOOST = 20f
        const val DEFAULT_MANUAL_GAIN = 1f
        const val MIN_AUTO_BOOST = 1f
        const val MAX_AUTO_BOOST = 20f
        const val MIN_MANUAL_GAIN = 0.5f
        const val MAX_MANUAL_GAIN = 20f
    }

    val isDefault: Boolean
        get() = autoBoostEnabled == DEFAULT_AUTO_BOOST_ENABLED &&
            maxAutoBoost == DEFAULT_MAX_AUTO_BOOST &&
            manualGain == DEFAULT_MANUAL_GAIN
}

internal fun computePlaybackGain(
    peakSample: Int,
    settings: PlaybackGainSettings,
): Double {
    if (peakSample <= 0) return 1.0
    return if (settings.autoBoostEnabled) {
        val maxBoost = settings.maxAutoBoost
            .coerceIn(PlaybackGainSettings.MIN_AUTO_BOOST, PlaybackGainSettings.MAX_AUTO_BOOST)
            .toDouble()
        ((0.85 * Short.MAX_VALUE) / peakSample).coerceIn(1.0, maxBoost)
    } else {
        settings.manualGain
            .coerceIn(PlaybackGainSettings.MIN_MANUAL_GAIN, PlaybackGainSettings.MAX_MANUAL_GAIN)
            .toDouble()
    }
}

object PlaybackSettingsStore {
    private const val PREFS_NAME = "app_settings"
    private const val KEY_AUTO_BOOST_ENABLED = "playback_auto_boost_enabled"
    private const val KEY_MAX_AUTO_BOOST = "playback_max_auto_boost"
    private const val KEY_MANUAL_GAIN = "playback_manual_gain"

    fun load(context: Context): PlaybackGainSettings {
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val autoBoost = prefs.getBoolean(
            KEY_AUTO_BOOST_ENABLED,
            PlaybackGainSettings.DEFAULT_AUTO_BOOST_ENABLED,
        )
        val maxAutoBoost = prefs.getFloat(
            KEY_MAX_AUTO_BOOST,
            PlaybackGainSettings.DEFAULT_MAX_AUTO_BOOST,
        ).coerceIn(PlaybackGainSettings.MIN_AUTO_BOOST, PlaybackGainSettings.MAX_AUTO_BOOST)
        val manualGain = prefs.getFloat(
            KEY_MANUAL_GAIN,
            PlaybackGainSettings.DEFAULT_MANUAL_GAIN,
        ).coerceIn(PlaybackGainSettings.MIN_MANUAL_GAIN, PlaybackGainSettings.MAX_MANUAL_GAIN)
        return PlaybackGainSettings(
            autoBoostEnabled = autoBoost,
            maxAutoBoost = maxAutoBoost,
            manualGain = manualGain,
        )
    }

    fun save(context: Context, settings: PlaybackGainSettings) {
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        prefs.edit {
            putBoolean(KEY_AUTO_BOOST_ENABLED, settings.autoBoostEnabled)
            putFloat(
                KEY_MAX_AUTO_BOOST,
                settings.maxAutoBoost.coerceIn(
                    PlaybackGainSettings.MIN_AUTO_BOOST,
                    PlaybackGainSettings.MAX_AUTO_BOOST,
                ),
            )
            putFloat(
                KEY_MANUAL_GAIN,
                settings.manualGain.coerceIn(
                    PlaybackGainSettings.MIN_MANUAL_GAIN,
                    PlaybackGainSettings.MAX_MANUAL_GAIN,
                ),
            )
        }
    }

    fun formatGain(gain: Float): String {
        val roundedHalf = (gain * 2f).roundToInt() / 2f
        return if (roundedHalf % 1f == 0f) {
            "${roundedHalf.roundToInt()}x"
        } else {
            String.format(java.util.Locale.US, "%.1fx", roundedHalf)
        }
    }
}
