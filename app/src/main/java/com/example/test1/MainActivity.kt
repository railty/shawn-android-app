package com.example.test1

import android.app.Activity
import android.Manifest
import android.content.pm.PackageManager
import android.media.AudioManager
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.size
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
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.test1.ui.theme.Test1Theme
import com.google.android.gms.auth.api.identity.Identity
import com.google.android.gms.common.api.ApiException
import java.io.File
import java.text.NumberFormat
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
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
    val lastSavedFilePath by micRecorder.lastSavedFilePath.collectAsState()
    val recordings by micRecorder.recordings.collectAsState()
    val selectedRecordingPath by micRecorder.selectedRecordingPath.collectAsState()
    val driveStatus by DriveSyncManager.status.collectAsState()
    val driveFilesChangedRevision by DriveSyncManager.localFilesChangedRevision.collectAsState()
    val isInPreview = LocalInspectionMode.current
    val numberFormat = remember { NumberFormat.getIntegerInstance() }

    val driveAuthLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartIntentSenderForResult(),
    ) { activityResult ->
        if (activityResult.resultCode != Activity.RESULT_OK || activityResult.data == null) {
            DriveSyncManager.onAuthorizationFailed("Google Drive connection canceled.")
            return@rememberLauncherForActivityResult
        }
        try {
            val authResult = Identity.getAuthorizationClient(context)
                .getAuthorizationResultFromIntent(activityResult.data)
            DriveSyncManager.onAuthorizationSucceeded(context, authResult.accessToken)
        } catch (e: ApiException) {
            DriveSyncManager.onAuthorizationFailed(
                "Authorization failed (${e.statusCode}): ${e.message ?: "unknown error"}",
            )
        }
    }

    val startDriveConnect: () -> Unit = {
        val request = DriveSyncManager.buildAuthorizationRequest()
        Identity.getAuthorizationClient(context)
            .authorize(request)
            .addOnSuccessListener { result ->
                if (result.hasResolution()) {
                    val pendingIntent = result.pendingIntent
                    if (pendingIntent != null) {
                        driveAuthLauncher.launch(
                            IntentSenderRequest.Builder(pendingIntent.intentSender).build(),
                        )
                    } else {
                        DriveSyncManager.onAuthorizationFailed("Missing Google Drive consent intent.")
                    }
                } else {
                    DriveSyncManager.onAuthorizationSucceeded(context, result.accessToken)
                }
            }
            .addOnFailureListener { e ->
                DriveSyncManager.onAuthorizationFailed(
                    "Unable to start Google Drive authorization: ${e.message ?: "unknown error"}",
                )
            }
    }

    LaunchedEffect(context, micRecorder, isInPreview) {
        if (!isInPreview) {
            micRecorder.refreshRecordings(context)
            DriveSyncManager.initialize(context)
        }
    }

    LaunchedEffect(driveFilesChangedRevision, isInPreview) {
        if (!isInPreview && driveFilesChangedRevision > 0) {
            micRecorder.refreshRecordings(context)
        }
    }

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

    DisposableEffect(lifecycleOwner, tonePlayer, micRecorder, context, isInPreview) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_PAUSE) {
                tonePlayer.stop()
                micRecorder.stopAll()
            } else if (event == Lifecycle.Event.ON_RESUME && !isInPreview) {
                if (DriveSyncManager.isConnected(context)) {
                    DriveSyncManager.triggerManualSync(context)
                }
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
            lastSavedFilePath?.let { path ->
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = "Saved: ${MicRecorder.RECORDINGS_DIR_NAME}/${File(path).name}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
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
                val durationLabel = String.format(Locale.US, "%.1fs", recordedDurationSec)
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

        Spacer(modifier = Modifier.height(24.dp))
        HorizontalDivider()
        Spacer(modifier = Modifier.height(16.dp))

        GoogleDriveSyncSection(
            status = driveStatus,
            onConnect = startDriveConnect,
            onSyncNow = { DriveSyncManager.triggerManualSync(context) },
            onDisconnect = { DriveSyncManager.disconnect(context) },
        )

        Spacer(modifier = Modifier.height(20.dp))
        HorizontalDivider()
        Spacer(modifier = Modifier.height(16.dp))

        SavedRecordingsSection(
            recordings = recordings,
            selectedPath = selectedRecordingPath,
            isRecording = isRecording,
            isPlayingBack = isPlayingBack,
            onSelect = { recording -> micRecorder.selectRecording(recording) },
        )
    }
}

@Composable
private fun GoogleDriveSyncSection(
    status: DriveSyncStatus,
    onConnect: () -> Unit,
    onSyncNow: () -> Unit,
    onDisconnect: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = "Google Drive Sync",
                style = MaterialTheme.typography.titleMedium,
            )

            val subtitle = when {
                !status.isConnected -> "Auto-upload recordings to \"${DriveSyncManager.DRIVE_FOLDER_NAME}\" and sync renames/deletes from Drive."
                status.isSyncing -> "Syncing with Google Drive..."
                status.lastSyncEpochMs > 0L -> {
                    val timeLabel = formatSyncTime(status.lastSyncEpochMs)
                    val detail = status.lastMessage?.let { " • $it" }.orEmpty()
                    "Folder: ${DriveSyncManager.DRIVE_FOLDER_NAME}\nLast synced $timeLabel$detail"
                }
                else -> "Folder: ${DriveSyncManager.DRIVE_FOLDER_NAME}"
            }
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            if (status.lastError != null) {
                Text(
                    text = status.lastError,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
            } else if (!status.isConnected && status.lastMessage != null) {
                Text(
                    text = status.lastMessage,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                if (!status.isConnected) {
                    Button(onClick = onConnect) {
                        Text("Connect Google Drive")
                    }
                } else if (status.needsReauth) {
                    Button(onClick = onConnect) {
                        Text("Reconnect")
                    }
                    OutlinedButton(onClick = onDisconnect) {
                        Text("Disconnect")
                    }
                } else {
                    Button(
                        onClick = onSyncNow,
                        enabled = !status.isSyncing,
                    ) {
                        Text(if (status.isSyncing) "Syncing..." else "Sync Now")
                    }
                    OutlinedButton(
                        onClick = onDisconnect,
                        enabled = !status.isSyncing,
                    ) {
                        Text("Disconnect")
                    }
                }
            }
        }
    }
}

private fun formatSyncTime(epochMs: Long): String =
    SimpleDateFormat("MMM d, HH:mm:ss", Locale.US).format(Date(epochMs))

@Composable
private fun SavedRecordingsSection(
    recordings: List<SavedRecording>,
    selectedPath: String?,
    isRecording: Boolean,
    isPlayingBack: Boolean,
    onSelect: (SavedRecording) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            text = "Saved Recordings (${recordings.size})",
            style = MaterialTheme.typography.titleMedium,
        )

        if (recordings.isEmpty()) {
            Text(
                text = "No saved recordings yet. Hold to Record to create one.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            return
        }

        recordings.forEach { recording ->
            val isSelected = recording.path == selectedPath
            val isPlayingItem = isSelected && isPlayingBack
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
                    .clickable(enabled = !isRecording) { onSelect(recording) },
                shape = RoundedCornerShape(10.dp),
                color = containerColor,
                border = BorderStroke(
                    width = if (isSelected) 1.5.dp else 1.dp,
                    color = borderColor,
                ),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 10.dp),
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
