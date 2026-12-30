package com.railty.shawnandroidapp

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AppUpdateCheckerTest {
    @Test
    fun isNewerVersion_detectsPatchMinorMajorUpgrades() {
        assertTrue(isNewerVersion("1.0.2", "1.0.1"))
        assertTrue(isNewerVersion("v1.0.2", "1.0"))
        assertTrue(isNewerVersion("1.1.0", "1.0.9"))
        assertTrue(isNewerVersion("2.0", "1.9.9"))
    }

    @Test
    fun isNewerVersion_returnsFalseForSameOrOlder() {
        assertFalse(isNewerVersion("1.0.1", "1.0.1"))
        assertFalse(isNewerVersion("v1.0", "1.0.0"))
        assertFalse(isNewerVersion("1.0.1", "1.0.2"))
        assertFalse(isNewerVersion("", "1.0.0"))
        assertFalse(isNewerVersion("1.0.0", ""))
    }
}
