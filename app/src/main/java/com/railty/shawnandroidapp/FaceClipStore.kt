package com.railty.shawnandroidapp

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import java.io.File
import java.io.FileOutputStream
import java.util.Locale

/**
 * Stores every captured face frame as a real JPEG file on disk and maintains a bounded
 * in-memory LRU cache of decoded Bitmaps so scrubbing sliders and scrolling the frame
 * wall stay fast without exhausting heap memory.
 */
class FaceClipStore(context: Context) {
    private val rootDir = File(context.applicationContext.cacheDir, "face_clips").apply {
        mkdirs()
    }

    private val bitmapCache = object : LruCache<String, Bitmap>(24 * 1024) { // 24 MB
        override fun sizeOf(key: String, value: Bitmap): Int =
            (value.byteCount / 1024).coerceAtLeast(1)
    }

    private val thumbCache = object : LruCache<String, Bitmap>(8 * 1024) { // 8 MB
        override fun sizeOf(key: String, value: Bitmap): Int =
            (value.byteCount / 1024).coerceAtLeast(1)
    }

    fun prepareClipDir(clipId: String): File {
        val dir = File(rootDir, clipId)
        if (dir.exists()) {
            dir.listFiles()?.forEach { it.delete() }
        }
        dir.mkdirs()
        evictClip(clipId)
        return dir
    }

    fun saveFrame(
        clipDir: File,
        index: Int,
        bitmap: Bitmap,
        quality: Int = 88,
    ): File {
        val name = String.format(Locale.US, "frame_%04d.jpg", index)
        val file = File(clipDir, name)
        FileOutputStream(file).use { out ->
            bitmap.compress(Bitmap.CompressFormat.JPEG, quality, out)
        }
        return file
    }

    fun loadBitmap(path: String): Bitmap? {
        bitmapCache.get(path)?.let { if (!it.isRecycled) return it }
        val file = File(path)
        if (!file.exists()) return null
        val decoded = BitmapFactory.decodeFile(path) ?: return null
        bitmapCache.put(path, decoded)
        return decoded
    }

    fun loadThumbnail(path: String, maxSize: Int = 140): Bitmap? {
        val key = "$path@$maxSize"
        thumbCache.get(key)?.let { if (!it.isRecycled) return it }
        val file = File(path)
        if (!file.exists()) return null

        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(path, bounds)
        val largest = maxOf(bounds.outWidth, bounds.outHeight).coerceAtLeast(1)
        var sample = 1
        while (largest / (sample * 2) >= maxSize) {
            sample *= 2
        }
        val opts = BitmapFactory.Options().apply { inSampleSize = sample }
        val decoded = BitmapFactory.decodeFile(path, opts) ?: return null
        thumbCache.put(key, decoded)
        return decoded
    }

    fun evictClip(clipId: String) {
        val prefix = File(rootDir, clipId).absolutePath
        bitmapCache.snapshot().keys
            .filter { it.startsWith(prefix) }
            .forEach { bitmapCache.remove(it) }
        thumbCache.snapshot().keys
            .filter { it.startsWith(prefix) }
            .forEach { thumbCache.remove(it) }
    }

    fun clearClip(clipId: String) {
        evictClip(clipId)
        val dir = File(rootDir, clipId)
        if (dir.exists()) {
            dir.deleteRecursively()
        }
    }
}
