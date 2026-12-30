package com.railty.shawnandroidapp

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

    @Test
    fun sanitizeAndResolveVideoFileName_handlesMp4Extension() {
        assertEquals(
            "vacation_clip.mp4",
            sanitizeDriveFileName("vacation_clip", "fallback.mp4", ".mp4"),
        )
        assertEquals(
            "clip_1.mp4",
            sanitizeDriveFileName("../clip:1.mp4", "fallback.mp4", ".mp4"),
        )
        assertEquals(
            "demo.MP4",
            sanitizeDriveFileName("demo.MP4", "fallback.mp4", ".mp4"),
        )

        val tempDir = Files.createTempDirectory("drive_sync_video_unique").toFile()
        try {
            File(tempDir, "clip.mp4").writeBytes(byteArrayOf(1, 2))
            File(tempDir, "clip_1.mp4").writeBytes(byteArrayOf(3, 4))
            assertEquals(
                "clip_2.mp4",
                resolveUniqueLocalFileName(tempDir, "clip.mp4", "old.mp4", ".mp4"),
            )
        } finally {
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun applyRemoteChanges_routesAudioAndVideoToSeparateDirectories() {
        val recordingsDir = Files.createTempDirectory("drive_sync_audio_dir").toFile()
        val videosDir = Files.createTempDirectory("drive_sync_video_dir").toFile()
        try {
            val audioFile = File(recordingsDir, "recording_1.wav").apply {
                writeBytes(byteArrayOf(1, 2))
            }
            val videoToRename = File(videosDir, "video_1.mp4").apply {
                writeBytes(byteArrayOf(3, 4, 5))
            }
            val videoToDelete = File(videosDir, "video_2.mp4").apply {
                writeBytes(byteArrayOf(6, 7))
            }

            val initial = DriveSyncMetadata(
                isConnected = true,
                folderId = "folder_1",
                startPageToken = "token_1",
                filesByDriveId = mapOf(
                    "a1" to SyncedFileEntry("a1", audioFile.name, mediaType = SyncMediaType.AUDIO),
                    "v1" to SyncedFileEntry("v1", videoToRename.name, mediaType = SyncMediaType.VIDEO),
                    "v2" to SyncedFileEntry("v2", videoToDelete.name, mediaType = SyncMediaType.VIDEO),
                ),
            )

            val changes = DriveChangesResult(
                changes = listOf(
                    DriveChange(
                        fileId = "a1",
                        removed = false,
                        file = DriveFileInfo(id = "a1", name = "voice_clip", trashed = false),
                    ),
                    DriveChange(
                        fileId = "v1",
                        removed = false,
                        file = DriveFileInfo(id = "v1", name = "demo_video", trashed = false),
                    ),
                    DriveChange(
                        fileId = "v2",
                        removed = true,
                        file = null,
                    ),
                ),
                newStartPageToken = "token_2",
            )

            val summary = applyRemoteChanges(
                recordingsDir = recordingsDir,
                metadata = initial,
                changesResult = changes,
                videosDir = videosDir,
            )

            assertEquals(2, summary.renamedCount)
            assertEquals(1, summary.deletedCount)
            assertTrue(File(recordingsDir, "voice_clip.wav").exists())
            assertTrue(File(videosDir, "demo_video.mp4").exists())
            assertFalse(videoToDelete.exists())
            assertNull(summary.updatedMetadata.filesByDriveId["v2"])
            assertEquals(
                SyncMediaType.VIDEO,
                summary.updatedMetadata.filesByDriveId["v1"]?.mediaType,
            )
            assertEquals(
                SyncMediaType.AUDIO,
                summary.updatedMetadata.filesByDriveId["a1"]?.mediaType,
            )
        } finally {
            recordingsDir.deleteRecursively()
            videosDir.deleteRecursively()
        }
    }

    @Test
    fun parseSyncMediaType_defaultsLegacyOrUnknownToAudio() {
        assertEquals(SyncMediaType.AUDIO, parseSyncMediaType(null))
        assertEquals(SyncMediaType.AUDIO, parseSyncMediaType(""))
        assertEquals(SyncMediaType.AUDIO, parseSyncMediaType("UNKNOWN"))
        assertEquals(SyncMediaType.AUDIO, parseSyncMediaType("AUDIO"))
        assertEquals(SyncMediaType.VIDEO, parseSyncMediaType("VIDEO"))
        assertEquals(SyncMediaType.PHOTO, parseSyncMediaType("PHOTO"))
    }

    @Test
    fun applyRemoteChanges_routesPhotoRenameAndDeleteToPhotosDir() {
        val recordingsDir = kotlin.io.path.createTempDirectory("drive_audio_test").toFile()
        val videosDir = kotlin.io.path.createTempDirectory("drive_video_test").toFile()
        val photosDir = kotlin.io.path.createTempDirectory("drive_photo_test").toFile()
        try {
            val photoToRename = File(photosDir, "photo_1.jpg").apply { writeBytes(byteArrayOf(1, 2, 3)) }
            val photoToDelete = File(photosDir, "photo_2.jpg").apply { writeBytes(byteArrayOf(4, 5, 6)) }

            val initial = DriveSyncMetadata(
                isConnected = true,
                folderId = "folder_1",
                startPageToken = "token_1",
                filesByDriveId = mapOf(
                    "p1" to SyncedFileEntry("p1", photoToRename.name, mediaType = SyncMediaType.PHOTO),
                    "p2" to SyncedFileEntry("p2", photoToDelete.name, mediaType = SyncMediaType.PHOTO),
                ),
            )

            val changes = DriveChangesResult(
                changes = listOf(
                    DriveChange(
                        fileId = "p1",
                        removed = false,
                        file = DriveFileInfo(id = "p1", name = "sunset", trashed = false),
                    ),
                    DriveChange(
                        fileId = "p2",
                        removed = true,
                        file = null,
                    ),
                ),
                newStartPageToken = "token_2",
            )

            val summary = applyRemoteChanges(
                recordingsDir = recordingsDir,
                metadata = initial,
                changesResult = changes,
                videosDir = videosDir,
                photosDir = photosDir,
            )

            assertEquals(1, summary.renamedCount)
            assertEquals(1, summary.deletedCount)
            assertTrue(File(photosDir, "sunset.jpg").exists())
            assertFalse(photoToDelete.exists())
            assertNull(summary.updatedMetadata.filesByDriveId["p2"])
            assertEquals(
                SyncMediaType.PHOTO,
                summary.updatedMetadata.filesByDriveId["p1"]?.mediaType,
            )
        } finally {
            recordingsDir.deleteRecursively()
            videosDir.deleteRecursively()
            photosDir.deleteRecursively()
        }
    }
}
