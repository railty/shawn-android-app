package com.railty.shawnandroidapp

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.graphics.Bitmap
import android.net.Uri
import android.view.ViewGroup
import androidx.activity.compose.BackHandler
import androidx.annotation.OptIn
import androidx.camera.view.PreviewView
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import com.railty.shawnandroidapp.ui.theme.Test1Theme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale
import kotlin.time.Duration.Companion.milliseconds

enum class VideoTab(val label: String) {
    RECORD("Capture"),
    PLAYBACK("Gallery"),
}

enum class CaptureMode(val label: String) {
    VIDEO("Video"),
    PHOTO("Photo"),
}

private sealed interface SavedMediaItem {
    val path: String
    val lastModified: Long

    data class Video(val value: SavedVideo) : SavedMediaItem {
        override val path: String get() = value.path
        override val lastModified: Long get() = value.file.lastModified()
    }

    data class Photo(val value: SavedPhoto) : SavedMediaItem {
        override val path: String get() = value.path
        override val lastModified: Long get() = value.file.lastModified()
    }
}

private fun combineSavedMedia(
    videos: List<SavedVideo>,
    photos: List<SavedPhoto>,
): List<SavedMediaItem> = buildList {
    videos.forEach { add(SavedMediaItem.Video(it)) }
    photos.forEach { add(SavedMediaItem.Photo(it)) }
}.sortedWith(
    compareByDescending<SavedMediaItem> { it.lastModified }
        .thenByDescending { File(it.path).name },
)

@Composable
fun VideoScreen(
    selectedTab: VideoTab,
    onSelectTab: (VideoTab) -> Unit,
    hasCameraPermission: Boolean,
    hasMicPermission: Boolean,
    permissionDenied: Boolean,
    isCameraReady: Boolean,
    isStarting: Boolean,
    isRecording: Boolean,
    isCapturingPhoto: Boolean = false,
    recordingDurationMs: Long,
    useFrontCamera: Boolean,
    canSwitchCamera: Boolean,
    includeAudio: Boolean,
    lastSavedFilePath: String?,
    videoError: String?,
    videos: List<SavedVideo>,
    selectedVideoPath: String?,
    photos: List<SavedPhoto> = emptyList(),
    selectedPhotoPath: String? = null,
    onBindCamera: (PreviewView, Boolean) -> Unit,
    onUnbindCamera: () -> Unit,
    onRequestPermissions: () -> Unit,
    onToggleCamera: () -> Unit,
    onToggleIncludeAudio: () -> Unit,
    onRecordStart: () -> Unit,
    onRecordStop: () -> Unit,
    onTakePhoto: () -> Unit = {},
    onSelectVideo: (SavedVideo) -> Unit,
    onSelectPhoto: (SavedPhoto) -> Unit = {},
    onImportPhotos: () -> Unit = {},
    previewAspectRatio: Float = DEFAULT_PORTRAIT_VIDEO_ASPECT_RATIO,
    isFullscreen: Boolean = false,
    onFullscreenChange: (Boolean) -> Unit = {},
    modifier: Modifier = Modifier,
) {
    var holdMode by rememberSaveable { mutableStateOf(false) }
    var captureMode by rememberSaveable { mutableStateOf(CaptureMode.VIDEO) }
    var selectedMediaIsPhoto by rememberSaveable { mutableStateOf(false) }

    LaunchedEffect(photos.size, videos.size, selectedPhotoPath, selectedVideoPath) {
        if (selectedMediaIsPhoto && selectedPhotoPath == null && videos.isNotEmpty()) {
            selectedMediaIsPhoto = false
        } else if (!selectedMediaIsPhoto && selectedVideoPath == null && photos.isNotEmpty()) {
            selectedMediaIsPhoto = true
        }
    }

    Column(modifier = modifier.fillMaxSize()) {
        if (!(isFullscreen && selectedTab == VideoTab.PLAYBACK)) {
            PrimaryTabRow(selectedTabIndex = selectedTab.ordinal) {
                VideoTab.entries.forEach { tab ->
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
        }

        when (selectedTab) {
            VideoTab.RECORD -> RecordTabContent(
                captureMode = captureMode,
                onSelectCaptureMode = { captureMode = it },
                hasCameraPermission = hasCameraPermission,
                hasMicPermission = hasMicPermission,
                permissionDenied = permissionDenied,
                isCameraReady = isCameraReady,
                isStarting = isStarting,
                isRecording = isRecording,
                isCapturingPhoto = isCapturingPhoto,
                recordingDurationMs = recordingDurationMs,
                useFrontCamera = useFrontCamera,
                canSwitchCamera = canSwitchCamera,
                includeAudio = includeAudio,
                previewAspectRatio = previewAspectRatio,
                holdMode = holdMode,
                onToggleHoldMode = { holdMode = !holdMode },
                lastSavedFilePath = lastSavedFilePath,
                videoError = videoError,
                videos = videos,
                selectedVideoPath = selectedVideoPath,
                photos = photos,
                selectedPhotoPath = selectedPhotoPath,
                selectedMediaIsPhoto = selectedMediaIsPhoto,
                onBindCamera = onBindCamera,
                onUnbindCamera = onUnbindCamera,
                onRequestPermissions = onRequestPermissions,
                onToggleCamera = onToggleCamera,
                onToggleIncludeAudio = onToggleIncludeAudio,
                onRecordStart = onRecordStart,
                onRecordStop = onRecordStop,
                onTakePhoto = {
                    selectedMediaIsPhoto = true
                    onTakePhoto()
                },
                onOpenPlayback = { onSelectTab(VideoTab.PLAYBACK) },
                onSelectVideo = { video ->
                    selectedMediaIsPhoto = false
                    onSelectVideo(video)
                    onSelectTab(VideoTab.PLAYBACK)
                },
                onSelectPhoto = { photo ->
                    selectedMediaIsPhoto = true
                    onSelectPhoto(photo)
                    onSelectTab(VideoTab.PLAYBACK)
                },
            )

            VideoTab.PLAYBACK -> PlaybackTabContent(
                videos = videos,
                selectedVideoPath = selectedVideoPath,
                photos = photos,
                selectedPhotoPath = selectedPhotoPath,
                selectedMediaIsPhoto = selectedMediaIsPhoto,
                isFullscreen = isFullscreen,
                onFullscreenChange = onFullscreenChange,
                onSelectVideo = { video ->
                    selectedMediaIsPhoto = false
                    onSelectVideo(video)
                },
                onSelectPhoto = { photo ->
                    selectedMediaIsPhoto = true
                    onSelectPhoto(photo)
                },
                onImportPhotos = {
                    selectedMediaIsPhoto = true
                    onImportPhotos()
                },
                onGoToRecord = { onSelectTab(VideoTab.RECORD) },
            )
        }
    }
}

@Composable
private fun RecordTabContent(
    captureMode: CaptureMode,
    onSelectCaptureMode: (CaptureMode) -> Unit,
    hasCameraPermission: Boolean,
    hasMicPermission: Boolean,
    permissionDenied: Boolean,
    isCameraReady: Boolean,
    isStarting: Boolean,
    isRecording: Boolean,
    isCapturingPhoto: Boolean,
    recordingDurationMs: Long,
    useFrontCamera: Boolean,
    canSwitchCamera: Boolean,
    includeAudio: Boolean,
    previewAspectRatio: Float,
    holdMode: Boolean,
    onToggleHoldMode: () -> Unit,
    lastSavedFilePath: String?,
    videoError: String?,
    videos: List<SavedVideo>,
    selectedVideoPath: String?,
    photos: List<SavedPhoto>,
    selectedPhotoPath: String?,
    selectedMediaIsPhoto: Boolean,
    onBindCamera: (PreviewView, Boolean) -> Unit,
    onUnbindCamera: () -> Unit,
    onRequestPermissions: () -> Unit,
    onToggleCamera: () -> Unit,
    onToggleIncludeAudio: () -> Unit,
    onRecordStart: () -> Unit,
    onRecordStop: () -> Unit,
    onTakePhoto: () -> Unit,
    onOpenPlayback: () -> Unit,
    onSelectVideo: (SavedVideo) -> Unit,
    onSelectPhoto: (SavedPhoto) -> Unit,
) {
    val mediaItems = remember(videos, photos) { combineSavedMedia(videos, photos) }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item(key = "camera_card") {
            CameraRecorderCard(
                captureMode = captureMode,
                onSelectCaptureMode = onSelectCaptureMode,
                hasCameraPermission = hasCameraPermission,
                hasMicPermission = hasMicPermission,
                permissionDenied = permissionDenied,
                isCameraReady = isCameraReady,
                isStarting = isStarting,
                isRecording = isRecording,
                isCapturingPhoto = isCapturingPhoto,
                recordingDurationMs = recordingDurationMs,
                useFrontCamera = useFrontCamera,
                canSwitchCamera = canSwitchCamera,
                includeAudio = includeAudio,
                previewAspectRatio = previewAspectRatio,
                holdMode = holdMode,
                onToggleHoldMode = onToggleHoldMode,
                lastSavedFilePath = lastSavedFilePath,
                videoError = videoError,
                hasSavedMedia = mediaItems.isNotEmpty(),
                selectedVideoDurationMs = if (selectedMediaIsPhoto) {
                    0L
                } else {
                    videos.firstOrNull { it.path == selectedVideoPath }?.durationMs ?: 0L
                },
                onBindCamera = onBindCamera,
                onUnbindCamera = onUnbindCamera,
                onRequestPermissions = onRequestPermissions,
                onToggleCamera = onToggleCamera,
                onToggleIncludeAudio = onToggleIncludeAudio,
                onRecordStart = onRecordStart,
                onRecordStop = onRecordStop,
                onTakePhoto = onTakePhoto,
                onOpenPlayback = onOpenPlayback,
            )
        }

        item(key = "videos_header") {
            Text(
                text = "Saved Media (${mediaItems.size})",
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.padding(top = 4.dp, start = 4.dp, end = 4.dp),
            )
        }

        if (mediaItems.isEmpty()) {
            item(key = "videos_empty") {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                ) {
                    Text(
                        text = "No saved photos or videos yet. Capture one above to see it here.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(16.dp),
                    )
                }
            }
        } else {
            items(
                items = mediaItems,
                key = { it.path },
            ) { item ->
                when (item) {
                    is SavedMediaItem.Video -> SavedVideoRow(
                        video = item.value,
                        isSelected = !selectedMediaIsPhoto && item.path == selectedVideoPath,
                        isPlayingItem = false,
                        enabled = !isRecording && !isStarting && !isCapturingPhoto,
                        onClick = { onSelectVideo(item.value) },
                    )

                    is SavedMediaItem.Photo -> SavedPhotoRow(
                        photo = item.value,
                        isSelected = selectedMediaIsPhoto && item.path == selectedPhotoPath,
                        enabled = !isRecording && !isStarting && !isCapturingPhoto,
                        onClick = { onSelectPhoto(item.value) },
                    )
                }
            }
        }
    }
}

@Composable
private fun CameraRecorderCard(
    captureMode: CaptureMode,
    onSelectCaptureMode: (CaptureMode) -> Unit,
    hasCameraPermission: Boolean,
    hasMicPermission: Boolean,
    permissionDenied: Boolean,
    isCameraReady: Boolean,
    isStarting: Boolean,
    isRecording: Boolean,
    isCapturingPhoto: Boolean,
    recordingDurationMs: Long,
    useFrontCamera: Boolean,
    canSwitchCamera: Boolean,
    includeAudio: Boolean,
    previewAspectRatio: Float,
    holdMode: Boolean,
    onToggleHoldMode: () -> Unit,
    lastSavedFilePath: String?,
    videoError: String?,
    hasSavedMedia: Boolean,
    selectedVideoDurationMs: Long,
    onBindCamera: (PreviewView, Boolean) -> Unit,
    onUnbindCamera: () -> Unit,
    onRequestPermissions: () -> Unit,
    onToggleCamera: () -> Unit,
    onToggleIncludeAudio: () -> Unit,
    onRecordStart: () -> Unit,
    onRecordStop: () -> Unit,
    onTakePhoto: () -> Unit,
    onOpenPlayback: () -> Unit,
) {
    val isInPreview = LocalInspectionMode.current
    val context = LocalContext.current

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
            // Fixed-height header row so buttons below never shift vertically.
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = when {
                        isRecording -> "Recording..."
                        isStarting -> "Starting..."
                        isCapturingPhoto -> "Saving photo..."
                        captureMode == CaptureMode.PHOTO -> "Photo"
                        else -> "Video"
                    },
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )

                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (captureMode == CaptureMode.VIDEO) {
                        Surface(
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .clickable(enabled = !isRecording && !isStarting && !isCapturingPhoto) {
                                    onToggleHoldMode()
                                },
                            shape = RoundedCornerShape(8.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant,
                        ) {
                            Text(
                                text = if (holdMode) "Hold" else "Tap",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                            )
                        }

                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = if (isRecording) {
                                MaterialTheme.colorScheme.errorContainer
                            } else {
                                MaterialTheme.colorScheme.secondaryContainer
                            },
                        ) {
                            Text(
                                text = formatDurationClock(recordingDurationMs),
                                style = MaterialTheme.typography.labelLarge,
                                color = if (isRecording) {
                                    MaterialTheme.colorScheme.onErrorContainer
                                } else {
                                    MaterialTheme.colorScheme.onSecondaryContainer
                                },
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                            )
                        }
                    } else {
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = MaterialTheme.colorScheme.secondaryContainer,
                        ) {
                            Text(
                                text = "JPEG",
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.onSecondaryContainer,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                            )
                        }
                    }
                }
            }

            // Camera preview sized to match the recorded video's aspect ratio (WYSIWYG).
            VideoFrameBox(aspectRatio = previewAspectRatio) {
                when {
                    isInPreview -> {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Icon(
                                painter = painterResource(R.drawable.ic_videocam),
                                contentDescription = null,
                                tint = Color.White.copy(alpha = 0.7f),
                                modifier = Modifier.size(40.dp),
                            )
                            Text(
                                text = "Camera preview",
                                style = MaterialTheme.typography.bodySmall,
                                color = Color.White.copy(alpha = 0.7f),
                            )
                        }
                    }

                    !hasCameraPermission -> {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Icon(
                                painter = painterResource(R.drawable.ic_videocam),
                                contentDescription = null,
                                tint = Color.White.copy(alpha = 0.85f),
                                modifier = Modifier.size(36.dp),
                            )
                            Text(
                                text = "Grant camera access to preview and record video.",
                                style = MaterialTheme.typography.bodySmall,
                                color = Color.White.copy(alpha = 0.85f),
                                textAlign = TextAlign.Center,
                            )
                            Button(onClick = onRequestPermissions) {
                                Text("Enable Camera")
                            }
                        }
                    }

                    else -> {
                        val previewView = remember(context) {
                            PreviewView(context).apply {
                                layoutParams = ViewGroup.LayoutParams(
                                    ViewGroup.LayoutParams.MATCH_PARENT,
                                    ViewGroup.LayoutParams.MATCH_PARENT,
                                )
                                implementationMode = PreviewView.ImplementationMode.COMPATIBLE
                                scaleType = PreviewView.ScaleType.FIT_CENTER
                            }
                        }

                        LaunchedEffect(previewView, useFrontCamera, hasCameraPermission) {
                            onBindCamera(previewView, useFrontCamera)
                        }

                        DisposableEffect(previewView) {
                            onDispose {
                                onUnbindCamera()
                            }
                        }

                        AndroidView(
                            factory = { previewView },
                            modifier = Modifier.fillMaxSize(),
                        )

                        if (isRecording) {
                            Surface(
                                modifier = Modifier
                                    .align(Alignment.TopStart)
                                    .padding(10.dp),
                                shape = RoundedCornerShape(100.dp),
                                color = Color.Black.copy(alpha = 0.6f),
                            ) {
                                Row(
                                    modifier = Modifier
                                        .padding(horizontal = 10.dp, vertical = 4.dp)
                                        .semantics(mergeDescendants = true) {},
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(8.dp)
                                            .background(MaterialTheme.colorScheme.error, CircleShape),
                                    )
                                    Text(
                                        text = "REC ${formatDurationClock(recordingDurationMs)}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = Color.White,
                                    )
                                }
                            }
                        }

                        if (!isRecording && !isStarting && !isCapturingPhoto) {
                            Row(
                                modifier = Modifier
                                    .align(Alignment.TopEnd)
                                    .padding(10.dp),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                if (captureMode == CaptureMode.VIDEO) {
                                    val audioActive = includeAudio && hasMicPermission
                                    Surface(
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(100.dp))
                                            .clickable {
                                                if (!hasMicPermission) {
                                                    onRequestPermissions()
                                                    if (!includeAudio) {
                                                        onToggleIncludeAudio()
                                                    }
                                                } else {
                                                    onToggleIncludeAudio()
                                                }
                                            }
                                            .semantics(mergeDescendants = true) {},
                                        shape = RoundedCornerShape(100.dp),
                                        color = Color.Black.copy(alpha = 0.6f),
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                        ) {
                                            Icon(
                                                painter = painterResource(
                                                    if (audioActive) R.drawable.ic_mic else R.drawable.ic_volume_off,
                                                ),
                                                contentDescription = if (audioActive) "Audio on" else "Audio off",
                                                tint = Color.White,
                                                modifier = Modifier.size(16.dp),
                                            )
                                            Text(
                                                text = if (audioActive) "Mic On" else "Muted",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = Color.White,
                                            )
                                        }
                                    }
                                }

                                if (canSwitchCamera) {
                                    Surface(
                                        modifier = Modifier
                                            .size(32.dp)
                                            .clip(CircleShape)
                                            .clickable(onClick = onToggleCamera),
                                        shape = CircleShape,
                                        color = Color.Black.copy(alpha = 0.6f),
                                    ) {
                                        Box(contentAlignment = Alignment.Center) {
                                            Icon(
                                                painter = painterResource(R.drawable.ic_cameraswitch),
                                                contentDescription = if (useFrontCamera) {
                                                    "Switch to back camera"
                                                } else {
                                                    "Switch to front camera"
                                                },
                                                tint = Color.White,
                                                modifier = Modifier.size(18.dp),
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // Mode toggle (Video / Photo)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                CaptureMode.entries.forEach { mode ->
                    val selected = captureMode == mode
                    Surface(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(10.dp))
                            .clickable(enabled = !isRecording && !isStarting && !isCapturingPhoto) {
                                onSelectCaptureMode(mode)
                            },
                        shape = RoundedCornerShape(10.dp),
                        color = if (selected) {
                            MaterialTheme.colorScheme.primaryContainer
                        } else {
                            MaterialTheme.colorScheme.surfaceVariant
                        },
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 8.dp),
                            horizontalArrangement = Arrangement.Center,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(
                                painter = painterResource(
                                    if (mode == CaptureMode.PHOTO) R.drawable.ic_photo_camera else R.drawable.ic_videocam,
                                ),
                                contentDescription = null,
                                tint = if (selected) {
                                    MaterialTheme.colorScheme.onPrimaryContainer
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                },
                                modifier = Modifier.size(16.dp),
                            )
                            Spacer(modifier = Modifier.size(6.dp))
                            Text(
                                text = mode.label,
                                style = MaterialTheme.typography.labelLarge,
                                color = if (selected) {
                                    MaterialTheme.colorScheme.onPrimaryContainer
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                },
                            )
                        }
                    }
                }
            }

            // Action button row — mirrors AudioScreen's RecorderControlCard layout.
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (captureMode == CaptureMode.PHOTO) {
                    Button(
                        onClick = onTakePhoto,
                        enabled = (!hasCameraPermission || isCameraReady) && !isCapturingPhoto && !isRecording && !isStarting,
                        modifier = Modifier
                            .weight(1f)
                            .height(52.dp),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 14.dp),
                    ) {
                        Icon(
                            painter = painterResource(R.drawable.ic_photo_camera),
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(modifier = Modifier.size(8.dp))
                        Text(
                            text = if (isCapturingPhoto) "Saving..." else "Take Photo",
                            style = MaterialTheme.typography.labelLarge,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                } else if (holdMode) {
                    HoldActionButton(
                        isActive = isRecording || isStarting,
                        enabled = !hasCameraPermission || isCameraReady || isRecording,
                        onPressStart = onRecordStart,
                        onPressEnd = onRecordStop,
                        modifier = Modifier.weight(1f),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 14.dp),
                    ) {
                        Icon(
                            painter = painterResource(
                                if (isRecording) R.drawable.ic_stop else R.drawable.ic_videocam,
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
                } else {
                    Button(
                        onClick = {
                            if (isRecording || isStarting) {
                                onRecordStop()
                            } else {
                                onRecordStart()
                            }
                        },
                        enabled = !hasCameraPermission || isCameraReady || isRecording || isStarting,
                        modifier = Modifier
                            .weight(1f)
                            .height(52.dp),
                        colors = if (isRecording || isStarting) {
                            ButtonDefaults.buttonColors(
                                containerColor = MaterialTheme.colorScheme.error,
                                contentColor = MaterialTheme.colorScheme.onError,
                            )
                        } else {
                            ButtonDefaults.buttonColors()
                        },
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 14.dp),
                    ) {
                        Icon(
                            painter = painterResource(
                                if (isRecording || isStarting) R.drawable.ic_stop else R.drawable.ic_videocam,
                            ),
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(modifier = Modifier.size(8.dp))
                        Text(
                            text = when {
                                isRecording -> "Stop"
                                isStarting -> "Starting..."
                                else -> "Record"
                            },
                            style = MaterialTheme.typography.labelLarge,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }

                OutlinedButton(
                    onClick = onOpenPlayback,
                    enabled = hasSavedMedia && !isRecording && !isStarting && !isCapturingPhoto,
                    modifier = Modifier
                        .weight(1f)
                        .height(52.dp),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 14.dp),
                ) {
                    Icon(
                        painter = painterResource(R.drawable.ic_play_arrow),
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(modifier = Modifier.size(6.dp))
                    Text(
                        text = if (hasSavedMedia && selectedVideoDurationMs > 0L) {
                            "Gallery (${formatDurationClock(selectedVideoDurationMs)})"
                        } else {
                            "Gallery"
                        },
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            // Dynamic banners live BELOW buttons so touch targets never shift.
            when {
                permissionDenied && !hasCameraPermission -> {
                    VideoMessageBanner(
                        text = "Camera permission denied. Please grant access to capture photos or video.",
                        isError = true,
                    )
                }

                videoError != null -> {
                    VideoMessageBanner(text = videoError, isError = true)
                }

                captureMode == CaptureMode.VIDEO && hasCameraPermission && includeAudio && !hasMicPermission -> {
                    VideoMessageBanner(
                        text = "Microphone permission not granted — videos will record without audio.",
                        isError = false,
                    )
                }

                lastSavedFilePath != null && !isRecording && !isCapturingPhoto -> {
                    val savedFile = File(lastSavedFilePath)
                    val savedFolder = if (savedFile.extension.equals("jpg", ignoreCase = true)) {
                        VideoRecorder.PHOTOS_DIR_NAME
                    } else {
                        VideoRecorder.VIDEOS_DIR_NAME
                    }
                    Text(
                        text = "Saved • $savedFolder/${savedFile.name}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }

                else -> {
                    Text(
                        text = if (captureMode == CaptureMode.PHOTO) {
                            "Photos save locally and sync to Google Drive when connected."
                        } else {
                            "Clips save locally and sync to Google Drive when connected."
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

@Composable
private fun PlaybackTabContent(
    videos: List<SavedVideo>,
    selectedVideoPath: String?,
    photos: List<SavedPhoto>,
    selectedPhotoPath: String?,
    selectedMediaIsPhoto: Boolean,
    isFullscreen: Boolean,
    onFullscreenChange: (Boolean) -> Unit,
    onSelectVideo: (SavedVideo) -> Unit,
    onSelectPhoto: (SavedPhoto) -> Unit,
    onImportPhotos: () -> Unit = {},
    onGoToRecord: () -> Unit,
) {
    val selectedVideo = remember(videos, selectedVideoPath) {
        videos.firstOrNull { it.path == selectedVideoPath } ?: videos.firstOrNull()
    }
    val selectedPhoto = remember(photos, selectedPhotoPath) {
        photos.firstOrNull { it.path == selectedPhotoPath } ?: photos.firstOrNull()
    }
    val showPhoto = selectedMediaIsPhoto && selectedPhoto != null
    val mediaItems = remember(videos, photos) { combineSavedMedia(videos, photos) }
    val isInPreview = LocalInspectionMode.current
    val context = LocalContext.current
    val view = LocalView.current
    val lifecycleOwner = LocalLifecycleOwner.current

    var isPlaying by remember { mutableStateOf(false) }
    var isMuted by remember { mutableStateOf(false) }
    var positionMs by remember { mutableLongStateOf(0L) }
    var durationMs by remember { mutableLongStateOf(selectedVideo?.durationMs ?: 0L) }
    var isScrubbing by remember { mutableStateOf(false) }
    var scrubPositionMs by remember { mutableFloatStateOf(0f) }
    var playbackError by remember { mutableStateOf<String?>(null) }

    val exoPlayer = remember(isInPreview, context) {
        if (isInPreview) {
            null
        } else {
            ExoPlayer.Builder(context).build()
        }
    }

    LaunchedEffect(selectedVideo?.path, selectedPhoto?.path, showPhoto) {
        val hasSelection = showPhoto || selectedVideo != null
        if (!hasSelection && isFullscreen) {
            onFullscreenChange(false)
        }
    }

    BackHandler(enabled = isFullscreen) {
        onFullscreenChange(false)
    }

    DisposableEffect(isFullscreen, isInPreview, context, view) {
        val window = if (isInPreview) null else context.findActivity()?.window
        val controller = window?.let { WindowCompat.getInsetsController(it, view) }
        if (isFullscreen && controller != null) {
            controller.systemBarsBehavior =
                WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            controller.hide(WindowInsetsCompat.Type.systemBars())
        }
        onDispose {
            if (isFullscreen && controller != null) {
                controller.show(WindowInsetsCompat.Type.systemBars())
            }
        }
    }

    DisposableEffect(exoPlayer, lifecycleOwner) {
        if (exoPlayer == null) {
            onDispose {}
        } else {
            val listener = object : Player.Listener {
                override fun onIsPlayingChanged(playing: Boolean) {
                    isPlaying = playing
                }

                override fun onPlaybackStateChanged(playbackState: Int) {
                    val reportedDuration = exoPlayer.duration
                    if (reportedDuration > 0L) {
                        durationMs = reportedDuration
                    }
                    if (playbackState == Player.STATE_ENDED) {
                        isPlaying = false
                        positionMs = durationMs
                    }
                }

                override fun onPlayerError(error: PlaybackException) {
                    playbackError = "Unable to play video: ${error.errorCodeName}"
                    isPlaying = false
                }
            }
            val lifecycleObserver = LifecycleEventObserver { _, event ->
                if (event == Lifecycle.Event.ON_PAUSE) {
                    exoPlayer.pause()
                }
            }
            exoPlayer.addListener(listener)
            lifecycleOwner.lifecycle.addObserver(lifecycleObserver)
            onDispose {
                lifecycleOwner.lifecycle.removeObserver(lifecycleObserver)
                exoPlayer.removeListener(listener)
                exoPlayer.release()
            }
        }
    }

    LaunchedEffect(selectedVideo?.path, exoPlayer) {
        playbackError = null
        positionMs = 0L
        durationMs = selectedVideo?.durationMs ?: 0L
        isPlaying = false
        if (exoPlayer != null) {
            if (selectedVideo != null && selectedVideo.file.exists()) {
                exoPlayer.setMediaItem(MediaItem.fromUri(Uri.fromFile(selectedVideo.file)))
                exoPlayer.volume = if (isMuted) 0f else 1f
                exoPlayer.prepare()
                exoPlayer.playWhenReady = false
            } else {
                exoPlayer.stop()
                exoPlayer.clearMediaItems()
            }
        }
    }

    LaunchedEffect(isMuted, exoPlayer) {
        exoPlayer?.volume = if (isMuted) 0f else 1f
    }

    LaunchedEffect(exoPlayer, isPlaying, isScrubbing) {
        if (exoPlayer == null) return@LaunchedEffect
        while (isPlaying && !isScrubbing) {
            positionMs = exoPlayer.currentPosition.coerceAtLeast(0L)
            val reportedDuration = exoPlayer.duration
            if (reportedDuration > 0L) {
                durationMs = reportedDuration
            }
            delay(100.milliseconds)
        }
    }

    val displayDurationMs = durationMs.coerceAtLeast(selectedVideo?.durationMs ?: 0L)
    val sliderMax = displayDurationMs.coerceAtLeast(1L).toFloat()
    val sliderValue = if (isScrubbing) {
        scrubPositionMs.coerceIn(0f, sliderMax)
    } else {
        positionMs.toFloat().coerceIn(0f, sliderMax)
    }

    val onTogglePlayPause: () -> Unit = {
        val player = exoPlayer
        if (player != null) {
            if (player.isPlaying) {
                player.pause()
            } else {
                if (player.playbackState == Player.STATE_ENDED ||
                    (displayDurationMs > 0L && player.currentPosition >= displayDurationMs - 100L)
                ) {
                    player.seekTo(0L)
                    positionMs = 0L
                }
                player.play()
            }
        }
    }

    val onScrubChange: (Float) -> Unit = { value ->
        isScrubbing = true
        scrubPositionMs = value
    }

    val onScrubFinished: () -> Unit = {
        val target = scrubPositionMs.toLong()
        positionMs = target
        exoPlayer?.seekTo(target)
        isScrubbing = false
    }

    if (isFullscreen && showPhoto) {
        FullscreenPhotoOverlay(
            photo = selectedPhoto,
            onExitFullscreen = { onFullscreenChange(false) },
        )
        return
    }

    if (isFullscreen && selectedVideo != null) {
        FullscreenVideoOverlay(
            video = selectedVideo,
            exoPlayer = exoPlayer,
            isPlaying = isPlaying,
            isMuted = isMuted,
            sliderValue = sliderValue,
            sliderMax = sliderMax,
            displayDurationMs = displayDurationMs,
            playbackError = playbackError,
            onTogglePlayPause = onTogglePlayPause,
            onToggleMute = { isMuted = !isMuted },
            onScrubChange = onScrubChange,
            onScrubFinished = onScrubFinished,
            onExitFullscreen = { onFullscreenChange(false) },
        )
        return
    }

    LaunchedEffect(showPhoto, exoPlayer) {
        if (showPhoto) {
            exoPlayer?.pause()
        }
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item(key = "player_card") {
            if (showPhoto) {
                PhotoViewerCard(
                    photo = selectedPhoto,
                    onToggleFullscreen = { onFullscreenChange(!isFullscreen) },
                    onGoToRecord = onGoToRecord,
                )
            } else {
                VideoPlayerCard(
                    video = selectedVideo,
                    exoPlayer = exoPlayer,
                    isPlaying = isPlaying,
                    isMuted = isMuted,
                    isFullscreen = isFullscreen,
                    sliderValue = sliderValue,
                    sliderMax = sliderMax,
                    displayDurationMs = displayDurationMs,
                    playbackError = playbackError,
                    onTogglePlayPause = onTogglePlayPause,
                    onToggleMute = { isMuted = !isMuted },
                    onToggleFullscreen = { onFullscreenChange(!isFullscreen) },
                    onScrubChange = onScrubChange,
                    onScrubFinished = onScrubFinished,
                    onGoToRecord = onGoToRecord,
                )
            }
        }

        item(key = "playback_videos_header") {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 4.dp, start = 4.dp, end = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = "Saved Media (${mediaItems.size})",
                    style = MaterialTheme.typography.titleMedium,
                )
                OutlinedButton(
                    onClick = onImportPhotos,
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                ) {
                    Icon(
                        painter = painterResource(R.drawable.ic_upload),
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                    )
                    Spacer(modifier = Modifier.size(6.dp))
                    Text("Import Photo")
                }
            }
        }

        if (mediaItems.isEmpty()) {
            item(key = "playback_videos_empty") {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                ) {
                    Text(
                        text = "No photos or videos yet. Switch to Capture to take your first shot.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(16.dp),
                    )
                }
            }
        } else {
            items(
                items = mediaItems,
                key = { it.path },
            ) { item ->
                when (item) {
                    is SavedMediaItem.Video -> {
                        val isSelected = !showPhoto && item.path == selectedVideo?.path
                        SavedVideoRow(
                            video = item.value,
                            isSelected = isSelected,
                            isPlayingItem = isSelected && isPlaying,
                            enabled = true,
                            onClick = { onSelectVideo(item.value) },
                        )
                    }

                    is SavedMediaItem.Photo -> {
                        SavedPhotoRow(
                            photo = item.value,
                            isSelected = showPhoto && item.path == selectedPhoto.path,
                            enabled = true,
                            onClick = { onSelectPhoto(item.value) },
                        )
                    }
                }
            }
        }
    }
}

@OptIn(UnstableApi::class)
@Composable
private fun VideoSurfaceView(
    exoPlayer: ExoPlayer?,
    modifier: Modifier = Modifier,
) {
    val isInPreview = LocalInspectionMode.current
    if (isInPreview || exoPlayer == null) {
        Box(
            modifier = modifier,
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                painter = painterResource(R.drawable.ic_play_arrow),
                contentDescription = null,
                tint = Color.White.copy(alpha = 0.85f),
                modifier = Modifier.size(48.dp),
            )
        }
    } else {
        AndroidView(
            factory = { ctx ->
                PlayerView(ctx).apply {
                    layoutParams = ViewGroup.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.MATCH_PARENT,
                    )
                    useController = false
                    resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
                    player = exoPlayer
                }
            },
            update = { playerView ->
                if (playerView.player !== exoPlayer) {
                    playerView.player = exoPlayer
                }
            },
            modifier = modifier,
        )
    }
}

@Composable
private fun FullscreenVideoOverlay(
    video: SavedVideo,
    exoPlayer: ExoPlayer?,
    isPlaying: Boolean,
    isMuted: Boolean,
    sliderValue: Float,
    sliderMax: Float,
    displayDurationMs: Long,
    playbackError: String?,
    onTogglePlayPause: () -> Unit,
    onToggleMute: () -> Unit,
    onScrubChange: (Float) -> Unit,
    onScrubFinished: () -> Unit,
    onExitFullscreen: () -> Unit,
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black),
    ) {
        VideoSurfaceView(
            exoPlayer = exoPlayer,
            modifier = Modifier.fillMaxSize(),
        )

        Box(
            modifier = Modifier
                .fillMaxSize()
                .safeDrawingPadding()
                .padding(16.dp),
        ) {
            // Top bar overlay with clip title and Exit Full Screen button
            Row(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Surface(
                    shape = RoundedCornerShape(100.dp),
                    color = Color.Black.copy(alpha = 0.6f),
                    modifier = Modifier.weight(1f, fill = false),
                ) {
                    Text(
                        text = formatVideoDisplayName(video.name),
                        style = MaterialTheme.typography.labelLarge,
                        color = Color.White,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                    )
                }

                Spacer(modifier = Modifier.size(10.dp))

                Surface(
                    modifier = Modifier
                        .clip(RoundedCornerShape(100.dp))
                        .clickable(onClick = onExitFullscreen)
                        .semantics(mergeDescendants = true) {},
                    shape = RoundedCornerShape(100.dp),
                    color = Color.Black.copy(alpha = 0.7f),
                    border = BorderStroke(1.dp, Color.White.copy(alpha = 0.3f)),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            painter = painterResource(R.drawable.ic_fullscreen_exit),
                            contentDescription = "Exit full screen",
                            tint = Color.White,
                            modifier = Modifier.size(18.dp),
                        )
                        Text(
                            text = "Exit",
                            style = MaterialTheme.typography.labelLarge,
                            color = Color.White,
                            maxLines = 1,
                        )
                    }
                }
            }

            // Bottom playback controls overlay
            Column(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (playbackError != null) {
                    VideoMessageBanner(text = playbackError, isError = true)
                }

                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(16.dp),
                    color = Color.Black.copy(alpha = 0.65f),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 8.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        IconButton(onClick = onTogglePlayPause) {
                            Icon(
                                painter = painterResource(
                                    if (isPlaying) R.drawable.ic_pause else R.drawable.ic_play_arrow,
                                ),
                                contentDescription = if (isPlaying) "Pause" else "Play",
                                tint = Color.White,
                            )
                        }

                        Text(
                            text = formatDurationClock(sliderValue.toLong()),
                            style = MaterialTheme.typography.labelSmall,
                            color = Color.White,
                        )

                        Slider(
                            value = sliderValue,
                            onValueChange = onScrubChange,
                            onValueChangeFinished = onScrubFinished,
                            valueRange = 0f..sliderMax,
                            enabled = displayDurationMs > 0L,
                            colors = SliderDefaults.colors(
                                thumbColor = Color.White,
                                activeTrackColor = Color.White,
                                inactiveTrackColor = Color.White.copy(alpha = 0.35f),
                            ),
                            modifier = Modifier.weight(1f),
                        )

                        Text(
                            text = formatDurationClock(displayDurationMs),
                            style = MaterialTheme.typography.labelSmall,
                            color = Color.White.copy(alpha = 0.85f),
                        )

                        IconButton(onClick = onToggleMute) {
                            Icon(
                                painter = painterResource(
                                    if (isMuted) R.drawable.ic_volume_off else R.drawable.ic_volume_up,
                                ),
                                contentDescription = if (isMuted) "Unmute" else "Mute",
                                tint = Color.White,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun VideoPlayerCard(
    video: SavedVideo?,
    exoPlayer: ExoPlayer?,
    isPlaying: Boolean,
    isMuted: Boolean,
    isFullscreen: Boolean,
    sliderValue: Float,
    sliderMax: Float,
    displayDurationMs: Long,
    playbackError: String?,
    onTogglePlayPause: () -> Unit,
    onToggleMute: () -> Unit,
    onToggleFullscreen: () -> Unit,
    onScrubChange: (Float) -> Unit,
    onScrubFinished: () -> Unit,
    onGoToRecord: () -> Unit,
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
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = video?.let { formatVideoDisplayName(it.name) } ?: "Video Player",
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Spacer(modifier = Modifier.size(8.dp))
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = if (isPlaying) {
                        MaterialTheme.colorScheme.tertiaryContainer
                    } else {
                        MaterialTheme.colorScheme.secondaryContainer
                    },
                ) {
                    Text(
                        text = formatDurationClock(displayDurationMs),
                        style = MaterialTheme.typography.labelLarge,
                        color = if (isPlaying) {
                            MaterialTheme.colorScheme.onTertiaryContainer
                        } else {
                            MaterialTheme.colorScheme.onSecondaryContainer
                        },
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                    )
                }
            }

            val videoAspectRatio = remember(video?.width, video?.height) {
                if (video != null && video.width > 0 && video.height > 0) {
                    computeDisplayAspectRatio(video.width, video.height)
                } else {
                    DEFAULT_PORTRAIT_VIDEO_ASPECT_RATIO
                }
            }

            VideoFrameBox(aspectRatio = videoAspectRatio) {
                if (video == null) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Icon(
                            painter = painterResource(R.drawable.ic_play_arrow),
                            contentDescription = null,
                            tint = Color.White.copy(alpha = 0.7f),
                            modifier = Modifier.size(40.dp),
                        )
                        Text(
                            text = "No video selected yet.",
                            style = MaterialTheme.typography.bodySmall,
                            color = Color.White.copy(alpha = 0.8f),
                            textAlign = TextAlign.Center,
                        )
                        OutlinedButton(onClick = onGoToRecord) {
                            Text("Go to Record", color = Color.White)
                        }
                    }
                } else {
                    VideoSurfaceView(
                        exoPlayer = exoPlayer,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
            }

            // Scrub bar
            Column(modifier = Modifier.fillMaxWidth()) {
                Slider(
                    value = sliderValue,
                    onValueChange = onScrubChange,
                    onValueChangeFinished = onScrubFinished,
                    valueRange = 0f..sliderMax,
                    enabled = video != null && displayDurationMs > 0L,
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = formatDurationClock(sliderValue.toLong()),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        text = formatDurationClock(displayDurationMs),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            // Controls: primary Play/Pause button, then matching Sound & Full screen toggles.
            Button(
                onClick = onTogglePlayPause,
                enabled = video != null,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp),
            ) {
                Icon(
                    painter = painterResource(
                        if (isPlaying) R.drawable.ic_pause else R.drawable.ic_play_arrow,
                    ),
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(modifier = Modifier.size(8.dp))
                Text(
                    text = if (isPlaying) "Pause" else "Play",
                    style = MaterialTheme.typography.labelLarge,
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                OutlinedButton(
                    onClick = onToggleMute,
                    enabled = video != null,
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                ) {
                    Icon(
                        painter = painterResource(
                            if (isMuted) R.drawable.ic_volume_off else R.drawable.ic_volume_up,
                        ),
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(modifier = Modifier.size(6.dp))
                    Text(
                        text = if (isMuted) "Muted" else "Sound",
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }

                OutlinedButton(
                    onClick = onToggleFullscreen,
                    enabled = video != null,
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                ) {
                    Icon(
                        painter = painterResource(
                            if (isFullscreen) R.drawable.ic_fullscreen_exit else R.drawable.ic_fullscreen,
                        ),
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(modifier = Modifier.size(6.dp))
                    Text(
                        text = if (isFullscreen) "Exit" else "Full screen",
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            if (playbackError != null) {
                VideoMessageBanner(text = playbackError, isError = true)
            } else if (video != null) {
                val res = formatResolution(video.width, video.height)
                val sizeText = formatVideoFileSize(video.sizeBytes)
                val metaParts = buildList {
                    if (res.isNotEmpty()) add(res)
                    add(sizeText)
                    add("${VideoRecorder.VIDEOS_DIR_NAME}/${video.name}")
                }
                Text(
                    text = metaParts.joinToString(" • "),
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
private fun VideoFrameBox(
    aspectRatio: Float,
    modifier: Modifier = Modifier,
    content: @Composable BoxScope.() -> Unit,
) {
    val safeRatio = aspectRatio.coerceIn(0.4f, 2.5f)
    BoxWithConstraints(
        modifier = modifier.fillMaxWidth(),
        contentAlignment = Alignment.Center,
    ) {
        val maxFrameHeight = 340.dp
        val fittedWidth = (maxFrameHeight * safeRatio).coerceAtMost(maxWidth)
        val fittedHeight = fittedWidth / safeRatio
        Box(
            modifier = Modifier
                .size(width = fittedWidth, height = fittedHeight)
                .clip(RoundedCornerShape(12.dp))
                .background(Color.Black),
            contentAlignment = Alignment.Center,
            content = content,
        )
    }
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

@Composable
private fun VideoMessageBanner(
    text: String,
    isError: Boolean,
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(10.dp),
        color = if (isError) {
            MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.7f)
        } else {
            MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.7f)
        },
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.bodySmall,
            color = if (isError) {
                MaterialTheme.colorScheme.onErrorContainer
            } else {
                MaterialTheme.colorScheme.onSecondaryContainer
            },
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
        )
    }
}

@Composable
private fun SavedVideoRow(
    video: SavedVideo,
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
                    text = formatVideoDisplayName(video.name),
                    style = MaterialTheme.typography.bodyMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                val metaParts = buildList {
                    add(formatDurationClock(video.durationMs))
                    val res = formatResolution(video.width, video.height)
                    if (res.isNotEmpty()) add(res)
                    add(formatVideoFileSize(video.sizeBytes))
                }
                Text(
                    text = metaParts.joinToString(" • "),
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

@Composable
private fun PhotoViewerCard(
    photo: SavedPhoto,
    onToggleFullscreen: () -> Unit,
    onGoToRecord: () -> Unit,
) {
    val isInPreview = LocalInspectionMode.current
    var bitmap by remember(photo.path) { mutableStateOf<Bitmap?>(null) }

    LaunchedEffect(photo.path, isInPreview) {
        if (!isInPreview && photo.file.exists()) {
            bitmap = withContext(Dispatchers.IO) { decodePhotoBitmap(photo.file) }
        }
    }

    val photoAspectRatio = remember(photo.width, photo.height) {
        if (photo.width > 0 && photo.height > 0) {
            computeDisplayAspectRatio(photo.width, photo.height)
        } else {
            DEFAULT_PORTRAIT_VIDEO_ASPECT_RATIO
        }
    }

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
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = formatPhotoDisplayName(photo.name),
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Spacer(modifier = Modifier.size(8.dp))
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = MaterialTheme.colorScheme.secondaryContainer,
                ) {
                    Text(
                        text = "Photo",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                    )
                }
            }

            VideoFrameBox(aspectRatio = photoAspectRatio) {
                val loaded = bitmap
                if (loaded != null) {
                    Image(
                        bitmap = loaded.asImageBitmap(),
                        contentDescription = formatPhotoDisplayName(photo.name),
                        contentScale = ContentScale.Fit,
                        modifier = Modifier.fillMaxSize(),
                    )
                } else {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Icon(
                            painter = painterResource(R.drawable.ic_photo_camera),
                            contentDescription = null,
                            tint = Color.White.copy(alpha = 0.7f),
                            modifier = Modifier.size(40.dp),
                        )
                        Text(
                            text = if (isInPreview) "Photo preview" else "Loading photo...",
                            style = MaterialTheme.typography.bodySmall,
                            color = Color.White.copy(alpha = 0.8f),
                        )
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Button(
                    onClick = onToggleFullscreen,
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp),
                ) {
                    Icon(
                        painter = painterResource(R.drawable.ic_fullscreen),
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(modifier = Modifier.size(6.dp))
                    Text("Full screen")
                }

                OutlinedButton(
                    onClick = onGoToRecord,
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp),
                ) {
                    Icon(
                        painter = painterResource(R.drawable.ic_photo_camera),
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(modifier = Modifier.size(6.dp))
                    Text("Capture")
                }
            }
        }
    }
}

@Composable
private fun FullscreenPhotoOverlay(
    photo: SavedPhoto,
    onExitFullscreen: () -> Unit,
) {
    val isInPreview = LocalInspectionMode.current
    var bitmap by remember(photo.path) { mutableStateOf<Bitmap?>(null) }

    LaunchedEffect(photo.path, isInPreview) {
        if (!isInPreview && photo.file.exists()) {
            bitmap = withContext(Dispatchers.IO) { decodePhotoBitmap(photo.file) }
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black),
    ) {
        val loaded = bitmap
        if (loaded != null) {
            Image(
                bitmap = loaded.asImageBitmap(),
                contentDescription = formatPhotoDisplayName(photo.name),
                contentScale = ContentScale.Fit,
                modifier = Modifier.fillMaxSize(),
            )
        }

        Box(
            modifier = Modifier
                .fillMaxSize()
                .safeDrawingPadding()
                .padding(12.dp),
        ) {
            Surface(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .clip(RoundedCornerShape(100.dp))
                    .clickable(onClick = onExitFullscreen),
                shape = RoundedCornerShape(100.dp),
                color = Color.Black.copy(alpha = 0.6f),
                border = BorderStroke(1.dp, Color.White.copy(alpha = 0.3f)),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        painter = painterResource(R.drawable.ic_fullscreen_exit),
                        contentDescription = "Exit full screen",
                        tint = Color.White,
                        modifier = Modifier.size(18.dp),
                    )
                    Text(
                        text = "Exit",
                        style = MaterialTheme.typography.labelLarge,
                        color = Color.White,
                        maxLines = 1,
                    )
                }
            }
        }
    }
}

@Composable
private fun SavedPhotoRow(
    photo: SavedPhoto,
    isSelected: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    val containerColor = if (isSelected) {
        MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)
    } else {
        MaterialTheme.colorScheme.surface
    }
    val borderColor = if (isSelected) {
        MaterialTheme.colorScheme.primary
    } else {
        MaterialTheme.colorScheme.outlineVariant
    }
    val indicatorColor = if (isSelected) {
        MaterialTheme.colorScheme.primary
    } else {
        MaterialTheme.colorScheme.outline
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
            Icon(
                painter = painterResource(R.drawable.ic_photo_camera),
                contentDescription = null,
                tint = indicatorColor,
                modifier = Modifier.size(18.dp),
            )

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = formatPhotoDisplayName(photo.name),
                    style = MaterialTheme.typography.bodyMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                val metaParts = buildList {
                    add("Photo")
                    val res = formatResolution(photo.width, photo.height)
                    if (res.isNotEmpty()) add(res)
                    add(formatVideoFileSize(photo.sizeBytes))
                }
                Text(
                    text = metaParts.joinToString(" • "),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            if (isSelected) {
                Text(
                    text = "Selected",
                    style = MaterialTheme.typography.labelSmall,
                    color = indicatorColor,
                )
            }
        }
    }
}

private fun formatVideoFileSize(bytes: Long): String = when {
    bytes >= 1024L * 1024L -> String.format(Locale.US, "%.1f MB", bytes / (1024f * 1024f))
    else -> String.format(Locale.US, "%.0f KB", (bytes / 1024f).coerceAtLeast(1f))
}

@Preview(showBackground = true)
@Composable
private fun VideoRecordPreview() {
    Test1Theme {
        VideoScreen(
            selectedTab = VideoTab.RECORD,
            onSelectTab = {},
            hasCameraPermission = true,
            hasMicPermission = true,
            permissionDenied = false,
            isCameraReady = true,
            isStarting = false,
            isRecording = false,
            recordingDurationMs = 0L,
            useFrontCamera = false,
            canSwitchCamera = true,
            includeAudio = true,
            lastSavedFilePath = "videos/video_20261219_213000_000.mp4",
            videoError = null,
            videos = listOf(
                SavedVideo(
                    file = File("video_20261219_213000_000.mp4"),
                    durationMs = 12_400L,
                    sizeBytes = 4_200_000L,
                    width = 1280,
                    height = 720,
                ),
            ),
            selectedVideoPath = "video_20261219_213000_000.mp4",
            onBindCamera = { _, _ -> },
            onUnbindCamera = {},
            onRequestPermissions = {},
            onToggleCamera = {},
            onToggleIncludeAudio = {},
            onRecordStart = {},
            onRecordStop = {},
            onSelectVideo = {},
        )
    }
}

@Preview(showBackground = true)
@Composable
private fun VideoPlaybackPreview() {
    Test1Theme {
        VideoScreen(
            selectedTab = VideoTab.PLAYBACK,
            onSelectTab = {},
            hasCameraPermission = true,
            hasMicPermission = true,
            permissionDenied = false,
            isCameraReady = true,
            isStarting = false,
            isRecording = false,
            recordingDurationMs = 0L,
            useFrontCamera = false,
            canSwitchCamera = true,
            includeAudio = true,
            lastSavedFilePath = null,
            videoError = null,
            videos = listOf(
                SavedVideo(
                    file = File("video_20261219_213000_000.mp4"),
                    durationMs = 12_400L,
                    sizeBytes = 4_200_000L,
                    width = 1280,
                    height = 720,
                ),
            ),
            selectedVideoPath = "video_20261219_213000_000.mp4",
            onBindCamera = { _, _ -> },
            onUnbindCamera = {},
            onRequestPermissions = {},
            onToggleCamera = {},
            onToggleIncludeAudio = {},
            onRecordStart = {},
            onRecordStop = {},
            onSelectVideo = {},
        )
    }
}

@Preview(showBackground = true)
@Composable
private fun VideoFullscreenPreview() {
    Test1Theme {
        FullscreenVideoOverlay(
            video = SavedVideo(
                file = File("video_20261219_213000_000.mp4"),
                durationMs = 12_400L,
                sizeBytes = 4_200_000L,
                width = 1280,
                height = 720,
            ),
            exoPlayer = null,
            isPlaying = true,
            isMuted = false,
            sliderValue = 4_200f,
            sliderMax = 12_400f,
            displayDurationMs = 12_400L,
            playbackError = null,
            onTogglePlayPause = {},
            onToggleMute = {},
            onScrubChange = {},
            onScrubFinished = {},
            onExitFullscreen = {},
        )
    }
}
