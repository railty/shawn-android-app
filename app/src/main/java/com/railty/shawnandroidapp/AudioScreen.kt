package com.railty.shawnandroidapp

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.railty.shawnandroidapp.ui.theme.Test1Theme
import java.io.File
import java.text.NumberFormat
import java.text.SimpleDateFormat
import java.util.Locale
import kotlin.math.roundToInt

enum class AudioTab(val label: String) {
    RECORDER("Recorder"),
    TONE("Tone Generator"),
}

@Composable
fun AudioScreen(
    selectedTab: AudioTab,
    onSelectTab: (AudioTab) -> Unit,
    // Recorder state
    waveform: List<Float>,
    isRecording: Boolean,
    isPlayingBack: Boolean,
    hasRecording: Boolean,
    recordedDurationSec: Float,
    recordedPeakPercent: Int,
    lastSavedFilePath: String?,
    permissionDenied: Boolean,
    micError: String?,
    recordings: List<SavedRecording>,
    selectedRecordingPath: String?,
    onRecordStart: () -> Unit,
    onRecordStop: () -> Unit,
    onTogglePlayback: () -> Unit,
    onSelectRecording: (SavedRecording) -> Unit,
    // Tone generator state
    toneVolume: Float,
    onToneVolumeChange: (Float) -> Unit,
    toneFrequencyHz: Float,
    onToneFrequencyChange: (Float) -> Unit,
    isTonePlaying: Boolean,
    nyquistFrequencyHz: Int,
    nativeSampleRate: Int,
    onToneStart: () -> Unit,
    onToneStop: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier.fillMaxSize()) {
        PrimaryTabRow(selectedTabIndex = selectedTab.ordinal) {
            AudioTab.entries.forEach { tab ->
                Tab(
                    selected = selectedTab == tab,
                    onClick = { onSelectTab(tab) },
                    text = {
                        Text(
                            text = tab.label,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    },
                )
            }
        }

        when (selectedTab) {
            AudioTab.RECORDER -> RecorderTabContent(
                waveform = waveform,
                isRecording = isRecording,
                isPlayingBack = isPlayingBack,
                hasRecording = hasRecording,
                recordedDurationSec = recordedDurationSec,
                recordedPeakPercent = recordedPeakPercent,
                lastSavedFilePath = lastSavedFilePath,
                permissionDenied = permissionDenied,
                micError = micError,
                recordings = recordings,
                selectedRecordingPath = selectedRecordingPath,
                onRecordStart = onRecordStart,
                onRecordStop = onRecordStop,
                onTogglePlayback = onTogglePlayback,
                onSelectRecording = onSelectRecording,
            )

            AudioTab.TONE -> ToneGeneratorTabContent(
                volume = toneVolume,
                onVolumeChange = onToneVolumeChange,
                frequencyHz = toneFrequencyHz,
                onFrequencyChange = onToneFrequencyChange,
                isPlaying = isTonePlaying,
                nyquistFrequencyHz = nyquistFrequencyHz,
                nativeSampleRate = nativeSampleRate,
                onToneStart = onToneStart,
                onToneStop = onToneStop,
            )
        }
    }
}

@Composable
private fun RecorderTabContent(
    waveform: List<Float>,
    isRecording: Boolean,
    isPlayingBack: Boolean,
    hasRecording: Boolean,
    recordedDurationSec: Float,
    recordedPeakPercent: Int,
    lastSavedFilePath: String?,
    permissionDenied: Boolean,
    micError: String?,
    recordings: List<SavedRecording>,
    selectedRecordingPath: String?,
    onRecordStart: () -> Unit,
    onRecordStop: () -> Unit,
    onTogglePlayback: () -> Unit,
    onSelectRecording: (SavedRecording) -> Unit,
) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item(key = "recorder_card") {
            RecorderControlCard(
                waveform = waveform,
                isRecording = isRecording,
                isPlayingBack = isPlayingBack,
                hasRecording = hasRecording,
                recordedDurationSec = recordedDurationSec,
                recordedPeakPercent = recordedPeakPercent,
                lastSavedFilePath = lastSavedFilePath,
                permissionDenied = permissionDenied,
                micError = micError,
                onRecordStart = onRecordStart,
                onRecordStop = onRecordStop,
                onTogglePlayback = onTogglePlayback,
            )
        }

        item(key = "recordings_header") {
            Text(
                text = "Saved Recordings (${recordings.size})",
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.padding(top = 4.dp, start = 4.dp, end = 4.dp),
            )
        }

        if (recordings.isEmpty()) {
            item(key = "recordings_empty") {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                ) {
                    Text(
                        text = "No saved recordings yet. Press and hold Record to create one.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(16.dp),
                    )
                }
            }
        } else {
            items(
                items = recordings,
                key = { it.path },
            ) { recording ->
                SavedRecordingRow(
                    recording = recording,
                    isSelected = recording.path == selectedRecordingPath,
                    isPlayingItem = recording.path == selectedRecordingPath && isPlayingBack,
                    enabled = !isRecording,
                    onClick = { onSelectRecording(recording) },
                )
            }
        }
    }
}

@Composable
private fun RecorderControlCard(
    waveform: List<Float>,
    isRecording: Boolean,
    isPlayingBack: Boolean,
    hasRecording: Boolean,
    recordedDurationSec: Float,
    recordedPeakPercent: Int,
    lastSavedFilePath: String?,
    permissionDenied: Boolean,
    micError: String?,
    onRecordStart: () -> Unit,
    onRecordStop: () -> Unit,
    onTogglePlayback: () -> Unit,
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // Single-line header with constant height so content below never shifts vertically.
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = when {
                        isRecording -> "Recording..."
                        isPlayingBack -> "Playing..."
                        else -> "Microphone"
                    },
                    style = MaterialTheme.typography.titleLarge,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                val statusLabel = when {
                    isRecording -> "LIVE"
                    isPlayingBack -> "PLAYBACK"
                    hasRecording -> String.format(Locale.US, "%.1fs", recordedDurationSec)
                    else -> "READY"
                }
                val badgeContainerColor = when {
                    isRecording -> MaterialTheme.colorScheme.errorContainer
                    isPlayingBack -> MaterialTheme.colorScheme.tertiaryContainer
                    else -> MaterialTheme.colorScheme.secondaryContainer
                }
                val badgeContentColor = when {
                    isRecording -> MaterialTheme.colorScheme.onErrorContainer
                    isPlayingBack -> MaterialTheme.colorScheme.onTertiaryContainer
                    else -> MaterialTheme.colorScheme.onSecondaryContainer
                }
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = badgeContainerColor,
                ) {
                    Text(
                        text = statusLabel,
                        style = MaterialTheme.typography.labelMedium,
                        color = badgeContentColor,
                        maxLines = 1,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                    )
                }
            }

            // Fixed-height waveform keeps the action buttons stationary at all times.
            WaveformView(
                amplitudes = waveform,
                isRecording = isRecording,
                isPlayingBack = isPlayingBack,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(120.dp),
            )

            // Action row is placed ABOVE all dynamic warnings/messages so the Hold button never shifts.
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                HoldActionButton(
                    isActive = isRecording,
                    onPressStart = onRecordStart,
                    onPressEnd = onRecordStop,
                    modifier = Modifier.weight(1f),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 14.dp),
                ) {
                    Icon(
                        painter = painterResource(
                            if (isRecording) R.drawable.ic_stop else R.drawable.ic_mic,
                        ),
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Text(
                        text = if (isRecording) "Release to Stop" else "Hold to Record",
                        style = MaterialTheme.typography.labelLarge,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }

                OutlinedButton(
                    onClick = onTogglePlayback,
                    enabled = hasRecording && !isRecording,
                    modifier = Modifier
                        .weight(1f)
                        .height(52.dp),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 14.dp),
                ) {
                    Icon(
                        painter = painterResource(
                            if (isPlayingBack) R.drawable.ic_stop else R.drawable.ic_play_arrow,
                        ),
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(modifier = Modifier.size(6.dp))
                    Text(
                        text = when {
                            isPlayingBack -> "Stop"
                            hasRecording -> "Play (${String.format(Locale.US, "%.1fs", recordedDurationSec)})"
                            else -> "Play"
                        },
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            // Dynamic warnings and metadata live BELOW the buttons so they cannot displace the touch target.
            if (permissionDenied) {
                ErrorMessageBanner(
                    text = "Microphone permission denied. Please grant access to record.",
                )
            } else if (micError != null) {
                ErrorMessageBanner(text = micError)
            } else if (hasRecording && !isRecording && recordedPeakPercent < 3) {
                ErrorMessageBanner(
                    text = "Mic peak is $recordedPeakPercent% (very quiet — check Emulator Microphone & system mic volume).",
                )
            } else if (hasRecording && !isRecording) {
                val savedLabel = lastSavedFilePath?.let { path ->
                    " • ${MicRecorder.RECORDINGS_DIR_NAME}/${File(path).name}"
                }.orEmpty()
                Text(
                    text = "Mic peak: $recordedPeakPercent%$savedLabel",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            } else {
                Text(
                    text = "Press and hold to record. Adjust playback gain in Settings.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun ErrorMessageBanner(text: String) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(10.dp),
        color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.7f),
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onErrorContainer,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
        )
    }
}

@Composable
private fun ToneGeneratorTabContent(
    volume: Float,
    onVolumeChange: (Float) -> Unit,
    frequencyHz: Float,
    onFrequencyChange: (Float) -> Unit,
    isPlaying: Boolean,
    nyquistFrequencyHz: Int,
    nativeSampleRate: Int,
    onToneStart: () -> Unit,
    onToneStop: () -> Unit,
) {
    val numberFormat = remember { NumberFormat.getIntegerInstance() }
    val displayFreqHz = frequencyHz.roundToInt()
    val minFreqHz = ToneConfig.minFrequencyHz
    val maxFreqHz = ToneConfig.maxFrequencyHz

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(16.dp),
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = if (isPlaying) "Playing Tone" else "Tone Generator",
                        style = MaterialTheme.typography.titleLarge,
                        maxLines = 1,
                    )
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = if (isPlaying) {
                            MaterialTheme.colorScheme.errorContainer
                        } else {
                            MaterialTheme.colorScheme.secondaryContainer
                        },
                    ) {
                        Text(
                            text = "${numberFormat.format(displayFreqHz)} Hz",
                            style = MaterialTheme.typography.labelLarge,
                            color = if (isPlaying) {
                                MaterialTheme.colorScheme.onErrorContainer
                            } else {
                                MaterialTheme.colorScheme.onSecondaryContainer
                            },
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                        )
                    }
                }

                Column(modifier = Modifier.fillMaxWidth()) {
                    Text(
                        text = "Volume: ${(volume * 100).roundToInt()}%",
                        style = MaterialTheme.typography.titleMedium,
                    )
                    Slider(
                        value = volume,
                        onValueChange = onVolumeChange,
                        valueRange = 0f..1f,
                    )
                }

                Column(modifier = Modifier.fillMaxWidth()) {
                    Text(
                        text = "Frequency: ${numberFormat.format(displayFreqHz)} Hz",
                        style = MaterialTheme.typography.titleMedium,
                    )
                    Slider(
                        value = frequencyHz,
                        onValueChange = onFrequencyChange,
                        valueRange = minFreqHz..maxFreqHz,
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(
                            text = "${numberFormat.format(minFreqHz.roundToInt())} Hz",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Text(
                            text = "${numberFormat.format(maxFreqHz.roundToInt())} Hz",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Spacer(modifier = Modifier.height(10.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        ToneConfig.frequencyStepDeltas.forEach { delta ->
                            OutlinedButton(
                                onClick = {
                                    onFrequencyChange((frequencyHz + delta).coerceIn(minFreqHz, maxFreqHz))
                                },
                                modifier = Modifier.weight(1f),
                                contentPadding = PaddingValues(horizontal = 4.dp, vertical = 8.dp),
                            ) {
                                Text(
                                    text = if (delta > 0) "+$delta" else delta.toString(),
                                    maxLines = 1,
                                )
                            }
                        }
                    }
                }

                HoldActionButton(
                    isActive = isPlaying,
                    onPressStart = onToneStart,
                    onPressEnd = onToneStop,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Icon(
                        painter = painterResource(
                            if (isPlaying) R.drawable.ic_stop else R.drawable.ic_volume_up,
                        ),
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Text(
                        text = if (isPlaying) "Release to Stop" else "Hold to Play",
                        style = MaterialTheme.typography.labelLarge,
                        maxLines = 1,
                    )
                }

                // Placed BELOW the Hold to Play button so toggling the warning never shifts it.
                if (displayFreqHz >= nyquistFrequencyHz) {
                    ErrorMessageBanner(
                        text = "Muted above this device's $nyquistFrequencyHz Hz audio limit (half of $nativeSampleRate Hz sample rate).",
                    )
                }
            }
        }
    }
}

@Composable
private fun SavedRecordingRow(
    recording: SavedRecording,
    isSelected: Boolean,
    isPlayingItem: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    val containerColor = when {
        isPlayingItem -> MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.6f)
        isSelected -> MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)
        else -> MaterialTheme.colorScheme.surface
    }
    val borderColor = when {
        isPlayingItem -> MaterialTheme.colorScheme.tertiary
        isSelected -> MaterialTheme.colorScheme.primary
        else -> MaterialTheme.colorScheme.outlineVariant
    }
    val indicatorColor = when {
        isPlayingItem -> MaterialTheme.colorScheme.tertiary
        isSelected -> MaterialTheme.colorScheme.primary
        else -> MaterialTheme.colorScheme.outline
    }

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(enabled = enabled, onClick = onClick),
        shape = RoundedCornerShape(12.dp),
        color = containerColor,
        border = BorderStroke(
            width = if (isSelected) 1.5.dp else 1.dp,
            color = borderColor,
        ),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Canvas(modifier = Modifier.size(18.dp)) {
                val radius = size.minDimension / 2f
                drawCircle(
                    color = indicatorColor,
                    radius = radius - 1.dp.toPx(),
                    style = Stroke(width = 1.75.dp.toPx()),
                )
                if (isSelected) {
                    drawCircle(
                        color = indicatorColor,
                        radius = radius * 0.45f,
                    )
                }
            }

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = formatRecordingDisplayName(recording.name),
                    style = MaterialTheme.typography.bodyMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                val durationText = String.format(Locale.US, "%.1fs", recording.durationSec)
                val rateText = formatSampleRate(recording.sampleRate)
                val sizeText = formatFileSize(recording.sizeBytes)
                Text(
                    text = "$durationText • $rateText • $sizeText",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            if (isSelected) {
                Text(
                    text = if (isPlayingItem) "Playing" else "Selected",
                    style = MaterialTheme.typography.labelSmall,
                    color = indicatorColor,
                )
            }
        }
    }
}

private fun formatRecordingDisplayName(fileName: String): String {
    val match = Regex("^recording_(\\d{8}_\\d{6}_\\d{3})(?:_\\d+)?\\.wav$")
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

private fun formatSampleRate(sampleRate: Int): String =
    if (sampleRate % 1000 == 0) {
        "${sampleRate / 1000} kHz"
    } else {
        String.format(Locale.US, "%.1f kHz", sampleRate / 1000f)
    }

private fun formatFileSize(bytes: Long): String =
    if (bytes >= 1024L * 1024L) {
        String.format(Locale.US, "%.1f MB", bytes / (1024f * 1024f))
    } else {
        String.format(Locale.US, "%.0f KB", (bytes / 1024f).coerceAtLeast(1f))
    }

@Composable
fun WaveformView(
    amplitudes: List<Float>,
    isRecording: Boolean,
    isPlayingBack: Boolean,
    modifier: Modifier = Modifier,
) {
    val recordingBarColor = MaterialTheme.colorScheme.error
    val playbackBarColor = MaterialTheme.colorScheme.tertiary
    val idleBarColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.6f)
    val centerLineColor = MaterialTheme.colorScheme.outlineVariant

    val borderColor = when {
        isRecording -> recordingBarColor
        isPlayingBack -> playbackBarColor
        else -> MaterialTheme.colorScheme.outlineVariant
    }

    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
        border = BorderStroke(
            width = 1.dp,
            color = borderColor,
        ),
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            contentAlignment = Alignment.Center,
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val centerY = size.height / 2f

                drawLine(
                    color = centerLineColor,
                    start = Offset(0f, centerY),
                    end = Offset(size.width, centerY),
                    strokeWidth = 1.dp.toPx(),
                )

                if (amplitudes.isEmpty()) return@Canvas

                val count = amplitudes.size
                val slotWidth = size.width / count
                val barWidth = (slotWidth * 0.6f).coerceIn(2f, 12f)
                val maxHalfHeight = (size.height / 2f) - barWidth
                val barColor = when {
                    isRecording -> recordingBarColor
                    isPlayingBack -> playbackBarColor
                    else -> idleBarColor
                }

                amplitudes.forEachIndexed { index, amp ->
                    val x = (index + 0.5f) * slotWidth
                    val halfHeight = (amp.coerceIn(0f, 1f) * maxHalfHeight).coerceAtLeast(1.5f)
                    drawLine(
                        color = barColor,
                        start = Offset(x, centerY - halfHeight),
                        end = Offset(x, centerY + halfHeight),
                        strokeWidth = barWidth,
                        cap = StrokeCap.Round,
                    )
                }
            }
        }
    }
}

@Preview(showBackground = true)
@Composable
private fun AudioRecorderPreview() {
    val sampleWave = remember {
        List(48) { idx -> ((idx * 17) % 100) / 120f }
    }
    Test1Theme {
        AudioScreen(
            selectedTab = AudioTab.RECORDER,
            onSelectTab = {},
            waveform = sampleWave,
            isRecording = false,
            isPlayingBack = false,
            hasRecording = true,
            recordedDurationSec = 4.2f,
            recordedPeakPercent = 1,
            lastSavedFilePath = "recordings/recording_20261219_210000_000.wav",
            permissionDenied = false,
            micError = null,
            recordings = listOf(
                SavedRecording(
                    file = File("recording_20261219_210000_000.wav"),
                    sampleRate = 44100,
                    durationSec = 4.2f,
                    sizeBytes = 370_440L,
                ),
            ),
            selectedRecordingPath = "recording_20261219_210000_000.wav",
            onRecordStart = {},
            onRecordStop = {},
            onTogglePlayback = {},
            onSelectRecording = {},
            toneVolume = 0.8f,
            onToneVolumeChange = {},
            toneFrequencyHz = 5000f,
            onToneFrequencyChange = {},
            isTonePlaying = false,
            nyquistFrequencyHz = 22050,
            nativeSampleRate = 44100,
            onToneStart = {},
            onToneStop = {},
        )
    }
}

@Preview(showBackground = true)
@Composable
private fun AudioTonePreview() {
    Test1Theme {
        AudioScreen(
            selectedTab = AudioTab.TONE,
            onSelectTab = {},
            waveform = emptyList(),
            isRecording = false,
            isPlayingBack = false,
            hasRecording = false,
            recordedDurationSec = 0f,
            recordedPeakPercent = 0,
            lastSavedFilePath = null,
            permissionDenied = false,
            micError = null,
            recordings = emptyList(),
            selectedRecordingPath = null,
            onRecordStart = {},
            onRecordStop = {},
            onTogglePlayback = {},
            onSelectRecording = {},
            toneVolume = 1f,
            onToneVolumeChange = {},
            toneFrequencyHz = 23000f,
            onToneFrequencyChange = {},
            isTonePlaying = false,
            nyquistFrequencyHz = 22050,
            nativeSampleRate = 44100,
            onToneStart = {},
            onToneStop = {},
        )
    }
}
