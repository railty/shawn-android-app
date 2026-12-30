package com.railty.shawnandroidapp

import android.Manifest
import android.app.Activity
import android.content.pm.PackageManager
import android.media.AudioManager
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.tooling.preview.Preview
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.railty.shawnandroidapp.ui.theme.Test1Theme
import com.google.android.gms.auth.api.identity.Identity
import com.google.android.gms.common.api.ApiException

enum class AppDestination(
    val label: String,
    val title: String,
    val iconRes: Int,
) {
    AUDIO(label = "Audio", title = "Audio", iconRes = R.drawable.ic_mic),
    VIDEO(label = "Camera", title = "Camera", iconRes = R.drawable.ic_videocam),
    FACE(label = "Face", title = "Face Changer", iconRes = R.drawable.ic_face),
    SETTINGS(label = "Settings", title = "Settings", iconRes = R.drawable.ic_settings),
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        volumeControlStream = AudioManager.STREAM_MUSIC
        enableEdgeToEdge()
        setContent {
            Test1Theme {
                AppRoot()
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AppRoot() {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val isInPreview = LocalInspectionMode.current

    var selectedDestination by rememberSaveable { mutableStateOf(AppDestination.AUDIO) }
    var selectedAudioTab by rememberSaveable { mutableStateOf(AudioTab.RECORDER) }
    var selectedVideoTab by rememberSaveable { mutableStateOf(VideoTab.RECORD) }
    var isVideoFullscreen by rememberSaveable { mutableStateOf(false) }

    var toneVolume by remember { mutableFloatStateOf(ToneConfig.defaultVolume) }
    var toneFrequencyHz by remember { mutableFloatStateOf(ToneConfig.defaultFrequencyHz) }
    var isTonePlaying by remember { mutableStateOf(false) }

    var playbackGainSettings by remember {
        mutableStateOf(
            if (isInPreview) {
                PlaybackGainSettings()
            } else {
                PlaybackSettingsStore.load(context)
            },
        )
    }

    val tonePlayer = remember {
        TonePlayer(
            initialFrequencyHz = toneFrequencyHz.toDouble(),
            initialAmplitude = toneVolume.toDouble(),
        )
    }
    val initialGainSettings = playbackGainSettings
    val micRecorder = remember {
        MicRecorder().apply {
            this.playbackGainSettings = initialGainSettings
        }
    }
    val videoRecorder = remember { VideoRecorder() }
    val faceController = remember(isInPreview) {
        if (isInPreview) {
            null
        } else {
            FaceChangerController(
                context = context,
                onVideoSaved = { videoRecorder.refreshVideos(context) },
            )
        }
    }

    var hasMicPermission by remember {
        mutableStateOf(
            isInPreview || ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.RECORD_AUDIO,
            ) == PackageManager.PERMISSION_GRANTED,
        )
    }
    var hasCameraPermission by remember {
        mutableStateOf(
            isInPreview || ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.CAMERA,
            ) == PackageManager.PERMISSION_GRANTED,
        )
    }
    var permissionDenied by remember { mutableStateOf(false) }
    var videoPermissionDenied by remember { mutableStateOf(false) }

    val micPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { granted ->
        hasMicPermission = granted
        permissionDenied = !granted
    }

    val videoPermissionsLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions(),
    ) { results ->
        val cameraGranted = results[Manifest.permission.CAMERA]
            ?: (ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.CAMERA,
            ) == PackageManager.PERMISSION_GRANTED)
        val audioGranted = results[Manifest.permission.RECORD_AUDIO]
            ?: (ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.RECORD_AUDIO,
            ) == PackageManager.PERMISSION_GRANTED)
        hasCameraPermission = cameraGranted
        hasMicPermission = audioGranted
        videoPermissionDenied = !cameraGranted
    }

    val photoImportLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetMultipleContents(),
    ) { uris ->
        if (uris.isNotEmpty()) {
            videoRecorder.importPhotos(context, uris)
        }
    }

    val waveform by micRecorder.waveform.collectAsState()
    val isRecording by micRecorder.isRecording.collectAsState()
    val hasRecording by micRecorder.hasRecording.collectAsState()
    val recordedDurationSec by micRecorder.recordedDurationSec.collectAsState()
    val recordedPeakPercent by micRecorder.recordedPeakPercent.collectAsState()
    val isPlayingBack by micRecorder.isPlayingBack.collectAsState()
    val micError by micRecorder.errorMessage.collectAsState()
    val lastSavedFilePath by micRecorder.lastSavedFilePath.collectAsState()
    val recordings by micRecorder.recordings.collectAsState()
    val selectedRecordingPath by micRecorder.selectedRecordingPath.collectAsState()
    val isCameraReady by videoRecorder.isCameraReady.collectAsState()
    val previewAspectRatio by videoRecorder.previewAspectRatio.collectAsState()
    val isVideoStarting by videoRecorder.isStarting.collectAsState()
    val isVideoRecording by videoRecorder.isRecording.collectAsState()
    val isCapturingPhoto by videoRecorder.isCapturingPhoto.collectAsState()
    val videoRecordingDurationMs by videoRecorder.recordingDurationMs.collectAsState()
    val useFrontCamera by videoRecorder.useFrontCamera.collectAsState()
    val canSwitchCamera by videoRecorder.canSwitchCamera.collectAsState()
    val includeVideoAudio by videoRecorder.includeAudio.collectAsState()
    val videoError by videoRecorder.errorMessage.collectAsState()
    val lastSavedVideoPath by videoRecorder.lastSavedFilePath.collectAsState()
    val videos by videoRecorder.videos.collectAsState()
    val selectedVideoPath by videoRecorder.selectedVideoPath.collectAsState()
    val photos by videoRecorder.photos.collectAsState()
    val selectedPhotoPath by videoRecorder.selectedPhotoPath.collectAsState()
    val driveStatus by DriveSyncManager.status.collectAsState()
    val driveFilesChangedRevision by DriveSyncManager.localFilesChangedRevision.collectAsState()
    val updateStatus by AppUpdateChecker.status.collectAsState()
    var dismissedUpdateTag by rememberSaveable { mutableStateOf<String?>(null) }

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

    LaunchedEffect(context, micRecorder, videoRecorder, isInPreview) {
        if (!isInPreview) {
            micRecorder.refreshRecordings(context)
            videoRecorder.refreshVideos(context)
            videoRecorder.refreshPhotos(context)
            DriveSyncManager.initialize(context)
            AppUpdateChecker.checkForUpdate(force = false)
        }
    }

    LaunchedEffect(driveFilesChangedRevision, isInPreview) {
        if (!isInPreview && driveFilesChangedRevision > 0) {
            micRecorder.refreshRecordings(context)
            videoRecorder.refreshVideos(context)
            videoRecorder.refreshPhotos(context)
        }
    }

    LaunchedEffect(playbackGainSettings) {
        micRecorder.playbackGainSettings = playbackGainSettings
        if (!isInPreview) {
            PlaybackSettingsStore.save(context, playbackGainSettings)
        }
    }

    LaunchedEffect(toneVolume) {
        tonePlayer.amplitude = toneVolume.toDouble()
    }

    LaunchedEffect(toneFrequencyHz) {
        tonePlayer.frequencyHz = toneFrequencyHz.toDouble()
    }

    LaunchedEffect(selectedDestination, selectedAudioTab, selectedVideoTab) {
        if (selectedDestination != AppDestination.AUDIO || selectedAudioTab != AudioTab.RECORDER) {
            micRecorder.stopAll()
        }
        if (selectedDestination != AppDestination.AUDIO || selectedAudioTab != AudioTab.TONE) {
            isTonePlaying = false
            tonePlayer.stop()
        }
        if (selectedDestination != AppDestination.VIDEO || selectedVideoTab != VideoTab.RECORD) {
            videoRecorder.stopRecording()
        }
        if (selectedDestination != AppDestination.VIDEO || selectedVideoTab != VideoTab.PLAYBACK) {
            isVideoFullscreen = false
        }
        if (selectedDestination != AppDestination.FACE) {
            faceController?.stopActiveModes()
        }
    }

    DisposableEffect(lifecycleOwner, tonePlayer, micRecorder, videoRecorder, faceController, context, isInPreview) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_PAUSE) {
                isTonePlaying = false
                tonePlayer.stop()
                micRecorder.stopAll()
                videoRecorder.stopRecording()
                faceController?.stopActiveModes()
            } else if (event == Lifecycle.Event.ON_RESUME && !isInPreview) {
                hasMicPermission = ContextCompat.checkSelfPermission(
                    context,
                    Manifest.permission.RECORD_AUDIO,
                ) == PackageManager.PERMISSION_GRANTED
                hasCameraPermission = ContextCompat.checkSelfPermission(
                    context,
                    Manifest.permission.CAMERA,
                ) == PackageManager.PERMISSION_GRANTED
                if (DriveSyncManager.isConnected(context)) {
                    DriveSyncManager.triggerManualSync(context)
                }
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            isTonePlaying = false
            tonePlayer.stop()
            micRecorder.stopAll()
            videoRecorder.stopRecording()
            faceController?.release()
        }
    }

    val showFullscreenVideo = isVideoFullscreen &&
        selectedDestination == AppDestination.VIDEO &&
        selectedVideoTab == VideoTab.PLAYBACK

    Scaffold(
        modifier = Modifier.fillMaxSize(),
        topBar = {
            if (!showFullscreenVideo) {
                TopAppBar(
                    title = { Text(selectedDestination.title) },
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = MaterialTheme.colorScheme.surface,
                    ),
                )
            }
        },
        bottomBar = {
            if (!showFullscreenVideo) {
                NavigationBar {
                    AppDestination.entries.forEach { destination ->
                        NavigationBarItem(
                            selected = selectedDestination == destination,
                            onClick = { selectedDestination = destination },
                            icon = {
                                Icon(
                                    painter = painterResource(destination.iconRes),
                                    contentDescription = destination.label,
                                )
                            },
                            label = { Text(destination.label) },
                        )
                    }
                }
            }
        },
    ) { innerPadding ->
        val contentModifier = if (showFullscreenVideo) Modifier else Modifier.padding(innerPadding)

        when (selectedDestination) {
            AppDestination.AUDIO -> AudioScreen(
                selectedTab = selectedAudioTab,
                onSelectTab = { selectedAudioTab = it },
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
                onRecordStart = {
                    if (hasMicPermission) {
                        micRecorder.start(context)
                    } else {
                        micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                    }
                },
                onRecordStop = {
                    micRecorder.stop()
                },
                onTogglePlayback = {
                    micRecorder.togglePlayback()
                },
                onSelectRecording = { recording ->
                    micRecorder.selectRecording(recording)
                },
                toneVolume = toneVolume,
                onToneVolumeChange = { toneVolume = it },
                toneFrequencyHz = toneFrequencyHz,
                onToneFrequencyChange = { toneFrequencyHz = it },
                isTonePlaying = isTonePlaying,
                nyquistFrequencyHz = tonePlayer.nyquistFrequencyHz,
                nativeSampleRate = tonePlayer.nativeSampleRate,
                onToneStart = {
                    isTonePlaying = true
                    tonePlayer.start()
                },
                onToneStop = {
                    isTonePlaying = false
                    tonePlayer.stop()
                },
                modifier = contentModifier,
            )

            AppDestination.VIDEO -> VideoScreen(
                selectedTab = selectedVideoTab,
                onSelectTab = { selectedVideoTab = it },
                hasCameraPermission = hasCameraPermission,
                hasMicPermission = hasMicPermission,
                permissionDenied = videoPermissionDenied,
                isCameraReady = isCameraReady,
                isStarting = isVideoStarting,
                isRecording = isVideoRecording,
                isCapturingPhoto = isCapturingPhoto,
                recordingDurationMs = videoRecordingDurationMs,
                useFrontCamera = useFrontCamera,
                canSwitchCamera = canSwitchCamera,
                includeAudio = includeVideoAudio,
                lastSavedFilePath = lastSavedVideoPath,
                videoError = videoError,
                videos = videos,
                selectedVideoPath = selectedVideoPath,
                photos = photos,
                selectedPhotoPath = selectedPhotoPath,
                onBindCamera = { previewView, useFront ->
                    videoRecorder.bindCamera(context, lifecycleOwner, previewView, useFront)
                },
                onUnbindCamera = {
                    videoRecorder.unbindCamera(context)
                },
                onRequestPermissions = {
                    videoPermissionsLauncher.launch(
                        arrayOf(Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO),
                    )
                },
                onToggleCamera = { videoRecorder.toggleCamera() },
                onToggleIncludeAudio = { videoRecorder.toggleIncludeAudio() },
                onRecordStart = {
                    if (hasCameraPermission) {
                        videoRecorder.startRecording(context, hasMicPermission)
                    } else {
                        videoPermissionsLauncher.launch(
                            arrayOf(Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO),
                        )
                    }
                },
                onRecordStop = { videoRecorder.stopRecording() },
                onTakePhoto = {
                    if (hasCameraPermission) {
                        videoRecorder.takePhoto(context)
                    } else {
                        videoPermissionsLauncher.launch(
                            arrayOf(Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO),
                        )
                    }
                },
                onSelectVideo = { video -> videoRecorder.selectVideo(video) },
                onSelectPhoto = { photo -> videoRecorder.selectPhoto(photo) },
                onImportPhotos = { photoImportLauncher.launch("image/*") },
                previewAspectRatio = previewAspectRatio,
                isFullscreen = showFullscreenVideo,
                onFullscreenChange = { isVideoFullscreen = it },
                modifier = contentModifier,
            )

            AppDestination.FACE -> FaceScreen(
                controller = faceController,
                hasCameraPermission = hasCameraPermission,
                permissionDenied = videoPermissionDenied,
                onRequestCameraPermission = {
                    videoPermissionsLauncher.launch(
                        arrayOf(Manifest.permission.CAMERA),
                    )
                },
                modifier = contentModifier,
            )

            AppDestination.SETTINGS -> SettingsScreen(
                playbackGainSettings = playbackGainSettings,
                onPlaybackGainSettingsChange = { playbackGainSettings = it },
                driveStatus = driveStatus,
                onDriveConnect = startDriveConnect,
                onDriveSyncNow = { DriveSyncManager.triggerManualSync(context) },
                onDriveDisconnect = { DriveSyncManager.disconnect(context) },
                updateStatus = updateStatus,
                onCheckForUpdates = { AppUpdateChecker.checkForUpdate(force = true) },
                onOpenUpdate = { release -> AppUpdateChecker.openUpdate(context, release) },
                modifier = contentModifier,
            )
        }

        val promptRelease = updateStatus.availableRelease
        if (promptRelease != null && promptRelease.tag != dismissedUpdateTag) {
            AlertDialog(
                onDismissRequest = { dismissedUpdateTag = promptRelease.tag },
                title = { Text("Update available") },
                text = {
                    Text(
                        "Shawn Android App v${promptRelease.version} is ready " +
                            "(you have v${updateStatus.currentVersion}). Download and install the latest APK?",
                    )
                },
                confirmButton = {
                    TextButton(
                        onClick = {
                            dismissedUpdateTag = promptRelease.tag
                            AppUpdateChecker.openUpdate(context, promptRelease)
                        },
                    ) {
                        Text("Update")
                    }
                },
                dismissButton = {
                    TextButton(onClick = { dismissedUpdateTag = promptRelease.tag }) {
                        Text("Later")
                    }
                },
            )
        }
    }
}

@Preview(showBackground = true)
@Composable
private fun AppRootPreview() {
    Test1Theme {
        AppRoot()
    }
}
