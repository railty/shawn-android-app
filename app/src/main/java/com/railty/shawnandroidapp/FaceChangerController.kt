package com.railty.shawnandroidapp

import android.content.Context
import android.net.Uri
import android.util.Log
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.core.content.ContextCompat
import androidx.lifecycle.LifecycleOwner
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.File
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

enum class FaceTab(val label: String) {
    FILM("Film"),
    WALL("Wall"),
    DRAG("Drag"),
    ACT("Act"),
}

class FaceChangerController(
    context: Context,
    private val onVideoSaved: () -> Unit = {},
) {
    private val appContext = context.applicationContext
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val analysisExecutor = Executors.newSingleThreadExecutor()

    val store = FaceClipStore(appContext)
    private val engine = FaceLandmarkerEngine(appContext)

    private var cameraProvider: ProcessCameraProvider? = null
    private var walkJob: Job? = null
    private var loopJob: Job? = null
    private var saveFilmJob: Job? = null

    private val isProcessingFrame = AtomicBoolean(false)
    private val lastFrameCapturedAtMs = AtomicLong(0L)

    // Filming buffer (written on analysisExecutor while filming is active)
    private val filmLock = Any()
    private var filmClipDir: File? = null
    private val filmRawFrames = ArrayList<FaceFrameRecord>(420)
    private var filmStartTimeMs = 0L
    private var filmFrameWidth = 0
    private var filmFrameHeight = 0

    // Live Act calibration buffer
    private val actLock = Any()
    private var actStartTimeMs = 0L
    private val actCalmSamples = ArrayList<RawExpressionVector>(60)
    private var actCalmBaseline: RawExpressionVector? = null

    // Target indices for smooth walk/cut stepping
    @Volatile
    private var targetPrimaryIdx = 0

    @Volatile
    private var targetSecondaryIdx = 0

    // Session recording buffer
    private var recordingStartMs = 0L
    private val recordedStepsBuffer = ArrayList<RecordedFaceStep>()

    // --- Public UI state ---
    private val _modelReady = MutableStateFlow(false)
    val modelReady: StateFlow<Boolean> = _modelReady.asStateFlow()

    private val _isInitializingModel = MutableStateFlow(false)
    val isInitializingModel: StateFlow<Boolean> = _isInitializingModel.asStateFlow()

    private val _modelProgress = MutableStateFlow(0f)
    val modelProgress: StateFlow<Float> = _modelProgress.asStateFlow()

    private val _modelMessage = MutableStateFlow<String?>(null)
    val modelMessage: StateFlow<String?> = _modelMessage.asStateFlow()

    private val _primaryClip = MutableStateFlow<FaceClipData?>(null)
    val primaryClip: StateFlow<FaceClipData?> = _primaryClip.asStateFlow()

    private val _secondaryClip = MutableStateFlow<FaceClipData?>(null)
    val secondaryClip: StateFlow<FaceClipData?> = _secondaryClip.asStateFlow()

    private val _selectedExpression = MutableStateFlow(FaceExpression.SMILE)
    val selectedExpression: StateFlow<FaceExpression> = _selectedExpression.asStateFlow()

    private val _sliderValues = MutableStateFlow(ScaledExpressionVector.CALM)
    val sliderValues: StateFlow<ScaledExpressionVector> = _sliderValues.asStateFlow()

    private val _currentPrimaryIndex = MutableStateFlow(0)
    val currentPrimaryIndex: StateFlow<Int> = _currentPrimaryIndex.asStateFlow()

    private val _currentSecondaryIndex = MutableStateFlow(0)
    val currentSecondaryIndex: StateFlow<Int> = _currentSecondaryIndex.asStateFlow()

    private val _transitionMode = MutableStateFlow("calm")
    val transitionMode: StateFlow<String> = _transitionMode.asStateFlow()

    private val _isFilming = MutableStateFlow(false)
    val isFilming: StateFlow<Boolean> = _isFilming.asStateFlow()

    private val _filmElapsedMs = MutableStateFlow(0L)
    val filmElapsedMs: StateFlow<Long> = _filmElapsedMs.asStateFlow()

    private val _currentFilmPrompt = MutableStateFlow(FilmSchedule.prompts.first().label)
    val currentFilmPrompt: StateFlow<String> = _currentFilmPrompt.asStateFlow()

    private val _filmedFrameCount = MutableStateFlow(0)
    val filmedFrameCount: StateFlow<Int> = _filmedFrameCount.asStateFlow()

    private val _isImporting = MutableStateFlow(false)
    val isImporting: StateFlow<Boolean> = _isImporting.asStateFlow()

    private val _importProgress = MutableStateFlow(0f)
    val importProgress: StateFlow<Float> = _importProgress.asStateFlow()

    private val _importMessage = MutableStateFlow<String?>(null)
    val importMessage: StateFlow<String?> = _importMessage.asStateFlow()

    private val _isActing = MutableStateFlow(false)
    val isActing: StateFlow<Boolean> = _isActing.asStateFlow()

    private val _actCalmCountdownSec = MutableStateFlow(0)
    val actCalmCountdownSec: StateFlow<Int> = _actCalmCountdownSec.asStateFlow()

    private val _actCalibrated = MutableStateFlow(false)
    val actCalibrated: StateFlow<Boolean> = _actCalibrated.asStateFlow()

    private val _liveExpressions = MutableStateFlow(ScaledExpressionVector.CALM)
    val liveExpressions: StateFlow<ScaledExpressionVector> = _liveExpressions.asStateFlow()

    private val _useFrontCamera = MutableStateFlow(true)
    val useFrontCamera: StateFlow<Boolean> = _useFrontCamera.asStateFlow()

    private val _isCameraBound = MutableStateFlow(false)
    val isCameraBound: StateFlow<Boolean> = _isCameraBound.asStateFlow()

    private val _isRecordingSession = MutableStateFlow(false)
    val isRecordingSession: StateFlow<Boolean> = _isRecordingSession.asStateFlow()

    private val _recordedStepCount = MutableStateFlow(0)
    val recordedStepCount: StateFlow<Int> = _recordedStepCount.asStateFlow()

    private val _isLoopPlaying = MutableStateFlow(false)
    val isLoopPlaying: StateFlow<Boolean> = _isLoopPlaying.asStateFlow()

    private val _loopPrimaryPath = MutableStateFlow<String?>(null)
    val loopPrimaryPath: StateFlow<String?> = _loopPrimaryPath.asStateFlow()

    private val _loopSecondaryPath = MutableStateFlow<String?>(null)
    val loopSecondaryPath: StateFlow<String?> = _loopSecondaryPath.asStateFlow()

    private val _isExporting = MutableStateFlow(false)
    val isExporting: StateFlow<Boolean> = _isExporting.asStateFlow()

    private val _exportProgress = MutableStateFlow(0f)
    val exportProgress: StateFlow<Float> = _exportProgress.asStateFlow()

    private val _isSavingFilmVideo = MutableStateFlow(false)
    val isSavingFilmVideo: StateFlow<Boolean> = _isSavingFilmVideo.asStateFlow()

    private val _filmSaveProgress = MutableStateFlow(0f)
    val filmSaveProgress: StateFlow<Float> = _filmSaveProgress.asStateFlow()

    private val _exportedPrimary = MutableStateFlow<ExportedFaceVideo?>(null)
    val exportedPrimary: StateFlow<ExportedFaceVideo?> = _exportedPrimary.asStateFlow()

    private val _exportedSecondary = MutableStateFlow<ExportedFaceVideo?>(null)
    val exportedSecondary: StateFlow<ExportedFaceVideo?> = _exportedSecondary.asStateFlow()

    private val _statusMessage = MutableStateFlow<String?>(null)
    val statusMessage: StateFlow<String?> = _statusMessage.asStateFlow()

    private val _errorMessage = MutableStateFlow<String?>(null)
    val errorMessage: StateFlow<String?> = _errorMessage.asStateFlow()

    fun ensureModelReady() {
        if (_modelReady.value || _isInitializingModel.value) return
        _isInitializingModel.value = true
        _errorMessage.value = null
        scope.launch {
            val result = engine.ensureInitialized { progress, message ->
                _modelProgress.value = progress
                _modelMessage.value = message
            }
            _isInitializingModel.value = false
            result.onSuccess {
                _modelReady.value = true
                _modelMessage.value = null
            }.onFailure { err ->
                _errorMessage.value = "MediaPipe model failed to load: ${err.message ?: "check internet connection"}"
                _modelMessage.value = null
            }
        }
    }

    fun toggleCameraLens() {
        _useFrontCamera.value = !_useFrontCamera.value
    }

    fun clearError() {
        _errorMessage.value = null
    }

    fun clearStatus() {
        _statusMessage.value = null
    }

    fun selectExpression(expr: FaceExpression) {
        _selectedExpression.value = expr
    }

    fun bindCamera(
        context: Context,
        lifecycleOwner: LifecycleOwner,
        previewView: PreviewView,
        useFront: Boolean,
    ) {
        val future = ProcessCameraProvider.getInstance(context)
        future.addListener(
            {
                try {
                    val provider = future.get()
                    cameraProvider = provider
                    provider.unbindAll()

                    val preview = Preview.Builder().build().also {
                        it.setSurfaceProvider(previewView.surfaceProvider)
                    }

                    val analysis = ImageAnalysis.Builder()
                        .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                        .setOutputImageFormat(ImageAnalysis.OUTPUT_IMAGE_FORMAT_RGBA_8888)
                        .build()

                    analysis.setAnalyzer(analysisExecutor) { imageProxy ->
                        handleCameraFrame(imageProxy, useFront)
                    }

                    val selector = when {
                        useFront && provider.hasCamera(CameraSelector.DEFAULT_FRONT_CAMERA) ->
                            CameraSelector.DEFAULT_FRONT_CAMERA
                        provider.hasCamera(CameraSelector.DEFAULT_BACK_CAMERA) ->
                            CameraSelector.DEFAULT_BACK_CAMERA
                        else -> CameraSelector.DEFAULT_FRONT_CAMERA
                    }

                    provider.bindToLifecycle(lifecycleOwner, selector, preview, analysis)
                    _isCameraBound.value = true
                } catch (e: Exception) {
                    Log.e(TAG, "Failed to bind CameraX", e)
                    _errorMessage.value = "Could not open camera: ${e.message ?: "unknown error"}"
                    _isCameraBound.value = false
                }
            },
            ContextCompat.getMainExecutor(context),
        )
    }

    fun unbindCamera() {
        try {
            cameraProvider?.unbindAll()
        } catch (_: Exception) {
        }
        _isCameraBound.value = false
    }

    private fun handleCameraFrame(imageProxy: ImageProxy, mirrorHorizontal: Boolean) {
        val filming = _isFilming.value
        val acting = _isActing.value
        if (!filming && !acting) {
            imageProxy.close()
            return
        }
        if (!engine.isReady) {
            imageProxy.close()
            return
        }

        val now = System.currentTimeMillis()
        if (now - lastFrameCapturedAtMs.get() < FilmSchedule.FRAME_INTERVAL_MS - 4L) {
            imageProxy.close()
            return
        }
        if (!isProcessingFrame.compareAndSet(false, true)) {
            imageProxy.close()
            return
        }

        lastFrameCapturedAtMs.set(now)
        try {
            val rawBitmap = imageProxy.toBitmap()
            val upright = FaceVideoImporter.normalizeCameraBitmap(
                source = rawBitmap,
                rotationDegrees = imageProxy.imageInfo.rotationDegrees,
                mirrorHorizontal = mirrorHorizontal,
            )
            if (upright !== rawBitmap) {
                rawBitmap.recycle()
            }

            val analyzed = engine.analyze(upright)
            if (filming) {
                val elapsed = now - filmStartTimeMs
                val prompt = FilmSchedule.promptAt(elapsed)
                _filmElapsedMs.value = elapsed.coerceAtMost(FilmSchedule.TOTAL_DURATION_MS)
                _currentFilmPrompt.value = prompt.label

                if (analyzed != null) {
                    synchronized(filmLock) {
                        val dir = filmClipDir
                        if (dir != null) {
                            val saved = store.saveFrame(dir, filmRawFrames.size, upright)
                            if (filmFrameWidth == 0) {
                                filmFrameWidth = upright.width
                                filmFrameHeight = upright.height
                            }
                            filmRawFrames.add(
                                FaceFrameRecord(
                                    index = filmRawFrames.size,
                                    timestampMs = elapsed,
                                    imagePath = saved.absolutePath,
                                    raw = analyzed,
                                ),
                            )
                            _filmedFrameCount.value = filmRawFrames.size
                        }
                    }
                }

                if (elapsed >= FilmSchedule.TOTAL_DURATION_MS) {
                    scope.launch { finishFilming() }
                }
            } else if (acting && analyzed != null) {
                handleActMeasurement(now, analyzed)
            }
            upright.recycle()
        } catch (e: Exception) {
            Log.w(TAG, "Frame processing error", e)
        } finally {
            isProcessingFrame.set(false)
            imageProxy.close()
        }
    }

    private fun handleActMeasurement(now: Long, raw: RawExpressionVector) {
        val elapsed = now - actStartTimeMs
        if (elapsed < ACT_CALM_DURATION_MS) {
            val remainingSec = ((ACT_CALM_DURATION_MS - elapsed + 999L) / 1000L).toInt().coerceAtLeast(1)
            synchronized(actLock) {
                actCalmSamples.add(raw)
            }
            _actCalmCountdownSec.value = remainingSec
            _actCalibrated.value = false
            return
        }

        val calm = synchronized(actLock) {
            if (actCalmBaseline == null) {
                actCalmBaseline = if (actCalmSamples.isNotEmpty()) {
                    ExpressionCalibrator.averageRaw(actCalmSamples)
                } else {
                    raw
                }
            }
            actCalmBaseline!!
        }

        _actCalmCountdownSec.value = 0
        _actCalibrated.value = true

        val liveScaled = ExpressionCalibrator.scaleLiveRelativeToCalm(raw, calm)
        _liveExpressions.value = liveScaled

        val primary = _primaryClip.value
        if (primary != null && primary.frames.isNotEmpty()) {
            val nextPrimary = FaceFrameMatcher.findBestFrameForExpression(
                clip = primary,
                target = liveScaled,
                lastFrameIndex = _currentPrimaryIndex.value,
            )
            val isWalk = FaceFrameMatcher.isWalkTransition(_currentPrimaryIndex.value, nextPrimary)
            targetPrimaryIdx = nextPrimary
            _transitionMode.value = if (isWalk) "live walk" else "live cut"
            _currentPrimaryIndex.value = FaceFrameMatcher.stepToward(
                _currentPrimaryIndex.value,
                nextPrimary,
            )
        }

        val secondary = _secondaryClip.value
        if (secondary != null && secondary.frames.isNotEmpty()) {
            val nextSecondary = FaceFrameMatcher.findBestFrameForExpression(
                clip = secondary,
                target = liveScaled,
                lastFrameIndex = _currentSecondaryIndex.value,
            )
            targetSecondaryIdx = nextSecondary
            _currentSecondaryIndex.value = FaceFrameMatcher.stepToward(
                _currentSecondaryIndex.value,
                nextSecondary,
            )
        }

        recordDisplayedStepIfNeeded()
    }

    fun startFilming() {
        if (!_modelReady.value) {
            ensureModelReady()
            _errorMessage.value = "Waiting for MediaPipe Face Landmarker model to finish loading."
            return
        }
        stopLoopPlayback()
        stopActing()
        saveFilmJob?.cancel()
        _isSavingFilmVideo.value = false
        _errorMessage.value = null
        _statusMessage.value = null

        val dir = store.prepareClipDir(PRIMARY_CLIP_ID)
        synchronized(filmLock) {
            filmClipDir = dir
            filmRawFrames.clear()
            filmFrameWidth = 0
            filmFrameHeight = 0
            filmStartTimeMs = System.currentTimeMillis()
        }
        _filmElapsedMs.value = 0L
        _filmedFrameCount.value = 0
        _currentFilmPrompt.value = FilmSchedule.prompts.first().label
        _isFilming.value = true
    }

    fun stopAndFinishFilming() {
        if (!_isFilming.value) return
        finishFilming()
    }

    private fun finishFilming() {
        if (!_isFilming.value) return
        _isFilming.value = false

        val snapshot: List<FaceFrameRecord>
        val w: Int
        val h: Int
        synchronized(filmLock) {
            snapshot = ArrayList(filmRawFrames)
            w = filmFrameWidth
            h = filmFrameHeight
            filmRawFrames.clear()
        }

        if (snapshot.size < 3) {
            _errorMessage.value = "Not enough face frames captured (${snapshot.size}). Keep your face well lit and centered."
            return
        }

        val clip = ExpressionCalibrator.calibrateClip(
            clipId = PRIMARY_CLIP_ID,
            label = "Face 1 (Filmed)",
            rawFrames = snapshot,
            width = w,
            height = h,
        )
        applyPrimaryClip(clip)
        _statusMessage.value = "Captured ${clip.frames.size} frames. Saving 20s video & syncing…"
        saveFilmedVideoAndSync(clip)
    }

    private fun saveFilmedVideoAndSync(clip: FaceClipData) {
        saveFilmJob?.cancel()
        val paths = clip.frames.map { it.imagePath }
        val timestamps = clip.frames.map { it.timestampMs }
        _isSavingFilmVideo.value = true
        _filmSaveProgress.value = 0f

        saveFilmJob = scope.launch {
            val result = FaceVideoExporter.saveMp4ForDriveSync(
                context = appContext,
                namePrefix = "face_20s",
                framePaths = paths,
                timestampsMs = timestamps,
            ) { progress ->
                _filmSaveProgress.value = progress
            }

            _isSavingFilmVideo.value = false
            result.onSuccess { savedFile ->
                onVideoSaved()
                DriveSyncManager.onLocalRecordingSaved(appContext)
                val syncedNote = if (DriveSyncManager.isConnected(appContext)) {
                    "and queued Google Drive sync"
                } else {
                    "(connect Google Drive in Settings to sync)"
                }
                _statusMessage.value = "Saved ${savedFile.name} to Video tab $syncedNote."
            }.onFailure { err ->
                _errorMessage.value = "Frames sorted, but failed to save 20s video: ${err.message}"
            }
        }
    }

    fun importPrimaryVideo(uri: Uri) {
        importVideo(uri, isSecondary = false)
    }

    fun importSecondaryVideo(uri: Uri) {
        importVideo(uri, isSecondary = true)
    }

    private fun importVideo(uri: Uri, isSecondary: Boolean) {
        if (_isImporting.value) return
        stopFilmingIfActive()
        stopActing()
        stopLoopPlayback()
        _errorMessage.value = null
        _isImporting.value = true
        _importProgress.value = 0f
        _importMessage.value = "Preparing clip…"

        scope.launch {
            if (!_modelReady.value) {
                val initResult = engine.ensureInitialized { p, m ->
                    _importProgress.value = p * 0.2f
                    _importMessage.value = m
                }
                if (initResult.isFailure) {
                    _isImporting.value = false
                    _errorMessage.value = "MediaPipe model failed to load: ${initResult.exceptionOrNull()?.message}"
                    return@launch
                }
                _modelReady.value = true
            }

            val clipId = if (isSecondary) SECONDARY_CLIP_ID else PRIMARY_CLIP_ID
            val label = if (isSecondary) "Face 2 (Copy)" else "Face 1 (Clip)"
            val result = FaceVideoImporter.importClip(
                context = appContext,
                uri = uri,
                clipId = clipId,
                label = label,
                engine = engine,
                store = store,
            ) { progress, msg ->
                _importProgress.value = progress
                _importMessage.value = msg
            }

            _isImporting.value = false
            _importMessage.value = null

            result.onSuccess { clip ->
                if (isSecondary) {
                    applySecondaryClip(clip)
                    _statusMessage.value = "Second face ready (${clip.frames.size} frames). It will mirror Face 1."
                } else {
                    applyPrimaryClip(clip)
                    _statusMessage.value = "Loaded ${clip.frames.size} frames from clip."
                }
            }.onFailure { err ->
                _errorMessage.value = "Could not sort clip: ${err.message ?: "unknown error"}"
            }
        }
    }

    fun clearSecondaryClip() {
        _secondaryClip.value = null
        _currentSecondaryIndex.value = 0
        targetSecondaryIdx = 0
        _exportedSecondary.value = null
        store.clearClip(SECONDARY_CLIP_ID)
    }

    private fun applyPrimaryClip(clip: FaceClipData) {
        _primaryClip.value = clip
        val calmIdx = clip.calibration.calmFrameIndex
        _currentPrimaryIndex.value = calmIdx
        targetPrimaryIdx = calmIdx
        _sliderValues.value = ScaledExpressionVector.CALM
        _transitionMode.value = "calm"
        _exportedPrimary.value = null
        recordedStepsBuffer.clear()
        _recordedStepCount.value = 0
        val firstAvailable = FaceExpression.entries.firstOrNull { clip.calibration.isAvailable(it) }
        if (firstAvailable != null) {
            _selectedExpression.value = firstAvailable
        }
        startWalkLoopIfNeeded()
    }

    private fun applySecondaryClip(clip: FaceClipData) {
        _secondaryClip.value = clip
        val calmIdx = clip.calibration.calmFrameIndex
        _currentSecondaryIndex.value = calmIdx
        targetSecondaryIdx = calmIdx
        _exportedSecondary.value = null
        startWalkLoopIfNeeded()
    }

    fun onSliderDrag(expr: FaceExpression, value: Float) {
        val primary = _primaryClip.value ?: return
        if (!primary.calibration.isAvailable(expr)) return

        stopLoopPlayback()
        _selectedExpression.value = expr
        val updated = _sliderValues.value.withValue(expr, value)
        _sliderValues.value = updated

        val bestPrimary = FaceFrameMatcher.findBestFrameForDrag(
            clip = primary,
            primary = expr,
            targetValue = updated.valueFor(expr),
            lastFrameIndex = _currentPrimaryIndex.value,
        )
        val isWalk = FaceFrameMatcher.isWalkTransition(_currentPrimaryIndex.value, bestPrimary)
        _transitionMode.value = if (isWalk) "walk" else if (bestPrimary == _currentPrimaryIndex.value) "hold" else "cut"
        targetPrimaryIdx = bestPrimary

        val secondary = _secondaryClip.value
        if (secondary != null && secondary.frames.isNotEmpty()) {
            val targetVec = ScaledExpressionVector.CALM.withValue(expr, updated.valueFor(expr))
            targetSecondaryIdx = FaceFrameMatcher.findBestFrameForExpression(
                clip = secondary,
                target = targetVec,
                lastFrameIndex = _currentSecondaryIndex.value,
            )
        }
        startWalkLoopIfNeeded()
    }

    fun resetSlidersToCalm() {
        val primary = _primaryClip.value ?: return
        stopLoopPlayback()
        _sliderValues.value = ScaledExpressionVector.CALM
        targetPrimaryIdx = primary.calibration.calmFrameIndex
        _secondaryClip.value?.let { targetSecondaryIdx = it.calibration.calmFrameIndex }
        _transitionMode.value = "calm"
        startWalkLoopIfNeeded()
    }

    private fun startWalkLoopIfNeeded() {
        if (walkJob?.isActive == true) return
        walkJob = scope.launch {
            while (isActive) {
                if (!_isActing.value && !_isLoopPlaying.value) {
                    val curP = _currentPrimaryIndex.value
                    val nextP = FaceFrameMatcher.stepToward(curP, targetPrimaryIdx)
                    if (nextP != curP) {
                        _currentPrimaryIndex.value = nextP
                    }

                    val curS = _currentSecondaryIndex.value
                    val nextS = FaceFrameMatcher.stepToward(curS, targetSecondaryIdx)
                    if (nextS != curS) {
                        _currentSecondaryIndex.value = nextS
                    }

                    if (_isRecordingSession.value) {
                        recordDisplayedStepIfNeeded()
                    }
                }
                delay(FilmSchedule.FRAME_INTERVAL_MS)
            }
        }
    }

    fun startActing() {
        if (_primaryClip.value == null) {
            _errorMessage.value = "Film or load Face 1 first before acting."
            return
        }
        if (!_modelReady.value) {
            ensureModelReady()
            _errorMessage.value = "Waiting for MediaPipe Face Landmarker model…"
            return
        }
        stopLoopPlayback()
        stopFilmingIfActive()
        _errorMessage.value = null
        synchronized(actLock) {
            actStartTimeMs = System.currentTimeMillis()
            actCalmSamples.clear()
            actCalmBaseline = null
        }
        _actCalmCountdownSec.value = 3
        _actCalibrated.value = false
        _isActing.value = true
    }

    fun stopActing() {
        _isActing.value = false
        _actCalmCountdownSec.value = 0
        _actCalibrated.value = false
    }

    private fun stopFilmingIfActive() {
        if (_isFilming.value) {
            _isFilming.value = false
        }
    }

    fun toggleRecordSession() {
        if (_isRecordingSession.value) {
            _isRecordingSession.value = false
            _statusMessage.value = "Recorded ${recordedStepsBuffer.size} frames. Tap Play in loop or Download."
        } else {
            if (_primaryClip.value == null) {
                _errorMessage.value = "Film or load Face 1 first before recording."
                return
            }
            stopLoopPlayback()
            recordedStepsBuffer.clear()
            recordingStartMs = System.currentTimeMillis()
            _recordedStepCount.value = 0
            _isRecordingSession.value = true
            _exportedPrimary.value = null
            _exportedSecondary.value = null
            startWalkLoopIfNeeded()
            recordDisplayedStepIfNeeded()
        }
    }

    private fun recordDisplayedStepIfNeeded() {
        if (!_isRecordingSession.value) return
        val primary = _primaryClip.value ?: return
        val pFrame = primary.frameAt(_currentPrimaryIndex.value) ?: return
        val sFrame = _secondaryClip.value?.frameAt(_currentSecondaryIndex.value)
        val elapsed = System.currentTimeMillis() - recordingStartMs
        recordedStepsBuffer.add(
            RecordedFaceStep(
                timestampMs = elapsed,
                primaryFramePath = pFrame.imagePath,
                secondaryFramePath = sFrame?.imagePath,
            ),
        )
        _recordedStepCount.value = recordedStepsBuffer.size
    }

    fun toggleLoopPlayback() {
        if (_isLoopPlaying.value) {
            stopLoopPlayback()
            return
        }
        if (recordedStepsBuffer.isEmpty()) {
            _errorMessage.value = "Press Record first to capture a face sequence to loop."
            return
        }
        _isRecordingSession.value = false
        stopActing()
        _isLoopPlaying.value = true

        val steps = ArrayList(recordedStepsBuffer)
        loopJob?.cancel()
        loopJob = scope.launch {
            var idx = 0
            while (isActive && _isLoopPlaying.value) {
                val step = steps[idx]
                _loopPrimaryPath.value = step.primaryFramePath
                _loopSecondaryPath.value = step.secondaryFramePath
                val nextIdx = (idx + 1) % steps.size
                val delayMs = if (nextIdx > idx) {
                    (steps[nextIdx].timestampMs - step.timestampMs).coerceIn(33L, 150L)
                } else {
                    FilmSchedule.FRAME_INTERVAL_MS
                }
                idx = nextIdx
                delay(delayMs)
            }
        }
    }

    fun stopLoopPlayback() {
        _isLoopPlaying.value = false
        loopJob?.cancel()
        loopJob = null
        _loopPrimaryPath.value = null
        _loopSecondaryPath.value = null
    }

    fun downloadVideos() {
        if (_isExporting.value) return
        val steps = ArrayList(recordedStepsBuffer)
        if (steps.isEmpty()) {
            _errorMessage.value = "Press Record first to capture a sequence to download."
            return
        }
        _isRecordingSession.value = false
        _isExporting.value = true
        _exportProgress.value = 0f
        _errorMessage.value = null

        scope.launch {
            val hasSecondary = steps.any { it.secondaryFramePath != null }
            val timestamps = steps.map { it.timestampMs }

            val primaryPaths = steps.map { it.primaryFramePath }
            val primaryResult = FaceVideoExporter.exportFaceSequence(
                context = appContext,
                faceTag = "1",
                framePaths = primaryPaths,
                timestampsMs = timestamps,
            ) { p ->
                _exportProgress.value = if (hasSecondary) p * 0.5f else p
            }

            primaryResult.onSuccess { exported ->
                _exportedPrimary.value = exported
            }.onFailure { err ->
                _isExporting.value = false
                _errorMessage.value = "Export failed for Face 1: ${err.message}"
                return@launch
            }

            if (hasSecondary) {
                val secondaryPaths = steps.mapNotNull { it.secondaryFramePath }
                val secondaryResult = FaceVideoExporter.exportFaceSequence(
                    context = appContext,
                    faceTag = "2",
                    framePaths = secondaryPaths,
                    timestampsMs = timestamps.take(secondaryPaths.size),
                ) { p ->
                    _exportProgress.value = 0.5f + p * 0.5f
                }
                secondaryResult.onSuccess { exported ->
                    _exportedSecondary.value = exported
                }.onFailure { err ->
                    _errorMessage.value = "Face 1 saved, but Face 2 export failed: ${err.message}"
                }
            }

            _isExporting.value = false
            val pExt = _exportedPrimary.value?.extension?.uppercase() ?: "VIDEO"
            val count = if (_exportedSecondary.value != null) 2 else 1
            _statusMessage.value = "Saved $count $pExt file(s) to Movies/FaceChanger."
        }
    }

    fun stopActiveModes() {
        stopFilmingIfActive()
        stopActing()
        stopLoopPlayback()
        _isRecordingSession.value = false
        unbindCamera()
    }

    fun release() {
        stopActiveModes()
        walkJob?.cancel()
        scope.cancel()
        engine.close()
        analysisExecutor.shutdown()
    }

    companion object {
        private const val TAG = "FaceChangerController"
        private const val PRIMARY_CLIP_ID = "face_primary"
        private const val SECONDARY_CLIP_ID = "face_secondary"
        private const val ACT_CALM_DURATION_MS = 3_000L
    }
}
