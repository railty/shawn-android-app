package com.example.test1

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

class DriveSyncTest {
    @Test
    fun sanitizeDriveFileName_normalizesUnsafeAndExtensionlessNames() {
        assertEquals(
            "my_tone.wav",
            sanitizeDriveFileName("my_tone", "fallback.wav"),
        )
        assertEquals(
            "clip_1.wav",
            sanitizeDriveFileName("../../clip:1.wav", "fallback.wav"),
        )
        assertEquals(
            "fallback.wav",
            sanitizeDriveFileName("...", "fallback.wav"),
        )
        assertEquals(
            "meeting_note.WAV",
            sanitizeDriveFileName("meeting_note.WAV", "fallback.wav"),
        )
    }

    @Test
    fun resolveUniqueLocalFileName_avoidsOverwritingExistingFile() {
        val tempDir = Files.createTempDirectory("drive_sync_unique").toFile()
        try {
            File(tempDir, "sample.wav").writeBytes(byteArrayOf(1, 2))
            File(tempDir, "sample_1.wav").writeBytes(byteArrayOf(3, 4))

            assertEquals(
                "sample_2.wav",
                resolveUniqueLocalFileName(tempDir, "sample.wav", "old.wav"),
            )
            assertEquals(
                "sample.wav",
                resolveUniqueLocalFileName(tempDir, "sample.wav", "sample.wav"),
            )
        } finally {
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun applyRemoteChanges_renamesAndDeletesLocalFilesAndTracksFolderRemoval() {
        val tempDir = Files.createTempDirectory("drive_sync_changes").toFile()
        try {
            val fileToRename = File(tempDir, "recording_1.wav").apply {
                writeBytes(byteArrayOf(1, 2, 3, 4))
            }
            val fileToDelete = File(tempDir, "recording_2.wav").apply {
                writeBytes(byteArrayOf(5, 6, 7, 8))
            }
            val untouchedFile = File(tempDir, "recording_3.wav").apply {
                writeBytes(byteArrayOf(9, 10))
            }

            val initial = DriveSyncMetadata(
                isConnected = true,
                folderId = "folder_1",
                startPageToken = "token_1",
                filesByDriveId = mapOf(
                    "d1" to SyncedFileEntry("d1", fileToRename.name),
                    "d2" to SyncedFileEntry("d2", fileToDelete.name),
                ),
            )

            val changes = DriveChangesResult(
                changes = listOf(
                    DriveChange(
                        fileId = "d1",
                        removed = false,
                        file = DriveFileInfo(
                            id = "d1",
                            name = "voice_test",
                            trashed = false,
                            modifiedTime = "2026-12-20T01:00:00Z",
                            sizeBytes = 4L,
                        ),
                    ),
                    DriveChange(
                        fileId = "d2",
                        removed = false,
                        file = DriveFileInfo(
                            id = "d2",
                            name = "recording_2.wav",
                            trashed = true,
                        ),
                    ),
                    DriveChange(
                        fileId = "folder_1",
                        removed = true,
                        file = null,
                    ),
                ),
                newStartPageToken = "token_2",
            )

            val summary = applyRemoteChanges(tempDir, initial, changes)

            assertEquals(1, summary.renamedCount)
            assertEquals(1, summary.deletedCount)
            assertNull(summary.updatedMetadata.folderId)
            assertEquals("token_2", summary.updatedMetadata.startPageToken)

            assertFalse(fileToRename.exists())
            assertTrue(File(tempDir, "voice_test.wav").exists())
            assertEquals("voice_test.wav", summary.updatedMetadata.filesByDriveId["d1"]?.localFileName)

            assertFalse(fileToDelete.exists())
            assertNull(summary.updatedMetadata.filesByDriveId["d2"])

            assertTrue(untouchedFile.exists())
        } finally {
            tempDir.deleteRecursively()
        }
    }
}
