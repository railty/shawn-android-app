package com.railty.shawnandroidapp

import android.content.Intent
import android.graphics.Bitmap
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.view.PreviewView
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.railty.shawnandroidapp.ui.theme.Test1Theme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.Locale
import kotlin.math.roundToInt

@Composable
fun FaceScreen(
    controller: FaceChangerController?,
    hasCameraPermission: Boolean,
    permissionDenied: Boolean,
    onRequestCameraPermission: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val isPreview = LocalInspectionMode.current
    var selectedTab by rememberSaveable { mutableStateOf(FaceTab.FILM) }

    if (isPreview || controller == null) {
        FaceScreenPlaceholder(
            selectedTab = selectedTab,
            onSelectTab = { selectedTab = it },
            modifier = modifier,
        )
        return
    }

    val context = LocalContext.current
    val modelReady by controller.modelReady.collectAsState()
    val isInitializingModel by controller.isInitializingModel.collectAsState()
    val modelProgress by controller.modelProgress.collectAsState()
    val modelMessage by controller.modelMessage.collectAsState()

    val primaryClip by controller.primaryClip.collectAsState()
    val secondaryClip by controller.secondaryClip.collectAsState()
    val selectedExpr by controller.selectedExpression.collectAsState()
    val sliderValues by controller.sliderValues.collectAsState()
    val currentPrimaryIdx by controller.currentPrimaryIndex.collectAsState()
    val currentSecondaryIdx by controller.currentSecondaryIndex.collectAsState()
    val transitionMode by controller.transitionMode.collectAsState()

    val isFilming by controller.isFilming.collectAsState()
    val filmElapsedMs by controller.filmElapsedMs.collectAsState()
    val currentFilmPrompt by controller.currentFilmPrompt.collectAsState()
    val filmedFrameCount by controller.filmedFrameCount.collectAsState()

    val isImporting by controller.isImporting.collectAsState()
    val importProgress by controller.importProgress.collectAsState()
    val importMessage by controller.importMessage.collectAsState()

    val isActing by controller.isActing.collectAsState()
    val actCalmCountdownSec by controller.actCalmCountdownSec.collectAsState()
    val actCalibrated by controller.actCalibrated.collectAsState()
    val liveExpressions by controller.liveExpressions.collectAsState()
    val useFrontCamera by controller.useFrontCamera.collectAsState()

    val isRecordingSession by controller.isRecordingSession.collectAsState()
    val recordedStepCount by controller.recordedStepCount.collectAsState()
    val isLoopPlaying by controller.isLoopPlaying.collectAsState()
    val loopPrimaryPath by controller.loopPrimaryPath.collectAsState()
    val loopSecondaryPath by controller.loopSecondaryPath.collectAsState()
    val isExporting by controller.isExporting.collectAsState()
    val exportProgress by controller.exportProgress.collectAsState()
    val isSavingFilmVideo by controller.isSavingFilmVideo.collectAsState()
    val filmSaveProgress by controller.filmSaveProgress.collectAsState()
    val exportedPrimary by controller.exportedPrimary.collectAsState()
    val exportedSecondary by controller.exportedSecondary.collectAsState()
    val statusMessage by controller.statusMessage.collectAsState()
    val errorMessage by controller.errorMessage.collectAsState()

    var inspectedFrame by remember { mutableStateOf<FaceFrameRecord?>(null) }

    val primaryPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri != null) {
            controller.importPrimaryVideo(uri)
        }
    }

    val secondaryPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri != null) {
            controller.importSecondaryVideo(uri)
        }
    }

    LaunchedEffect(Unit) {
        controller.ensureModelReady()
    }

    LaunchedEffect(selectedTab) {
        if (selectedTab != FaceTab.FILM && isFilming) {
            controller.stopAndFinishFilming()
        }
        if (selectedTab != FaceTab.ACT && isActing) {
            controller.stopActing()
        }
    }

    val displayedPrimaryPath = loopPrimaryPath ?: primaryClip?.frameAt(currentPrimaryIdx)?.imagePath
    val displayedSecondaryPath = loopSecondaryPath ?: secondaryClip?.frameAt(currentSecondaryIdx)?.imagePath

    Column(modifier = modifier.fillMaxSize()) {
        PrimaryTabRow(selectedTabIndex = selectedTab.ordinal) {
            FaceTab.entries.forEach { tab ->
                Tab(
                    selected = selectedTab == tab,
                    onClick = { selectedTab = tab },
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

        // Model / import / export progress banners
        if (isInitializingModel) {
            ProgressBanner(
                text = modelMessage ?: "Loading MediaPipe Face Landmarker…",
                progress = modelProgress,
            )
        } else if (isImporting) {
            ProgressBanner(
                text = importMessage ?: "Sorting video frames…",
                progress = importProgress,
            )
        } else if (isExporting) {
            ProgressBanner(
                text = "Exporting video… ${(exportProgress * 100).roundToInt()}%",
                progress = exportProgress,
            )
        } else if (isSavingFilmVideo) {
            ProgressBanner(
                text = "Saving 20s video & syncing… ${(filmSaveProgress * 100).roundToInt()}%",
                progress = filmSaveProgress,
            )
        }

        if (errorMessage != null) {
            MessageBanner(
                text = errorMessage!!,
                isError = true,
                actionLabel = if (!modelReady && !isInitializingModel) "Retry" else "Dismiss",
                onAction = {
                    if (!modelReady && !isInitializingModel) {
                        controller.ensureModelReady()
                    } else {
                        controller.clearError()
                    }
                },
            )
        } else if (statusMessage != null) {
            MessageBanner(
                text = statusMessage!!,
                isError = false,
                actionLabel = "OK",
                onAction = { controller.clearStatus() },
            )
        }

        // Main tab content
        Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
            when (selectedTab) {
                FaceTab.FILM -> FilmTabContent(
                    controller = controller,
                    hasCameraPermission = hasCameraPermission,
                    permissionDenied = permissionDenied,
                    useFrontCamera = useFrontCamera,
                    modelReady = modelReady,
                    isFilming = isFilming,
                    filmElapsedMs = filmElapsedMs,
                    currentFilmPrompt = currentFilmPrompt,
                    filmedFrameCount = filmedFrameCount,
                    primaryClip = primaryClip,
                    secondaryClip = secondaryClip,
                    isBusy = isImporting || isInitializingModel,
                    onRequestCameraPermission = onRequestCameraPermission,
                    onImportPrimary = { primaryPicker.launch(arrayOf("video/*")) },
                    onImportSecondary = { secondaryPicker.launch(arrayOf("video/*")) },
                    onClearSecondary = { controller.clearSecondaryClip() },
                    onOpenWall = { selectedTab = FaceTab.WALL },
                    onOpenDrag = { selectedTab = FaceTab.DRAG },
                )

                FaceTab.WALL -> WallTabContent(
                    store = controller.store,
                    primaryClip = primaryClip,
                    selectedExpr = selectedExpr,
                    onSelectExpr = { controller.selectExpression(it) },
                    onFrameClick = { inspectedFrame = it },
                )

                FaceTab.DRAG -> DragTabContent(
                    store = controller.store,
                    primaryClip = primaryClip,
                    secondaryClip = secondaryClip,
                    primaryPath = displayedPrimaryPath,
                    secondaryPath = displayedSecondaryPath,
                    transitionMode = if (isLoopPlaying) "loop" else transitionMode,
                    sliderValues = sliderValues,
                    selectedExpr = selectedExpr,
                    onSliderChange = { expr, value -> controller.onSliderDrag(expr, value) },
                    onResetCalm = { controller.resetSlidersToCalm() },
                    onPickSecondary = { secondaryPicker.launch(arrayOf("video/*")) },
                    onClearSecondary = { controller.clearSecondaryClip() },
                )

                FaceTab.ACT -> ActTabContent(
                    controller = controller,
                    hasCameraPermission = hasCameraPermission,
                    permissionDenied = permissionDenied,
                    useFrontCamera = useFrontCamera,
                    primaryClip = primaryClip,
                    secondaryClip = secondaryClip,
                    primaryPath = displayedPrimaryPath,
                    secondaryPath = displayedSecondaryPath,
                    isActing = isActing,
                    countdownSec = actCalmCountdownSec,
                    isCalibrated = actCalibrated,
                    liveExpressions = liveExpressions,
                    onRequestCameraPermission = onRequestCameraPermission,
                    onToggleAct = {
                        if (isActing) {
                            controller.stopActing()
                        } else {
                            controller.startActing()
                        }
                    },
                    onPickSecondary = { secondaryPicker.launch(arrayOf("video/*")) },
                )
            }
        }

        // Persistent session controls: Record, Play in a loop, Download (one video per face)
        SessionActionBar(
            hasPrimaryClip = primaryClip != null,
            hasSecondaryClip = secondaryClip != null,
            isRecording = isRecordingSession,
            recordedCount = recordedStepCount,
            isLoopPlaying = isLoopPlaying,
            isExporting = isExporting,
            exportedPrimary = exportedPrimary,
            exportedSecondary = exportedSecondary,
            onToggleRecord = { controller.toggleRecordSession() },
            onToggleLoop = { controller.toggleLoopPlayback() },
            onDownload = { controller.downloadVideos() },
            onShare = { exported ->
                val uri = exported.galleryUri ?: return@SessionActionBar
                val intent = Intent(Intent.ACTION_SEND).apply {
                    type = exported.mimeType
                    putExtra(Intent.EXTRA_STREAM, uri)
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
                context.startActivity(Intent.createChooser(intent, "Share ${exported.displayName}"))
            },
        )
    }

    inspectedFrame?.let { frame ->
        FramePreviewDialog(
            store = controller.store,
            frame = frame,
            onDismiss = { inspectedFrame = null },
        )
    }
}

@Composable
private fun FilmTabContent(
    controller: FaceChangerController,
    hasCameraPermission: Boolean,
    permissionDenied: Boolean,
    useFrontCamera: Boolean,
    modelReady: Boolean,
    isFilming: Boolean,
    filmElapsedMs: Long,
    currentFilmPrompt: String,
    filmedFrameCount: Int,
    primaryClip: FaceClipData?,
    secondaryClip: FaceClipData?,
    isBusy: Boolean,
    onRequestCameraPermission: () -> Unit,
    onImportPrimary: () -> Unit,
    onImportSecondary: () -> Unit,
    onClearSecondary: () -> Unit,
    onOpenWall: () -> Unit,
    onOpenDrag: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        // Camera viewfinder with big prompt overlay
        Surface(
            shape = RoundedCornerShape(16.dp),
            tonalElevation = 2.dp,
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(3f / 4f),
        ) {
            if (!hasCameraPermission) {
                PermissionCard(
                    permissionDenied = permissionDenied,
                    onRequest = onRequestCameraPermission,
                )
            } else {
                Box(modifier = Modifier.fillMaxSize()) {
                    FaceCameraPreview(
                        controller = controller,
                        useFrontCamera = useFrontCamera,
                        modifier = Modifier.fillMaxSize(),
                    )

                    // Switch camera button
                    IconButton(
                        onClick = { controller.toggleCameraLens() },
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(8.dp)
                            .background(Color.Black.copy(alpha = 0.45f), CircleShape),
                    ) {
                        Icon(
                            painter = painterResource(R.drawable.ic_cameraswitch),
                            contentDescription = "Switch camera",
                            tint = Color.White,
                        )
                    }

                    // Live frame counter badge
                    if (isFilming) {
                        Surface(
                            color = Color.Black.copy(alpha = 0.6f),
                            shape = RoundedCornerShape(999.dp),
                            modifier = Modifier
                                .align(Alignment.TopStart)
                                .padding(12.dp),
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(8.dp)
                                        .background(Color(0xFFFF4D4D), CircleShape),
                                )
                                Text(
                                    text = String.format(
                                        Locale.US,
                                        "%.1fs / 20s • %d frames",
                                        filmElapsedMs / 1000f,
                                        filmedFrameCount,
                                    ),
                                    color = Color.White,
                                    style = MaterialTheme.typography.labelMedium,
                                )
                            }
                        }
                    }

                    // Big guided prompt overlay
                    Column(
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .fillMaxWidth()
                            .background(Color.Black.copy(alpha = if (isFilming) 0.65f else 0.45f))
                            .padding(horizontal = 16.dp, vertical = 14.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Text(
                            text = if (isFilming) currentFilmPrompt else "Ready to film 20s",
                            color = Color.White,
                            style = if (isFilming) {
                                MaterialTheme.typography.headlineMedium
                            } else {
                                MaterialTheme.typography.titleMedium
                            },
                            fontWeight = FontWeight.Bold,
                            textAlign = TextAlign.Center,
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                        if (isFilming) {
                            LinearProgressIndicator(
                                progress = {
                                    (filmElapsedMs.toFloat() / FilmSchedule.TOTAL_DURATION_MS)
                                        .coerceIn(0f, 1f)
                                },
                                modifier = Modifier.fillMaxWidth(),
                            )
                        } else {
                            Text(
                                text = "Prompts: calm → smile → mouth open → \"oo\" → brows up → blink → left → right → calm",
                                color = Color.White.copy(alpha = 0.85f),
                                style = MaterialTheme.typography.bodySmall,
                                textAlign = TextAlign.Center,
                            )
                        }
                    }
                }
            }
        }

        // Primary actions: Film 20s or Import Clip
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Button(
                onClick = {
                    if (isFilming) {
                        controller.stopAndFinishFilming()
                    } else if (!hasCameraPermission) {
                        onRequestCameraPermission()
                    } else {
                        controller.startFilming()
                    }
                },
                enabled = !isBusy && (isFilming || modelReady || !hasCameraPermission),
                colors = if (isFilming) {
                    ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)
                } else {
                    ButtonDefaults.buttonColors()
                },
                modifier = Modifier
                    .weight(1f)
                    .semantics(mergeDescendants = true) {},
            ) {
                Icon(
                    painter = painterResource(if (isFilming) R.drawable.ic_stop else R.drawable.ic_videocam),
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(if (isFilming) "Stop & Sort" else "Film 20s")
            }

            OutlinedButton(
                onClick = onImportPrimary,
                enabled = !isBusy && !isFilming,
                modifier = Modifier
                    .weight(1f)
                    .semantics(mergeDescendants = true) {},
            ) {
                Icon(
                    painter = painterResource(R.drawable.ic_upload),
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text("Import Clip")
            }
        }

        // Clip summary card
        if (primaryClip != null) {
            val missing = FaceExpression.entries.filterNot { primaryClip.calibration.isAvailable(it) }
            Surface(
                shape = RoundedCornerShape(12.dp),
                tonalElevation = 1.dp,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier.padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        text = "${primaryClip.label} • ${primaryClip.frames.size} frames",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        text = if (missing.isEmpty()) {
                            "All 6 expressions unlocked (0 = calm, 100 = strongest)."
                        } else {
                            "Missing: ${missing.joinToString { it.label }}. Those sliders are greyed out."
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilledTonalButton(onClick = onOpenWall) {
                            Text("Frame Wall")
                        }
                        FilledTonalButton(onClick = onOpenDrag) {
                            Text("Drag Sliders")
                        }
                    }
                }
            }
        }

        // Second face section
        Surface(
            shape = RoundedCornerShape(12.dp),
            tonalElevation = 1.dp,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Second Face",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        text = secondaryClip?.let {
                            "${it.frames.size} frames ready — mirrors Face 1 live"
                        } ?: "Optional: pick an AI character or consenting person's clip",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Row {
                    if (secondaryClip != null) {
                        IconButton(onClick = onClearSecondary) {
                            Icon(
                                painter = painterResource(R.drawable.ic_close),
                                contentDescription = "Remove second face",
                            )
                        }
                    }
                    OutlinedButton(
                        onClick = onImportSecondary,
                        enabled = !isBusy && !isFilming,
                    ) {
                        Text(if (secondaryClip == null) "Add" else "Replace")
                    }
                }
            }
        }
    }
}

@Composable
private fun WallTabContent(
    store: FaceClipStore?,
    primaryClip: FaceClipData?,
    selectedExpr: FaceExpression,
    onSelectExpr: (FaceExpression) -> Unit,
    onFrameClick: (FaceFrameRecord) -> Unit,
) {
    if (primaryClip == null) {
        EmptyClipNotice(
            title = "No frames yet",
            body = "Film 20 seconds or import a clip in the Film tab to browse every real frame sorted calm to strongest.",
        )
        return
    }

    val sortedFrames = remember(primaryClip, selectedExpr) {
        primaryClip.sortedFramesFor(selectedExpr)
    }
    val available = primaryClip.calibration.isAvailable(selectedExpr)

    Column(modifier = Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 12.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            FaceExpression.entries.forEach { expr ->
                val isAvail = primaryClip.calibration.isAvailable(expr)
                FilterChip(
                    selected = selectedExpr == expr,
                    onClick = { onSelectExpr(expr) },
                    label = {
                        Text(if (isAvail) expr.label else "${expr.label} (—)")
                    },
                )
            }
        }

        if (!available) {
            Text(
                text = primaryClip.calibration.hintFor(selectedExpr) ?: selectedExpr.filmHint,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
            )
        } else {
            Text(
                text = "Sorted calm first → strongest last (${sortedFrames.size} real photos). Tap any photo to enlarge.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
            )
        }

        LazyVerticalGrid(
            columns = GridCells.Adaptive(minSize = 86.dp),
            contentPadding = PaddingValues(12.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
            modifier = Modifier.weight(1f),
        ) {
            items(sortedFrames, key = { it.index }) { frame ->
                val score = frame.scaled.valueFor(selectedExpr).roundToInt()
                Box(
                    modifier = Modifier
                        .aspectRatio(0.85f)
                        .clip(RoundedCornerShape(8.dp))
                        .background(MaterialTheme.colorScheme.surfaceVariant)
                        .clickable { onFrameClick(frame) },
                ) {
                    FrameBitmapImage(
                        store = store,
                        path = frame.imagePath,
                        thumbnail = true,
                        contentDescription = "Frame ${frame.index}",
                        modifier = Modifier.fillMaxSize(),
                    )
                    Surface(
                        color = Color.Black.copy(alpha = 0.62f),
                        shape = RoundedCornerShape(4.dp),
                        modifier = Modifier
                            .align(Alignment.BottomEnd)
                            .padding(4.dp),
                    ) {
                        Text(
                            text = if (selectedExpr.isSigned && score > 0) "+$score" else "$score",
                            color = Color.White,
                            style = MaterialTheme.typography.labelSmall,
                            modifier = Modifier.padding(horizontal = 4.dp, vertical = 1.dp),
                        )
                    }
                    if (frame.index == primaryClip.calibration.calmFrameIndex) {
                        Surface(
                            color = MaterialTheme.colorScheme.primary.copy(alpha = 0.85f),
                            shape = RoundedCornerShape(4.dp),
                            modifier = Modifier
                                .align(Alignment.TopStart)
                                .padding(4.dp),
                        ) {
                            Text(
                                text = "calm",
                                color = MaterialTheme.colorScheme.onPrimary,
                                style = MaterialTheme.typography.labelSmall,
                                modifier = Modifier.padding(horizontal = 4.dp, vertical = 1.dp),
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun DragTabContent(
    store: FaceClipStore?,
    primaryClip: FaceClipData?,
    secondaryClip: FaceClipData?,
    primaryPath: String?,
    secondaryPath: String?,
    transitionMode: String,
    sliderValues: ScaledExpressionVector,
    selectedExpr: FaceExpression,
    onSliderChange: (FaceExpression, Float) -> Unit,
    onResetCalm: () -> Unit,
    onPickSecondary: () -> Unit,
    onClearSecondary: () -> Unit,
) {
    if (primaryClip == null) {
        EmptyClipNotice(
            title = "Film or import a clip first",
            body = "Once sorted, drag any of the 6 sliders to walk or cut between real photos from your clip.",
        )
        return
    }

    Column(
        modifier = Modifier.fillMaxSize(),
    ) {
        // Pinned face display stage — stays visible while scrolling controls below.
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (secondaryClip != null) {
                    FaceStageCard(
                        store = store,
                        title = "Face 1",
                        badge = transitionMode,
                        imagePath = primaryPath,
                        modifier = Modifier
                            .weight(1f)
                            .height(210.dp),
                        enforceAspectRatio = false,
                    )
                    FaceStageCard(
                        store = store,
                        title = "Face 2",
                        badge = "copy",
                        imagePath = secondaryPath,
                        modifier = Modifier
                            .weight(1f)
                            .height(210.dp),
                        enforceAspectRatio = false,
                        onClear = onClearSecondary,
                    )
                } else {
                    FaceStageCard(
                        store = store,
                        title = "Face 1",
                        badge = transitionMode,
                        imagePath = primaryPath,
                        modifier = Modifier
                            .height(225.dp)
                            .aspectRatio(0.85f),
                        enforceAspectRatio = false,
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "Real frames only",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    if (secondaryClip == null) {
                        TextButton(
                            onClick = onPickSecondary,
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                            modifier = Modifier.height(32.dp),
                        ) {
                            Text("+ 2nd Face", style = MaterialTheme.typography.labelLarge)
                        }
                    }
                    TextButton(
                        onClick = onResetCalm,
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                        modifier = Modifier.height(32.dp),
                    ) {
                        Text("Calm", style = MaterialTheme.typography.labelLarge)
                    }
                }
            }
        }

        // Scrollable bottom controls arranged in a compact 2-column grid.
        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 12.dp, vertical = 4.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            FaceExpression.entries.chunked(2).forEach { pair ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    pair.forEach { expr ->
                        CompactExpressionSliderCard(
                            expr = expr,
                            available = primaryClip.calibration.isAvailable(expr),
                            hint = primaryClip.calibration.hintFor(expr),
                            value = sliderValues.valueFor(expr),
                            isActive = selectedExpr == expr && primaryClip.calibration.isAvailable(expr),
                            onValueChange = { onSliderChange(expr, it) },
                            modifier = Modifier.weight(1f),
                        )
                    }
                    if (pair.size == 1) {
                        Spacer(modifier = Modifier.weight(1f))
                    }
                }
            }
            Spacer(modifier = Modifier.height(4.dp))
        }
    }
}

@Composable
private fun CompactExpressionSliderCard(
    expr: FaceExpression,
    available: Boolean,
    hint: String?,
    value: Float,
    isActive: Boolean,
    onValueChange: (Float) -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        shape = RoundedCornerShape(10.dp),
        tonalElevation = if (isActive) 2.dp else 0.dp,
        border = BorderStroke(
            width = 1.dp,
            color = if (isActive) {
                MaterialTheme.colorScheme.primary
            } else {
                MaterialTheme.colorScheme.outlineVariant
            },
        ),
        modifier = modifier.alpha(if (available) 1f else 0.55f),
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = expr.label,
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = if (isActive) FontWeight.Bold else FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = if (!available) {
                        "—"
                    } else if (expr.isSigned) {
                        val v = value.roundToInt()
                        if (v > 0) "R$v" else if (v < 0) "L${-v}" else "0"
                    } else {
                        "${value.roundToInt()}"
                    },
                    style = MaterialTheme.typography.labelMedium,
                    color = if (available) {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    } else {
                        MaterialTheme.colorScheme.error
                    },
                )
            }

            Slider(
                value = value,
                onValueChange = onValueChange,
                enabled = available,
                valueRange = if (expr.isSigned) -100f..100f else 0f..100f,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(30.dp),
            )

            if (!available && hint != null) {
                Text(
                    text = hint,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun ActTabContent(
    controller: FaceChangerController,
    hasCameraPermission: Boolean,
    permissionDenied: Boolean,
    useFrontCamera: Boolean,
    primaryClip: FaceClipData?,
    secondaryClip: FaceClipData?,
    primaryPath: String?,
    secondaryPath: String?,
    isActing: Boolean,
    countdownSec: Int,
    isCalibrated: Boolean,
    liveExpressions: ScaledExpressionVector,
    onRequestCameraPermission: () -> Unit,
    onToggleAct: () -> Unit,
    onPickSecondary: () -> Unit,
) {
    if (primaryClip == null) {
        EmptyClipNotice(
            title = "Film or import a clip first",
            body = "Record your face once in Film, then come here to drive it live with your webcam.",
        )
        return
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        // Output real photo stage
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            FaceStageCard(
                store = controller.store,
                title = "Face 1",
                badge = if (isActing && isCalibrated) "live" else "ready",
                imagePath = primaryPath,
                modifier = Modifier.weight(1f),
            )
            if (secondaryClip != null) {
                FaceStageCard(
                    store = controller.store,
                    title = "Face 2",
                    badge = if (isActing && isCalibrated) "live copy" else "ready",
                    imagePath = secondaryPath,
                    modifier = Modifier.weight(1f),
                )
            }
        }

        // Live camera driver preview
        Surface(
            shape = RoundedCornerShape(14.dp),
            tonalElevation = 2.dp,
            modifier = Modifier
                .fillMaxWidth()
                .height(210.dp),
        ) {
            if (!hasCameraPermission) {
                PermissionCard(
                    permissionDenied = permissionDenied,
                    onRequest = onRequestCameraPermission,
                )
            } else {
                Box(modifier = Modifier.fillMaxSize()) {
                    FaceCameraPreview(
                        controller = controller,
                        useFrontCamera = useFrontCamera,
                        modifier = Modifier.fillMaxSize(),
                    )
                    IconButton(
                        onClick = { controller.toggleCameraLens() },
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(8.dp)
                            .background(Color.Black.copy(alpha = 0.45f), CircleShape),
                    ) {
                        Icon(
                            painter = painterResource(R.drawable.ic_cameraswitch),
                            contentDescription = "Switch camera",
                            tint = Color.White,
                        )
                    }

                    if (isActing && !isCalibrated) {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(Color.Black.copy(alpha = 0.55f)),
                            contentAlignment = Alignment.Center,
                        ) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Text(
                                    text = "Hold a calm face",
                                    color = Color.White,
                                    style = MaterialTheme.typography.titleLarge,
                                    fontWeight = FontWeight.Bold,
                                )
                                Spacer(modifier = Modifier.height(6.dp))
                                Text(
                                    text = "$countdownSec",
                                    color = Color.White,
                                    style = MaterialTheme.typography.displayMedium,
                                    fontWeight = FontWeight.Bold,
                                )
                            }
                        }
                    }
                }
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Button(
                onClick = {
                    if (!hasCameraPermission) onRequestCameraPermission() else onToggleAct()
                },
                colors = if (isActing) {
                    ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)
                } else {
                    ButtonDefaults.buttonColors()
                },
                modifier = Modifier
                    .weight(1f)
                    .semantics(mergeDescendants = true) {},
            ) {
                Icon(
                    painter = painterResource(if (isActing) R.drawable.ic_stop else R.drawable.ic_play_arrow),
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(if (isActing) "Stop Acting" else "Start Live Act")
            }

            if (secondaryClip == null) {
                OutlinedButton(onClick = onPickSecondary) {
                    Text("+ 2nd Face")
                }
            }
        }

        // Live expression readout
        if (isActing && isCalibrated) {
            Surface(
                shape = RoundedCornerShape(10.dp),
                tonalElevation = 1.dp,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier.padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        text = "Live Match Readout",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold,
                    )
                    FaceExpression.entries.forEach { expr ->
                        val v = liveExpressions.valueFor(expr)
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Text(
                                text = expr.label,
                                style = MaterialTheme.typography.bodySmall,
                                modifier = Modifier.width(52.dp),
                            )
                            val frac = if (expr.isSigned) {
                                ((v + 100f) / 200f).coerceIn(0f, 1f)
                            } else {
                                (v / 100f).coerceIn(0f, 1f)
                            }
                            LinearProgressIndicator(
                                progress = { frac },
                                modifier = Modifier.weight(1f),
                            )
                            Text(
                                text = "${v.roundToInt()}",
                                style = MaterialTheme.typography.labelSmall,
                                modifier = Modifier.width(34.dp),
                                textAlign = TextAlign.End,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun FaceStageCard(
    store: FaceClipStore?,
    title: String,
    badge: String,
    imagePath: String?,
    modifier: Modifier = Modifier,
    enforceAspectRatio: Boolean = true,
    onClear: (() -> Unit)? = null,
) {
    val cardModifier = if (enforceAspectRatio) modifier.aspectRatio(0.82f) else modifier
    Surface(
        shape = RoundedCornerShape(14.dp),
        tonalElevation = 2.dp,
        modifier = cardModifier,
    ) {
        Box(modifier = Modifier.fillMaxSize()) {
            if (imagePath != null) {
                FrameBitmapImage(
                    store = store,
                    path = imagePath,
                    thumbnail = false,
                    contentDescription = title,
                    modifier = Modifier.fillMaxSize(),
                )
            } else {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(MaterialTheme.colorScheme.surfaceVariant),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = "No frame",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            Surface(
                color = Color.Black.copy(alpha = 0.6f),
                shape = RoundedCornerShape(6.dp),
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(6.dp),
            ) {
                Text(
                    text = "$title • $badge",
                    color = Color.White,
                    style = MaterialTheme.typography.labelSmall,
                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                )
            }

            if (onClear != null) {
                IconButton(
                    onClick = onClear,
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(2.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(28.dp)
                            .background(Color.Black.copy(alpha = 0.55f), CircleShape),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            painter = painterResource(R.drawable.ic_close),
                            contentDescription = "Remove $title",
                            tint = Color.White,
                            modifier = Modifier.size(16.dp),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SessionActionBar(
    hasPrimaryClip: Boolean,
    hasSecondaryClip: Boolean,
    isRecording: Boolean,
    recordedCount: Int,
    isLoopPlaying: Boolean,
    isExporting: Boolean,
    exportedPrimary: ExportedFaceVideo?,
    exportedSecondary: ExportedFaceVideo?,
    onToggleRecord: () -> Unit,
    onToggleLoop: () -> Unit,
    onDownload: () -> Unit,
    onShare: (ExportedFaceVideo) -> Unit,
) {
    Surface(
        tonalElevation = 3.dp,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                FilledTonalButton(
                    onClick = onToggleRecord,
                    enabled = hasPrimaryClip && !isExporting,
                    colors = if (isRecording) {
                        ButtonDefaults.filledTonalButtonColors(
                            containerColor = MaterialTheme.colorScheme.errorContainer,
                            contentColor = MaterialTheme.colorScheme.onErrorContainer,
                        )
                    } else {
                        ButtonDefaults.filledTonalButtonColors()
                    },
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                    modifier = Modifier
                        .weight(1f)
                        .semantics(mergeDescendants = true) {},
                ) {
                    Icon(
                        painter = painterResource(if (isRecording) R.drawable.ic_stop else R.drawable.ic_videocam),
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(
                        text = if (isRecording) "Stop ($recordedCount)" else "Record",
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }

                FilledTonalButton(
                    onClick = onToggleLoop,
                    enabled = recordedCount > 0 && !isExporting,
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                    modifier = Modifier
                        .weight(1f)
                        .semantics(mergeDescendants = true) {},
                ) {
                    Icon(
                        painter = painterResource(if (isLoopPlaying) R.drawable.ic_pause else R.drawable.ic_loop),
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(
                        text = if (isLoopPlaying) "Stop Loop" else "Loop",
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }

                Button(
                    onClick = onDownload,
                    enabled = recordedCount > 0 && !isExporting,
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                    modifier = Modifier
                        .weight(1f)
                        .semantics(mergeDescendants = true) {},
                ) {
                    Icon(
                        painter = painterResource(R.drawable.ic_download),
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(
                        text = if (hasSecondaryClip) "Save (2)" else "Save",
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            if (exportedPrimary != null || exportedSecondary != null) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    exportedPrimary?.let { exp ->
                        TextButton(
                            onClick = { onShare(exp) },
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                        ) {
                            Text("Share Face 1 (.${exp.extension})")
                        }
                    }
                    exportedSecondary?.let { exp ->
                        TextButton(
                            onClick = { onShare(exp) },
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                        ) {
                            Text("Share Face 2 (.${exp.extension})")
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun FaceCameraPreview(
    controller: FaceChangerController,
    useFrontCamera: Boolean,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val previewView = remember {
        PreviewView(context).apply {
            scaleType = PreviewView.ScaleType.FILL_CENTER
            implementationMode = PreviewView.ImplementationMode.COMPATIBLE
        }
    }

    LaunchedEffect(useFrontCamera, lifecycleOwner) {
        controller.bindCamera(context, lifecycleOwner, previewView, useFrontCamera)
    }

    DisposableEffect(lifecycleOwner) {
        onDispose {
            controller.unbindCamera()
        }
    }

    AndroidView(
        factory = { previewView },
        modifier = modifier,
    )
}

@Composable
private fun FrameBitmapImage(
    store: FaceClipStore?,
    path: String,
    thumbnail: Boolean,
    contentDescription: String,
    modifier: Modifier = Modifier,
) {
    val bitmap by produceState<Bitmap?>(initialValue = null, store, path, thumbnail) {
        value = if (store == null) {
            null
        } else {
            withContext(Dispatchers.IO) {
                if (thumbnail) store.loadThumbnail(path) else store.loadBitmap(path)
            }
        }
    }

    val bmp = bitmap
    if (bmp != null && !bmp.isRecycled) {
        Image(
            bitmap = bmp.asImageBitmap(),
            contentDescription = contentDescription,
            contentScale = ContentScale.Crop,
            modifier = modifier,
        )
    } else {
        Box(
            modifier = modifier.background(MaterialTheme.colorScheme.surfaceVariant),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                painter = painterResource(R.drawable.ic_face),
                contentDescription = contentDescription,
                tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.55f),
                modifier = Modifier.size(if (thumbnail) 28.dp else 56.dp),
            )
        }
    }
}

@Composable
private fun FramePreviewDialog(
    store: FaceClipStore,
    frame: FaceFrameRecord,
    onDismiss: () -> Unit,
) {
    Dialog(onDismissRequest = onDismiss) {
        Surface(
            shape = RoundedCornerShape(16.dp),
            tonalElevation = 6.dp,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(
                modifier = Modifier.padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = String.format(
                            Locale.US,
                            "Frame #%d • %.2fs",
                            frame.index,
                            frame.timestampMs / 1000f,
                        ),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                    )
                    IconButton(onClick = onDismiss) {
                        Icon(
                            painter = painterResource(R.drawable.ic_close),
                            contentDescription = "Close preview",
                        )
                    }
                }

                FrameBitmapImage(
                    store = store,
                    path = frame.imagePath,
                    thumbnail = false,
                    contentDescription = "Frame ${frame.index}",
                    modifier = Modifier
                        .fillMaxWidth()
                        .aspectRatio(0.85f)
                        .clip(RoundedCornerShape(12.dp)),
                )

                Text(
                    text = String.format(
                        Locale.US,
                        "Smile %d • Mouth %d • Oo %d • Brows %d • Blink %d • Turn %d • Frown %d",
                        frame.scaled.smile.roundToInt(),
                        frame.scaled.mouth.roundToInt(),
                        frame.scaled.oo.roundToInt(),
                        frame.scaled.brows.roundToInt(),
                        frame.scaled.blink.roundToInt(),
                        frame.scaled.turn.roundToInt(),
                        frame.scaled.frown.roundToInt(),
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun ProgressBanner(
    text: String,
    progress: Float,
) {
    Surface(
        color = MaterialTheme.colorScheme.secondaryContainer,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
            Text(
                text = text,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSecondaryContainer,
            )
            Spacer(modifier = Modifier.height(4.dp))
            LinearProgressIndicator(
                progress = { progress.coerceIn(0f, 1f) },
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

@Composable
private fun MessageBanner(
    text: String,
    isError: Boolean,
    actionLabel: String,
    onAction: () -> Unit,
) {
    Surface(
        color = if (isError) {
            MaterialTheme.colorScheme.errorContainer
        } else {
            MaterialTheme.colorScheme.primaryContainer
        },
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 16.dp, end = 8.dp, top = 4.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = text,
                style = MaterialTheme.typography.bodySmall,
                color = if (isError) {
                    MaterialTheme.colorScheme.onErrorContainer
                } else {
                    MaterialTheme.colorScheme.onPrimaryContainer
                },
                modifier = Modifier.weight(1f),
            )
            TextButton(onClick = onAction) {
                Text(actionLabel)
            }
        }
    }
}

@Composable
private fun PermissionCard(
    permissionDenied: Boolean,
    onRequest: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(24.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            text = if (permissionDenied) {
                "Camera permission is required to film your expressions and act live."
            } else {
                "Grant camera access to film or act live."
            },
            style = MaterialTheme.typography.bodyMedium,
            textAlign = TextAlign.Center,
        )
        Spacer(modifier = Modifier.height(12.dp))
        Button(onClick = onRequest) {
            Text("Enable Camera")
        }
    }
}

@Composable
private fun EmptyClipNotice(
    title: String,
    body: String,
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(28.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(
            painter = painterResource(R.drawable.ic_face),
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(48.dp),
        )
        Spacer(modifier = Modifier.height(12.dp))
        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
            textAlign = TextAlign.Center,
        )
        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = body,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
    }
}

@Composable
private fun FaceScreenPlaceholder(
    selectedTab: FaceTab,
    onSelectTab: (FaceTab) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier.fillMaxSize()) {
        PrimaryTabRow(selectedTabIndex = selectedTab.ordinal) {
            FaceTab.entries.forEach { tab ->
                Tab(
                    selected = selectedTab == tab,
                    onClick = { onSelectTab(tab) },
                    text = { Text(tab.label) },
                )
            }
        }
        EmptyClipNotice(
            title = "Face Expression Changer",
            body = "Film 20s with guided prompts, sort frames with MediaPipe Face Landmarker, drag sliders, and act live.",
        )
    }
}

private fun samplePreviewClip(includeAllExpressions: Boolean = true): FaceClipData {
    val rawFrames = listOf(
        FaceFrameRecord(0, 0L, "preview_0.jpg", RawExpressionVector(smile = 0.02f)),
        FaceFrameRecord(1, 50L, "preview_1.jpg", RawExpressionVector(smile = 0.35f)),
        FaceFrameRecord(2, 100L, "preview_2.jpg", RawExpressionVector(smile = 0.80f)),
        FaceFrameRecord(3, 150L, "preview_3.jpg", RawExpressionVector(mouth = 0.82f)),
        FaceFrameRecord(4, 200L, "preview_4.jpg", RawExpressionVector(oo = if (includeAllExpressions) 0.78f else 0.04f)),
        FaceFrameRecord(5, 250L, "preview_5.jpg", RawExpressionVector(brows = 0.70f)),
        FaceFrameRecord(6, 300L, "preview_6.jpg", RawExpressionVector(blink = 0.90f)),
        FaceFrameRecord(7, 350L, "preview_7.jpg", RawExpressionVector(turnDeg = -28f)),
        FaceFrameRecord(8, 400L, "preview_8.jpg", RawExpressionVector(turnDeg = 28f)),
    )
    return ExpressionCalibrator.calibrateClip(
        clipId = "preview",
        label = "Face 1 (Preview)",
        rawFrames = rawFrames,
        width = 320,
        height = 400,
    )
}

@Preview(name = "Face Drag Mode", showBackground = true, showSystemUi = true)
@Composable
private fun FaceDragPreview() {
    val clip1 = remember { samplePreviewClip(includeAllExpressions = false) }
    val clip2 = remember { samplePreviewClip(includeAllExpressions = true) }
    Test1Theme {
        Column(modifier = Modifier.fillMaxSize()) {
            PrimaryTabRow(selectedTabIndex = FaceTab.DRAG.ordinal) {
                FaceTab.entries.forEach { tab ->
                    Tab(
                        selected = tab == FaceTab.DRAG,
                        onClick = {},
                        text = { Text(tab.label) },
                    )
                }
            }
            Box(modifier = Modifier.weight(1f)) {
                DragTabContent(
                    store = null,
                    primaryClip = clip1,
                    secondaryClip = clip2,
                    primaryPath = clip1.frames[2].imagePath,
                    secondaryPath = clip2.frames[2].imagePath,
                    transitionMode = "walk",
                    sliderValues = ScaledExpressionVector(smile = 72f, turn = 15f),
                    selectedExpr = FaceExpression.SMILE,
                    onSliderChange = { _, _ -> },
                    onResetCalm = {},
                    onPickSecondary = {},
                    onClearSecondary = {},
                )
            }
            SessionActionBar(
                hasPrimaryClip = true,
                hasSecondaryClip = true,
                isRecording = false,
                recordedCount = 48,
                isLoopPlaying = false,
                isExporting = false,
                exportedPrimary = null,
                exportedSecondary = null,
                onToggleRecord = {},
                onToggleLoop = {},
                onDownload = {},
                onShare = {},
            )
        }
    }
}

@Preview(name = "Face Frame Wall", showBackground = true, showSystemUi = true)
@Composable
private fun FaceWallPreview() {
    val clip = remember { samplePreviewClip(includeAllExpressions = true) }
    Test1Theme {
        Column(modifier = Modifier.fillMaxSize()) {
            PrimaryTabRow(selectedTabIndex = FaceTab.WALL.ordinal) {
                FaceTab.entries.forEach { tab ->
                    Tab(
                        selected = tab == FaceTab.WALL,
                        onClick = {},
                        text = { Text(tab.label) },
                    )
                }
            }
            Box(modifier = Modifier.weight(1f)) {
                WallTabContent(
                    store = null,
                    primaryClip = clip,
                    selectedExpr = FaceExpression.SMILE,
                    onSelectExpr = {},
                    onFrameClick = {},
                )
            }
            SessionActionBar(
                hasPrimaryClip = true,
                hasSecondaryClip = false,
                isRecording = false,
                recordedCount = 0,
                isLoopPlaying = false,
                isExporting = false,
                exportedPrimary = null,
                exportedSecondary = null,
                onToggleRecord = {},
                onToggleLoop = {},
                onDownload = {},
                onShare = {},
            )
        }
    }
}
