package com.railty.shawnandroidapp

import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sign

/**
 * The six tracked expressions driven by sliders and live Act mode.
 * Frown is tracked separately solely to avoid picking an angry frame as the calm baseline.
 */
enum class FaceExpression(
    val label: String,
    val filmHint: String,
    val isSigned: Boolean = false,
) {
    SMILE(
        label = "Smile",
        filmHint = "Film a bigger smile so this slider unlocks.",
    ),
    MOUTH(
        label = "Mouth",
        filmHint = "Film opening your mouth wide so this slider unlocks.",
    ),
    OO(
        label = "Oo",
        filmHint = "Film puckering your lips into an \"oo\" shape.",
    ),
    BROWS(
        label = "Brows",
        filmHint = "Film raising your eyebrows up high.",
    ),
    BLINK(
        label = "Blink",
        filmHint = "Film blinking with both eyes fully closed.",
    ),
    TURN(
        label = "Turn",
        filmHint = "Film turning your head left and right.",
        isSigned = true,
    ),
}

data class FilmPrompt(
    val label: String,
    val startMs: Long,
    val endMs: Long,
)

object FilmSchedule {
    const val TOTAL_DURATION_MS = 20_000L
    const val TARGET_FPS = 20
    const val FRAME_INTERVAL_MS = 1000L / TARGET_FPS // 50ms

    val prompts: List<FilmPrompt> = listOf(
        FilmPrompt("Calm face", 0L, 2_000L),
        FilmPrompt("Smile big", 2_000L, 4_500L),
        FilmPrompt("Mouth open", 4_500L, 7_000L),
        FilmPrompt("Say \"oo\"", 7_000L, 9_500L),
        FilmPrompt("Brows up", 9_500L, 12_000L),
        FilmPrompt("Blink", 12_000L, 14_000L),
        FilmPrompt("Turn left", 14_000L, 16_000L),
        FilmPrompt("Turn right", 16_000L, 18_000L),
        FilmPrompt("Calm face", 18_000L, 20_000L),
    )

    fun promptAt(elapsedMs: Long): FilmPrompt {
        val clamped = elapsedMs.coerceIn(0L, TOTAL_DURATION_MS)
        return prompts.lastOrNull { clamped >= it.startMs } ?: prompts.first()
    }
}

/**
 * Unscaled measurements extracted from a single face frame using MediaPipe blendshapes
 * and head transformation matrix (degrees).
 */
data class RawExpressionVector(
    val smile: Float = 0f,
    val mouth: Float = 0f,
    val oo: Float = 0f,
    val brows: Float = 0f,
    val blink: Float = 0f,
    val turnDeg: Float = 0f,
    val pitchDeg: Float = 0f,
    val rollDeg: Float = 0f,
    val frown: Float = 0f,
) {
    fun valueFor(expr: FaceExpression): Float = when (expr) {
        FaceExpression.SMILE -> smile
        FaceExpression.MOUTH -> mouth
        FaceExpression.OO -> oo
        FaceExpression.BROWS -> brows
        FaceExpression.BLINK -> blink
        FaceExpression.TURN -> turnDeg
    }
}

/**
 * Calibrated measurements scaled to a clip's own calm face (0) and strongest expression (100).
 * TURN uses -100 (left) .. 0 (calm) .. +100 (right).
 */
data class ScaledExpressionVector(
    val smile: Float = 0f,
    val mouth: Float = 0f,
    val oo: Float = 0f,
    val brows: Float = 0f,
    val blink: Float = 0f,
    val turn: Float = 0f,
    val frown: Float = 0f,
) {
    fun valueFor(expr: FaceExpression): Float = when (expr) {
        FaceExpression.SMILE -> smile
        FaceExpression.MOUTH -> mouth
        FaceExpression.OO -> oo
        FaceExpression.BROWS -> brows
        FaceExpression.BLINK -> blink
        FaceExpression.TURN -> turn
    }

    fun withValue(expr: FaceExpression, value: Float): ScaledExpressionVector = when (expr) {
        FaceExpression.SMILE -> copy(smile = value.coerceIn(0f, 100f))
        FaceExpression.MOUTH -> copy(mouth = value.coerceIn(0f, 100f))
        FaceExpression.OO -> copy(oo = value.coerceIn(0f, 100f))
        FaceExpression.BROWS -> copy(brows = value.coerceIn(0f, 100f))
        FaceExpression.BLINK -> copy(blink = value.coerceIn(0f, 100f))
        FaceExpression.TURN -> copy(turn = value.coerceIn(-100f, 100f))
    }

    companion object {
        val CALM = ScaledExpressionVector()
    }
}

data class FaceFrameRecord(
    val index: Int,
    val timestampMs: Long,
    val imagePath: String,
    val raw: RawExpressionVector,
    val scaled: ScaledExpressionVector = ScaledExpressionVector.CALM,
    val calmPenalty: Float = 0f,
)

data class ExpressionAvailability(
    val available: Boolean,
    val reason: String? = null,
)

data class FaceCalibration(
    val calmRaw: RawExpressionVector,
    val maxSmileRaw: Float,
    val maxMouthRaw: Float,
    val maxOoRaw: Float,
    val maxBrowsRaw: Float,
    val maxBlinkRaw: Float,
    val maxTurnLeftDeg: Float,
    val maxTurnRightDeg: Float,
    val maxFrownRaw: Float,
    val calmFrameIndex: Int,
    val availability: Map<FaceExpression, ExpressionAvailability>,
) {
    fun isAvailable(expr: FaceExpression): Boolean =
        availability[expr]?.available == true

    fun hintFor(expr: FaceExpression): String? =
        availability[expr]?.reason

    fun scale(raw: RawExpressionVector): ScaledExpressionVector {
        val turn = if (raw.turnDeg < calmRaw.turnDeg) {
            val leftRange = (calmRaw.turnDeg - maxTurnLeftDeg).coerceAtLeast(1f)
            if (isTurnLeftAvailable()) {
                -((calmRaw.turnDeg - raw.turnDeg) / leftRange * 100f).coerceIn(0f, 100f)
            } else {
                0f
            }
        } else {
            val rightRange = (maxTurnRightDeg - calmRaw.turnDeg).coerceAtLeast(1f)
            if (isTurnRightAvailable()) {
                ((raw.turnDeg - calmRaw.turnDeg) / rightRange * 100f).coerceIn(0f, 100f)
            } else {
                0f
            }
        }
        return ScaledExpressionVector(
            smile = scaleUnsigned(raw.smile, calmRaw.smile, maxSmileRaw, isAvailable(FaceExpression.SMILE)),
            mouth = scaleUnsigned(raw.mouth, calmRaw.mouth, maxMouthRaw, isAvailable(FaceExpression.MOUTH)),
            oo = scaleUnsigned(raw.oo, calmRaw.oo, maxOoRaw, isAvailable(FaceExpression.OO)),
            brows = scaleUnsigned(raw.brows, calmRaw.brows, maxBrowsRaw, isAvailable(FaceExpression.BROWS)),
            blink = scaleUnsigned(raw.blink, calmRaw.blink, maxBlinkRaw, isAvailable(FaceExpression.BLINK)),
            turn = turn,
            frown = scaleUnsigned(raw.frown, calmRaw.frown, maxFrownRaw, (maxFrownRaw - calmRaw.frown) > 0.08f),
        )
    }

    private fun isTurnLeftAvailable(): Boolean =
        (calmRaw.turnDeg - maxTurnLeftDeg) >= ExpressionCalibrator.MIN_TURN_DELTA_DEG

    private fun isTurnRightAvailable(): Boolean =
        (maxTurnRightDeg - calmRaw.turnDeg) >= ExpressionCalibrator.MIN_TURN_DELTA_DEG

    private fun scaleUnsigned(value: Float, calm: Float, maxVal: Float, available: Boolean): Float {
        if (!available) return 0f
        val range = (maxVal - calm).coerceAtLeast(0.01f)
        return ((value - calm) / range * 100f).coerceIn(0f, 100f)
    }
}

data class FaceClipData(
    val id: String,
    val label: String,
    val frames: List<FaceFrameRecord>,
    val calibration: FaceCalibration,
    val width: Int,
    val height: Int,
) {
    val isEmpty: Boolean get() = frames.isEmpty()

    fun frameAt(index: Int): FaceFrameRecord? =
        frames.getOrNull(index.coerceIn(0, (frames.size - 1).coerceAtLeast(0)))

    /**
     * Returns frames sorted calm-first to strongest-last for the frame wall.
     */
    fun sortedFramesFor(expr: FaceExpression): List<FaceFrameRecord> =
        if (expr.isSigned) {
            frames.sortedBy { abs(it.scaled.turn) }
        } else {
            frames.sortedBy { it.scaled.valueFor(expr) }
        }
}

/**
 * Extracts raw expression measurements from MediaPipe blendshapes (categoryName -> score)
 * and optional 4x4 column-major facial transformation matrix.
 */
object BlendshapeExtractor {
    fun extract(
        blendshapes: Map<String, Float>,
        transformMatrix: FloatArray? = null,
        fallbackYawDeg: Float = 0f,
    ): RawExpressionVector {
        fun b(name: String): Float = (blendshapes[name] ?: 0f).coerceIn(0f, 1f)

        val smile = (b("mouthSmileLeft") + b("mouthSmileRight")) * 0.5f
        val mouth = b("jawOpen")
        val oo = b("mouthPucker") * 0.7f + b("mouthFunnel") * 0.3f
        val brows = b("browInnerUp") * 0.5f + ((b("browOuterUpLeft") + b("browOuterUpRight")) * 0.5f) * 0.5f
        val blink = (b("eyeBlinkLeft") + b("eyeBlinkRight")) * 0.5f
        val frown = (b("browDownLeft") + b("browDownRight")) * 0.5f * 0.6f +
            (b("mouthFrownLeft") + b("mouthFrownRight")) * 0.5f * 0.4f

        val (yawDeg, pitchDeg, rollDeg) = if (transformMatrix != null && transformMatrix.size >= 16) {
            extractHeadPoseDegrees(transformMatrix)
        } else {
            Triple(fallbackYawDeg, 0f, 0f)
        }

        return RawExpressionVector(
            smile = smile,
            mouth = mouth,
            oo = oo,
            brows = brows,
            blink = blink,
            turnDeg = yawDeg,
            pitchDeg = pitchDeg,
            rollDeg = rollDeg,
            frown = frown,
        )
    }

    /**
     * MediaPipe facial transformation matrix is column-major 4x4:
     * col 0 = [0,1,2,3], col 1 = [4,5,6,7], col 2 = [8,9,10,11], col 3 = [12,13,14,15].
     */
    fun extractHeadPoseDegrees(m: FloatArray): Triple<Float, Float, Float> {
        val radToDeg = (180.0 / Math.PI).toFloat()
        val sy = kotlin.math.sqrt((m[0] * m[0] + m[1] * m[1]).toDouble()).toFloat().coerceAtLeast(1e-5f)
        val pitch = atan2((-m[6]).toDouble(), m[10].toDouble()).toFloat() * radToDeg
        val yaw = atan2(m[8].toDouble(), m[10].toDouble()).toFloat() * radToDeg
        val roll = atan2(m[1].toDouble(), sy.toDouble()).toFloat() * radToDeg
        return Triple(yaw.coerceIn(-75f, 75f), pitch.coerceIn(-60f, 60f), roll.coerceIn(-60f, 60f))
    }

    /**
     * Rough yaw fallback from normalized landmarks when transformation matrix is unavailable.
     * noseTip = 1, leftCheek = 234, rightCheek = 454.
     */
    fun estimateYawFromLandmarks(
        noseX: Float,
        leftCheekX: Float,
        rightCheekX: Float,
    ): Float {
        val span = (rightCheekX - leftCheekX).takeIf { abs(it) > 1e-4f } ?: return 0f
        val mid = (leftCheekX + rightCheekX) * 0.5f
        return ((noseX - mid) / (span * 0.5f) * 45f).coerceIn(-60f, 60f)
    }
}

/**
 * Calibrates a recorded clip (or live 3-second calm phase) using its own calm face as 0
 * and strongest expression as 100. Heavily penalizes frown when picking calm.
 */
object ExpressionCalibrator {
    const val MIN_SMILE_DELTA = 0.14f
    const val MIN_MOUTH_DELTA = 0.16f
    const val MIN_OO_DELTA = 0.16f
    const val MIN_BROWS_DELTA = 0.12f
    const val MIN_BLINK_DELTA = 0.22f
    const val MIN_TURN_DELTA_DEG = 10f

    fun calmPenalty(raw: RawExpressionVector, medianTurnDeg: Float = 0f): Float {
        return raw.smile * 1.4f +
            raw.mouth * 1.8f +
            raw.oo * 1.4f +
            raw.brows * 1.2f +
            raw.blink * 1.2f +
            raw.frown * 2.5f + // Frown penalty ensures calm face never looks angry.
            (abs(raw.turnDeg - medianTurnDeg) / 45f) * 1.5f
    }

    fun calibrateClip(
        clipId: String,
        label: String,
        rawFrames: List<FaceFrameRecord>,
        width: Int,
        height: Int,
    ): FaceClipData {
        require(rawFrames.isNotEmpty()) { "Cannot calibrate an empty frame list." }

        val medianTurn = median(rawFrames.map { it.raw.turnDeg })
        val penalized = rawFrames.map { frame ->
            frame.copy(calmPenalty = calmPenalty(frame.raw, medianTurn))
        }

        val calmBucketSize = max(1, min(12, ceil(penalized.size * 0.10).toInt()))
        val calmBucket = penalized.sortedBy { it.calmPenalty }.take(calmBucketSize)
        val calmFrame = calmBucket.first()

        val calmRaw = RawExpressionVector(
            smile = median(calmBucket.map { it.raw.smile }),
            mouth = median(calmBucket.map { it.raw.mouth }),
            oo = median(calmBucket.map { it.raw.oo }),
            brows = median(calmBucket.map { it.raw.brows }),
            blink = median(calmBucket.map { it.raw.blink }),
            turnDeg = median(calmBucket.map { it.raw.turnDeg }),
            pitchDeg = median(calmBucket.map { it.raw.pitchDeg }),
            rollDeg = median(calmBucket.map { it.raw.rollDeg }),
            frown = median(calmBucket.map { it.raw.frown }),
        )

        val maxSmile = percentile(rawFrames.map { it.raw.smile }, 0.99f)
        val maxMouth = percentile(rawFrames.map { it.raw.mouth }, 0.99f)
        val maxOo = percentile(rawFrames.map { it.raw.oo }, 0.99f)
        val maxBrows = percentile(rawFrames.map { it.raw.brows }, 0.99f)
        val maxBlink = percentile(rawFrames.map { it.raw.blink }, 0.99f)
        val maxFrown = percentile(rawFrames.map { it.raw.frown }, 0.98f)
        val minTurn = percentile(rawFrames.map { it.raw.turnDeg }, 0.02f)
        val maxTurn = percentile(rawFrames.map { it.raw.turnDeg }, 0.98f)

        val smileAvail = (maxSmile - calmRaw.smile) >= MIN_SMILE_DELTA
        val mouthAvail = (maxMouth - calmRaw.mouth) >= MIN_MOUTH_DELTA
        val ooAvail = (maxOo - calmRaw.oo) >= MIN_OO_DELTA
        val browsAvail = (maxBrows - calmRaw.brows) >= MIN_BROWS_DELTA
        val blinkAvail = (maxBlink - calmRaw.blink) >= MIN_BLINK_DELTA
        val leftAvail = (calmRaw.turnDeg - minTurn) >= MIN_TURN_DELTA_DEG
        val rightAvail = (maxTurn - calmRaw.turnDeg) >= MIN_TURN_DELTA_DEG
        val turnAvail = leftAvail || rightAvail
        val turnReason = when {
            leftAvail && rightAvail -> null
            leftAvail -> "Turn right was not strong enough — film turning right too."
            rightAvail -> "Turn left was not strong enough — film turning left too."
            else -> FaceExpression.TURN.filmHint
        }

        val availability = mapOf(
            FaceExpression.SMILE to ExpressionAvailability(
                smileAvail,
                if (smileAvail) null else FaceExpression.SMILE.filmHint,
            ),
            FaceExpression.MOUTH to ExpressionAvailability(
                mouthAvail,
                if (mouthAvail) null else FaceExpression.MOUTH.filmHint,
            ),
            FaceExpression.OO to ExpressionAvailability(
                ooAvail,
                if (ooAvail) null else FaceExpression.OO.filmHint,
            ),
            FaceExpression.BROWS to ExpressionAvailability(
                browsAvail,
                if (browsAvail) null else FaceExpression.BROWS.filmHint,
            ),
            FaceExpression.BLINK to ExpressionAvailability(
                blinkAvail,
                if (blinkAvail) null else FaceExpression.BLINK.filmHint,
            ),
            FaceExpression.TURN to ExpressionAvailability(
                turnAvail,
                turnReason,
            ),
        )

        val calibration = FaceCalibration(
            calmRaw = calmRaw,
            maxSmileRaw = maxSmile,
            maxMouthRaw = maxMouth,
            maxOoRaw = maxOo,
            maxBrowsRaw = maxBrows,
            maxBlinkRaw = maxBlink,
            maxTurnLeftDeg = minTurn,
            maxTurnRightDeg = maxTurn,
            maxFrownRaw = maxFrown,
            calmFrameIndex = calmFrame.index,
            availability = availability,
        )

        val scaledFrames = penalized.mapIndexed { idx, frame ->
            frame.copy(index = idx, scaled = calibration.scale(frame.raw))
        }

        return FaceClipData(
            id = clipId,
            label = label,
            frames = scaledFrames,
            calibration = calibration,
            width = width,
            height = height,
        )
    }

    /**
     * Scales a live actor's raw expression vector relative to their 3-second calm baseline
     * using practical peak amplitudes so live expressions map cleanly onto 0..100 (or -100..100).
     */
    fun scaleLiveRelativeToCalm(
        raw: RawExpressionVector,
        calm: RawExpressionVector,
    ): ScaledExpressionVector {
        fun up(value: Float, base: Float, peakDelta: Float): Float =
            ((value - base) / peakDelta * 100f).coerceIn(0f, 100f)

        val turnDelta = raw.turnDeg - calm.turnDeg
        val turn = (turnDelta / 28f * 100f).coerceIn(-100f, 100f)

        return ScaledExpressionVector(
            smile = up(raw.smile, calm.smile, 0.55f),
            mouth = up(raw.mouth, calm.mouth, 0.60f),
            oo = up(raw.oo, calm.oo, 0.55f),
            brows = up(raw.brows, calm.brows, 0.40f),
            blink = up(raw.blink, calm.blink, 0.65f),
            turn = turn,
            frown = up(raw.frown, calm.frown, 0.45f),
        )
    }

    fun averageRaw(samples: List<RawExpressionVector>): RawExpressionVector {
        if (samples.isEmpty()) return RawExpressionVector()
        return RawExpressionVector(
            smile = median(samples.map { it.smile }),
            mouth = median(samples.map { it.mouth }),
            oo = median(samples.map { it.oo }),
            brows = median(samples.map { it.brows }),
            blink = median(samples.map { it.blink }),
            turnDeg = median(samples.map { it.turnDeg }),
            pitchDeg = median(samples.map { it.pitchDeg }),
            rollDeg = median(samples.map { it.rollDeg }),
            frown = median(samples.map { it.frown }),
        )
    }

    internal fun median(values: List<Float>): Float {
        if (values.isEmpty()) return 0f
        val sorted = values.sorted()
        val mid = sorted.size / 2
        return if (sorted.size % 2 == 0) {
            (sorted[mid - 1] + sorted[mid]) * 0.5f
        } else {
            sorted[mid]
        }
    }

    internal fun percentile(values: List<Float>, p: Float): Float {
        if (values.isEmpty()) return 0f
        val sorted = values.sorted()
        val pos = (p.coerceIn(0f, 1f) * (sorted.size - 1))
        val lo = floor(pos).toInt().coerceIn(0, sorted.lastIndex)
        val hi = ceil(pos).toInt().coerceIn(0, sorted.lastIndex)
        val frac = pos - lo
        return sorted[lo] + (sorted[hi] - sorted[lo]) * frac
    }
}

/**
 * Selects the single best real frame from a clip without blending or warping.
 * If the target frame is nearby, walks there frame by frame; if far, cuts immediately.
 */
object FaceFrameMatcher {
    const val WALK_MAX_FRAME_DISTANCE = 10

    /**
     * Drag matching: active slider counts most, others stay calm (target 0),
     * frown stays low, and head pose stays close to the last displayed frame.
     */
    fun findBestFrameForDrag(
        clip: FaceClipData,
        primary: FaceExpression,
        targetValue: Float,
        lastFrameIndex: Int,
    ): Int {
        if (clip.frames.isEmpty()) return 0
        val lastFrame = clip.frameAt(lastFrameIndex) ?: clip.frames.first()
        var bestIdx = clip.calibration.calmFrameIndex.coerceIn(0, clip.frames.lastIndex)
        var bestCost = Float.POSITIVE_INFINITY

        for (frame in clip.frames) {
            var cost = 0f
            for (expr in FaceExpression.entries) {
                val actual = frame.scaled.valueFor(expr)
                val target = if (expr == primary) targetValue else 0f
                val weight = if (expr == primary) 5.0f else 1.1f
                val diff = abs(actual - target)
                cost += weight * diff * diff
            }

            // Discourage angry/frowning frames when matching drag expressions.
            cost += 0.35f * frame.scaled.frown * frame.scaled.frown

            // Keep head close to the last displayed frame.
            val yawWeight = if (primary == FaceExpression.TURN) 1.5f else 14f
            val yawDiff = abs(frame.raw.turnDeg - lastFrame.raw.turnDeg)
            val pitchDiff = abs(frame.raw.pitchDeg - lastFrame.raw.pitchDeg)
            val rollDiff = abs(frame.raw.rollDeg - lastFrame.raw.rollDeg)
            cost += yawWeight * yawDiff + 8f * pitchDiff + 5f * rollDiff

            // Small tie-breaker toward nearby frames to prevent jitter.
            cost += min(abs(frame.index - lastFrame.index), 40) * 1.2f

            if (cost < bestCost) {
                bestCost = cost
                bestIdx = frame.index
            }
        }
        return bestIdx
    }

    /**
     * Live Act and second-face matching: matches all six scaled expressions simultaneously
     * with head-pose and temporal continuity.
     */
    fun findBestFrameForExpression(
        clip: FaceClipData,
        target: ScaledExpressionVector,
        lastFrameIndex: Int,
    ): Int {
        if (clip.frames.isEmpty()) return 0
        val lastFrame = clip.frameAt(lastFrameIndex) ?: clip.frames.first()
        var bestIdx = clip.calibration.calmFrameIndex.coerceIn(0, clip.frames.lastIndex)
        var bestCost = Float.POSITIVE_INFINITY

        for (frame in clip.frames) {
            val dSmile = frame.scaled.smile - target.smile
            val dMouth = frame.scaled.mouth - target.mouth
            val dOo = frame.scaled.oo - target.oo
            val dBrows = frame.scaled.brows - target.brows
            val dBlink = frame.scaled.blink - target.blink
            val dTurn = frame.scaled.turn - target.turn
            val dFrown = frame.scaled.frown - target.frown

            var cost = 1.6f * dSmile * dSmile +
                1.7f * dMouth * dMouth +
                1.4f * dOo * dOo +
                1.3f * dBrows * dBrows +
                1.3f * dBlink * dBlink +
                1.5f * dTurn * dTurn +
                0.4f * dFrown * dFrown

            val pitchDiff = abs(frame.raw.pitchDeg - lastFrame.raw.pitchDeg)
            val rollDiff = abs(frame.raw.rollDeg - lastFrame.raw.rollDeg)
            cost += 5f * pitchDiff + 4f * rollDiff
            cost += min(abs(frame.index - lastFrame.index), 30) * 2.0f

            if (cost < bestCost) {
                bestCost = cost
                bestIdx = frame.index
            }
        }
        return bestIdx
    }

    /**
     * Computes the next frame index to display:
     * walks one frame at a time if within WALK_MAX_FRAME_DISTANCE, otherwise cuts immediately.
     */
    fun stepToward(
        currentIndex: Int,
        targetIndex: Int,
        maxDistance: Int = WALK_MAX_FRAME_DISTANCE,
    ): Int {
        val diff = targetIndex - currentIndex
        if (diff == 0) return currentIndex
        return if (abs(diff) <= maxDistance) {
            currentIndex + diff.sign
        } else {
            targetIndex
        }
    }

    /**
     * Returns whether stepping from currentIndex to targetIndex will walk or cut.
     */
    fun isWalkTransition(
        currentIndex: Int,
        targetIndex: Int,
        maxDistance: Int = WALK_MAX_FRAME_DISTANCE,
    ): Boolean {
        val dist = abs(targetIndex - currentIndex)
        return dist in 1..maxDistance
    }
}
