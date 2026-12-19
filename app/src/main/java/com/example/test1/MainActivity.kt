package com.example.test1

import android.Manifest
import android.content.pm.PackageManager
import android.media.AudioManager
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.test1.ui.theme.Test1Theme
import java.text.NumberFormat
import kotlin.math.roundToInt

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        volumeControlStream = AudioManager.STREAM_MUSIC
        enableEdgeToEdge()
        setContent {
            Test1Theme {
                Scaffold(modifier = Modifier.fillMaxSize()) { innerPadding ->
                    ToneButtonScreen(
                        modifier = Modifier.padding(innerPadding),
                    )
                }
            }
        }
    }
}

@Composable
fun ToneButtonScreen(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current

    var volume by remember { mutableFloatStateOf(ToneConfig.defaultVolume) }
    var frequencyHz by remember { mutableFloatStateOf(ToneConfig.defaultFrequencyHz) }

    val tonePlayer = remember {
        TonePlayer(
            initialFrequencyHz = frequencyHz.toDouble(),
            initialAmplitude = volume.toDouble(),
        )
    }
    val micRecorder = remember { MicRecorder() }

    val playInteractionSource = remember { MutableInteractionSource() }
    val isPlayPressed by playInteractionSource.collectIsPressedAsState()

    val recordInteractionSource = remember { MutableInteractionSource() }
    val isRecordPressed by recordInteractionSource.collectIsPressedAsState()

    var hasMicPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
                PackageManager.PERMISSION_GRANTED
        )
    }
    var permissionDenied by remember { mutableStateOf(false) }

    val micPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { granted ->
        hasMicPermission = granted
        permissionDenied = !granted
    }

    val waveform by micRecorder.waveform.collectAsState()
    val hasRecording by micRecorder.hasRecording.collectAsState()
    val recordedDurationSec by micRecorder.recordedDurationSec.collectAsState()
    val recordedPeakPercent by micRecorder.recordedPeakPercent.collectAsState()
    val isPlayingBack by micRecorder.isPlayingBack.collectAsState()
    val micError by micRecorder.errorMessage.collectAsState()
    val numberFormat = remember { NumberFormat.getIntegerInstance() }

    LaunchedEffect(volume) {
        tonePlayer.amplitude = volume.toDouble()
    }

    LaunchedEffect(frequencyHz) {
        tonePlayer.frequencyHz = frequencyHz.toDouble()
    }

    LaunchedEffect(isPlayPressed) {
        if (isPlayPressed) {
            tonePlayer.start()
        } else {
            tonePlayer.stop()
        }
    }

    LaunchedEffect(isRecordPressed, hasMicPermission) {
        if (isRecordPressed) {
            if (hasMicPermission) {
                micRecorder.start(context)
            } else {
                micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
            }
        } else {
            micRecorder.stop()
        }
    }

    DisposableEffect(lifecycleOwner, tonePlayer, micRecorder) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_PAUSE) {
                tonePlayer.stop()
                micRecorder.stopAll()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            tonePlayer.stop()
            micRecorder.stopAll()
        }
    }

    val displayFreqHz = frequencyHz.roundToInt()
    val minFreqHz = ToneConfig.minFrequencyHz
    val maxFreqHz = ToneConfig.maxFrequencyHz
    val nyquistHz = tonePlayer.nyquistFrequencyHz
    val isRecording = isRecordPressed && hasMicPermission

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 24.dp, vertical = 20.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        // --- Tone Generator Section ---
        Text(
            text = if (isPlayPressed) "Playing $displayFreqHz Hz..." else "Tone Generator ($displayFreqHz Hz)",
            style = MaterialTheme.typography.headlineSmall,
        )

        Spacer(modifier = Modifier.height(20.dp))

        Column(modifier = Modifier.fillMaxWidth()) {
            Text(
                text = "Volume: ${(volume * 100).roundToInt()}%",
                style = MaterialTheme.typography.titleMedium,
            )
            Slider(
                value = volume,
                onValueChange = { volume = it },
                valueRange = 0f..1f,
            )
        }

        Spacer(modifier = Modifier.height(8.dp))

        Column(modifier = Modifier.fillMaxWidth()) {
            Text(
                text = "Frequency: $displayFreqHz Hz",
                style = MaterialTheme.typography.titleMedium,
            )
            Slider(
                value = frequencyHz,
                onValueChange = { frequencyHz = it },
                valueRange = minFreqHz..maxFreqHz,
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = "${numberFormat.format(minFreqHz.roundToInt())} Hz",
                    style = MaterialTheme.typography.labelSmall,
                )
                Text(
                    text = "${numberFormat.format(maxFreqHz.roundToInt())} Hz",
                    style = MaterialTheme.typography.labelSmall,
                )
            }
            Spacer(modifier = Modifier.height(8.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
            ) {
                ToneConfig.frequencyStepDeltas.forEach { delta ->
                    OutlinedButton(
                        onClick = {
                            frequencyHz = (frequencyHz + delta).coerceIn(minFreqHz, maxFreqHz)
                        },
                    ) {
                        Text(if (delta > 0) "+$delta" else delta.toString())
                    }
                }
            }
            if (displayFreqHz >= nyquistHz) {
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = "Muted above this device's $nyquistHz Hz audio limit (half of ${tonePlayer.nativeSampleRate} Hz sample rate).",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
            }
        }

        Spacer(modifier = Modifier.height(20.dp))

        Button(
            onClick = {},
            interactionSource = playInteractionSource,
        ) {
            Text(
                text = if (isPlayPressed) "Release to Stop" else "Hold to Play",
                modifier = Modifier.padding(horizontal = 24.dp, vertical = 10.dp),
            )
        }

        Spacer(modifier = Modifier.height(28.dp))
        HorizontalDivider()
        Spacer(modifier = Modifier.height(24.dp))

        // --- Microphone Recorder & Waveform Section ---
        Text(
            text = when {
                isRecording -> "Recording Microphone..."
                isPlayingBack -> "Playing Recording..."
                else -> "Microphone Waveform"
            },
            style = MaterialTheme.typography.titleLarge,
        )

        Spacer(modifier = Modifier.height(12.dp))

        WaveformView(
            amplitudes = waveform,
            isRecording = isRecording,
            isPlayingBack = isPlayingBack,
            modifier = Modifier
                .fillMaxWidth()
                .height(110.dp),
        )

        if (hasRecording && !isRecording) {
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = if (recordedPeakPercent < 3) {
                    "Captured mic peak: $recordedPeakPercent% (very quiet — check Emulator ⋮ → Microphone & Windows mic volume)"
                } else {
                    "Captured mic peak: $recordedPeakPercent%"
                },
                style = MaterialTheme.typography.bodySmall,
                color = if (recordedPeakPercent < 3) {
                    MaterialTheme.colorScheme.error
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
            )
        }

        if (permissionDenied) {
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = "Microphone permission denied. Please grant access to record.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
            )
        } else if (micError != null) {
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = micError.orEmpty(),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
            )
        }

        Spacer(modifier = Modifier.height(16.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterHorizontally),
        ) {
            Button(
                onClick = {},
                interactionSource = recordInteractionSource,
                colors = if (isRecording) {
                    ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)
                } else {
                    ButtonDefaults.buttonColors()
                },
            ) {
                Text(
                    text = if (isRecording) "Release to Stop" else "Hold to Record",
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 10.dp),
                )
            }

            OutlinedButton(
                onClick = { micRecorder.togglePlayback() },
                enabled = hasRecording && !isRecording,
            ) {
                val durationLabel = String.format(java.util.Locale.US, "%.1fs", recordedDurationSec)
                Text(
                    text = if (isPlayingBack) {
                        "Stop Playback"
                    } else if (hasRecording) {
                        "Play ($durationLabel)"
                    } else {
                        "Play Recording"
                    },
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 10.dp),
                )
            }
        }
    }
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

                // Center baseline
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
fun ToneButtonScreenPreview() {
    Test1Theme {
        ToneButtonScreen()
    }
}
