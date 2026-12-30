package com.railty.shawnandroidapp

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FaceExpressionTest {

    private fun frame(
        index: Int,
        smile: Float = 0.02f,
        mouth: Float = 0.02f,
        oo: Float = 0.02f,
        brows: Float = 0.02f,
        blink: Float = 0.02f,
        turnDeg: Float = 0f,
        frown: Float = 0.01f,
    ) = FaceFrameRecord(
        index = index,
        timestampMs = index * 50L,
        imagePath = "/tmp/frame_$index.jpg",
        raw = RawExpressionVector(
            smile = smile,
            mouth = mouth,
            oo = oo,
            brows = brows,
            blink = blink,
            turnDeg = turnDeg,
            frown = frown,
        ),
    )

    @Test
    fun calibrateClip_excludesAngryFrownFrameFromCalmBaseline() {
        val frames = listOf(
            frame(0, frown = 0.85f), // Angry neutral — must NOT be calm
            frame(1, frown = 0.70f),
            frame(2, frown = 0.01f), // True calm face
            frame(3, frown = 0.02f),
            frame(4, smile = 0.80f),
            frame(5, mouth = 0.85f),
            frame(6, oo = 0.75f),
            frame(7, brows = 0.65f),
            frame(8, blink = 0.90f),
            frame(9, turnDeg = -28f),
            frame(10, turnDeg = 28f),
        )

        val clip = ExpressionCalibrator.calibrateClip(
            clipId = "test",
            label = "Test",
            rawFrames = frames,
            width = 320,
            height = 400,
        )

        assertEquals(2, clip.calibration.calmFrameIndex)
        assertTrue(clip.calibration.calmRaw.frown < 0.1f)
        FaceExpression.entries.forEach { expr ->
            assertTrue("Expected $expr to be available", clip.calibration.isAvailable(expr))
        }
    }

    @Test
    fun calibrateClip_marksMissingExpressionsUnavailableWithHint() {
        val frames = listOf(
            frame(0, smile = 0.02f, mouth = 0.02f),
            frame(1, smile = 0.04f, mouth = 0.03f),
            frame(2, smile = 0.75f, mouth = 0.04f), // Only smile was filmed
        )

        val clip = ExpressionCalibrator.calibrateClip(
            clipId = "partial",
            label = "Partial",
            rawFrames = frames,
            width = 320,
            height = 400,
        )

        assertTrue(clip.calibration.isAvailable(FaceExpression.SMILE))
        assertFalse(clip.calibration.isAvailable(FaceExpression.MOUTH))
        assertFalse(clip.calibration.isAvailable(FaceExpression.OO))
        assertFalse(clip.calibration.isAvailable(FaceExpression.BROWS))
        assertFalse(clip.calibration.isAvailable(FaceExpression.BLINK))
        assertFalse(clip.calibration.isAvailable(FaceExpression.TURN))
        assertTrue(clip.calibration.hintFor(FaceExpression.OO)?.isNotBlank() == true)
    }

    @Test
    fun calibrateClip_scalesCalmNearZeroAndStrongestNearHundred() {
        val frames = listOf(
            frame(0, smile = 0.02f),
            frame(1, smile = 0.02f),
            frame(2, smile = 0.42f),
            frame(3, smile = 0.82f),
        )

        val clip = ExpressionCalibrator.calibrateClip(
            clipId = "scale",
            label = "Scale",
            rawFrames = frames,
            width = 320,
            height = 400,
        )

        assertTrue(clip.frames[0].scaled.smile < 5f)
        assertTrue(clip.frames[3].scaled.smile > 95f)
    }

    @Test
    fun findBestFrameForDrag_prefersMatchingPrimaryWhileKeepingOthersCalmAndHeadClose() {
        val frames = listOf(
            frame(0, smile = 0.02f, mouth = 0.02f, turnDeg = 0f),
            frame(1, smile = 0.80f, mouth = 0.85f, turnDeg = 0f), // Smile + mouth open
            frame(2, smile = 0.80f, mouth = 0.02f, turnDeg = 25f), // Smile + turned head
            frame(3, smile = 0.80f, mouth = 0.02f, turnDeg = 1f), // Clean smile, head close
        )

        val clip = ExpressionCalibrator.calibrateClip(
            clipId = "drag",
            label = "Drag",
            rawFrames = frames,
            width = 320,
            height = 400,
        )

        val picked = FaceFrameMatcher.findBestFrameForDrag(
            clip = clip,
            primary = FaceExpression.SMILE,
            targetValue = 100f,
            lastFrameIndex = 0,
        )
        assertEquals(3, picked)
    }

    @Test
    fun stepToward_walksWhenNearAndCutsWhenFar() {
        // Near: walks one frame at a time
        assertEquals(11, FaceFrameMatcher.stepToward(currentIndex = 10, targetIndex = 15))
        assertEquals(9, FaceFrameMatcher.stepToward(currentIndex = 10, targetIndex = 5))
        assertTrue(FaceFrameMatcher.isWalkTransition(currentIndex = 10, targetIndex = 18))

        // Far: cuts straight to target
        assertEquals(35, FaceFrameMatcher.stepToward(currentIndex = 10, targetIndex = 35))
        assertFalse(FaceFrameMatcher.isWalkTransition(currentIndex = 10, targetIndex = 35))
    }

    @Test
    fun sortedFramesFor_ordersCalmFirstAndStrongestLast() {
        val frames = listOf(
            frame(0, smile = 0.80f),
            frame(1, smile = 0.02f),
            frame(2, smile = 0.40f),
        )
        val clip = ExpressionCalibrator.calibrateClip(
            clipId = "wall",
            label = "Wall",
            rawFrames = frames,
            width = 320,
            height = 400,
        )

        val sorted = clip.sortedFramesFor(FaceExpression.SMILE)
        assertEquals(listOf(1, 2, 0), sorted.map { it.index })
    }

    @Test
    fun filmSchedule_startsAndEndsWithCalmAcross20Seconds() {
        assertEquals(20_000L, FilmSchedule.TOTAL_DURATION_MS)
        assertEquals("Calm face", FilmSchedule.promptAt(0L).label)
        assertEquals("Smile big", FilmSchedule.promptAt(2_500L).label)
        assertEquals("Mouth open", FilmSchedule.promptAt(5_000L).label)
        assertEquals("Say \"oo\"", FilmSchedule.promptAt(8_000L).label)
        assertEquals("Brows up", FilmSchedule.promptAt(10_500L).label)
        assertEquals("Blink", FilmSchedule.promptAt(13_000L).label)
        assertEquals("Turn left", FilmSchedule.promptAt(15_000L).label)
        assertEquals("Turn right", FilmSchedule.promptAt(17_000L).label)
        assertEquals("Calm face", FilmSchedule.promptAt(19_500L).label)
    }

    @Test
    fun blendshapeExtractor_computesExpectedMetrics() {
        val raw = BlendshapeExtractor.extract(
            blendshapes = mapOf(
                "mouthSmileLeft" to 0.6f,
                "mouthSmileRight" to 0.8f,
                "jawOpen" to 0.5f,
                "mouthPucker" to 0.4f,
                "mouthFunnel" to 0.2f,
                "browInnerUp" to 0.6f,
                "browOuterUpLeft" to 0.4f,
                "browOuterUpRight" to 0.4f,
                "eyeBlinkLeft" to 0.9f,
                "eyeBlinkRight" to 0.7f,
                "browDownLeft" to 0.5f,
                "browDownRight" to 0.5f,
                "mouthFrownLeft" to 0.2f,
                "mouthFrownRight" to 0.2f,
            ),
        )
        assertEquals(0.7f, raw.smile, 0.001f)
        assertEquals(0.5f, raw.mouth, 0.001f)
        assertEquals(0.34f, raw.oo, 0.001f)
        assertEquals(0.5f, raw.brows, 0.001f)
        assertEquals(0.8f, raw.blink, 0.001f)
        assertEquals(0.38f, raw.frown, 0.001f)
    }
}
