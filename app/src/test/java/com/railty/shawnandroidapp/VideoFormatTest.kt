package com.railty.shawnandroidapp

import org.junit.Assert.assertEquals
import org.junit.Test

class VideoFormatTest {
    @Test
    fun formatDurationClock_formatsMinutesAndHours() {
        assertEquals("00:00", formatDurationClock(0L))
        assertEquals("00:00", formatDurationClock(-500L))
        assertEquals("00:12", formatDurationClock(12_400L))
        assertEquals("01:15", formatDurationClock(75_000L))
        assertEquals("1:01:05", formatDurationClock(3_665_000L))
    }

    @Test
    fun formatResolution_handlesValidAndMissingDimensions() {
        assertEquals("1280x720", formatResolution(1280, 720))
        assertEquals("", formatResolution(0, 720))
        assertEquals("", formatResolution(1280, 0))
    }

    @Test
    fun formatVideoDisplayName_formatsGeneratedNamesAndKeepsRenamedOnes() {
        assertEquals(
            "Dec 19, 21:30:00",
            formatVideoDisplayName("video_20261219_213000_000.mp4"),
        )
        assertEquals(
            "Dec 19, 21:30:00",
            formatVideoDisplayName("video_20261219_213000_000_2.mp4"),
        )
        assertEquals(
            "demo_video.mp4",
            formatVideoDisplayName("demo_video.mp4"),
        )
    }

    @Test
    fun computeDisplayAspectRatio_handlesRotationAndFallbacks() {
        assertEquals(9f / 16f, computeDisplayAspectRatio(1280, 720, rotationDegrees = 90), 0.001f)
        assertEquals(9f / 16f, computeDisplayAspectRatio(1280, 720, rotationDegrees = 270), 0.001f)
        assertEquals(16f / 9f, computeDisplayAspectRatio(1280, 720, rotationDegrees = 0), 0.001f)
        assertEquals(16f / 9f, computeDisplayAspectRatio(1280, 720, rotationDegrees = 180), 0.001f)
        assertEquals(9f / 16f, computeDisplayAspectRatio(720, 1280, rotationDegrees = 0), 0.001f)
        assertEquals(
            DEFAULT_PORTRAIT_VIDEO_ASPECT_RATIO,
            computeDisplayAspectRatio(0, 720, rotationDegrees = 90),
            0.001f,
        )
    }
}
