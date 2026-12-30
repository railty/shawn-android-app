package com.railty.shawnandroidapp

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

class WavWriterTest {
    @Test
    fun writePcm16MonoWav_writesValidHeaderAndSamples() {
        val sampleRate = 44100
        val samples = shortArrayOf(0, 1000, -1000, Short.MAX_VALUE, Short.MIN_VALUE)
        val output = ByteArrayOutputStream()

        writePcm16MonoWav(output, samples, sampleRate)
        val bytes = output.toByteArray()
        val dataSize = samples.size * 2

        assertEquals(44 + dataSize, bytes.size)

        val buffer = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        assertEquals("RIFF", String(bytes, 0, 4, Charsets.US_ASCII))
        assertEquals(36 + dataSize, buffer.getInt(4))
        assertEquals("WAVE", String(bytes, 8, 4, Charsets.US_ASCII))
        assertEquals("fmt ", String(bytes, 12, 4, Charsets.US_ASCII))
        assertEquals(16, buffer.getInt(16)) // PCM subchunk size
        assertEquals(1, buffer.getShort(20).toInt()) // PCM audio format
        assertEquals(1, buffer.getShort(22).toInt()) // mono
        assertEquals(sampleRate, buffer.getInt(24))
        assertEquals(sampleRate * 2, buffer.getInt(28)) // byte rate
        assertEquals(2, buffer.getShort(32).toInt()) // block align
        assertEquals(16, buffer.getShort(34).toInt()) // bits per sample
        assertEquals("data", String(bytes, 36, 4, Charsets.US_ASCII))
        assertEquals(dataSize, buffer.getInt(40))

        buffer.position(44)
        for (expected in samples) {
            assertEquals(expected, buffer.short)
        }
    }

    @Test
    fun writePcm16MonoWav_handlesMultipleChunks() {
        val sampleRate = 16000
        val samples = ShortArray(5000) { i -> (i - 2500).toShort() }
        val output = ByteArrayOutputStream()

        writePcm16MonoWav(output, samples, sampleRate)
        val bytes = output.toByteArray()

        assertEquals(44 + samples.size * 2, bytes.size)
        val buffer = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        buffer.position(44)
        for (expected in samples) {
            assertEquals(expected, buffer.short)
        }
    }

    @Test
    fun readPcm16MonoWav_andMetadata_roundTrip() {
        val sampleRate = 44100
        val samples = shortArrayOf(0, 500, -1234, 12345, Short.MIN_VALUE, Short.MAX_VALUE)
        val output = ByteArrayOutputStream()
        writePcm16MonoWav(output, samples, sampleRate)
        val bytes = output.toByteArray()

        val metadata = readWavMetadata(ByteArrayInputStream(bytes))
        assertNotNull(metadata)
        assertEquals(sampleRate, metadata!!.sampleRate)
        assertEquals(samples.size * 2, metadata.dataSizeBytes)
        assertEquals(samples.size.toFloat() / sampleRate, metadata.durationSec, 1e-6f)

        val audio = readPcm16MonoWav(ByteArrayInputStream(bytes))
        assertNotNull(audio)
        assertEquals(sampleRate, audio!!.sampleRate)
        assertArrayEquals(samples, audio.samples)
    }

    @Test
    fun readWavMetadata_rejectsInvalidHeader() {
        val invalid = "not a wav file".toByteArray(Charsets.US_ASCII)
        assertNull(readWavMetadata(ByteArrayInputStream(invalid)))
        assertNull(readPcm16MonoWav(ByteArrayInputStream(invalid)))
    }
}
