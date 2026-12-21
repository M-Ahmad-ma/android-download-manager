package com.example.myapplication

import com.example.myapplication.media.describeBytesForLog
import com.example.myapplication.media.looksLikeTextOrHtml
import com.example.myapplication.media.sniffMedia
import com.example.myapplication.resolver.MediaKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MediaSnifferTest {
    private fun bytes(vararg values: Int) = ByteArray(values.size) { values[it].toByte() }
    private fun ascii(value: String) = value.toByteArray(Charsets.US_ASCII)

    @Test
    fun detectsJpegAndPng() {
        val jpeg = bytes(0xFF, 0xD8, 0xFF, 0xE0, 0x00, 0x10)
        val detectedJpeg = sniffMedia(jpeg, "image/jpeg")
        assertEquals(MediaKind.IMAGE, detectedJpeg?.kind)
        assertEquals("jpg", detectedJpeg?.extension)

        val png = bytes(0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A, 0x00)
        val detectedPng = sniffMedia(png, "application/octet-stream")
        assertEquals("png", detectedPng?.extension)
        assertEquals("image/png", detectedPng?.mimeType)
    }

    @Test
    fun detectsWebpAndGif() {
        val webp = ascii("RIFF") + bytes(0x10, 0, 0, 0) + ascii("WEBP") + bytes(0, 0)
        assertEquals("webp", sniffMedia(webp, null)?.extension)
        val gif = ascii("GIF89a") + bytes(0, 0, 0)
        assertEquals("gif", sniffMedia(gif, null)?.extension)
    }

    @Test
    fun detectsMp4WebmAndAvif() {
        val mp4 = bytes(0, 0, 0, 0x18) + ascii("ftypisom") + bytes(0, 0, 2, 0) + ascii("isommp42")
        val detectedMp4 = sniffMedia(mp4, "video/mp4")
        assertEquals(MediaKind.VIDEO, detectedMp4?.kind)
        assertEquals("mp4", detectedMp4?.extension)
        assertEquals("video/mp4", detectedMp4?.mimeType)

        val webm = bytes(0x1A, 0x45, 0xDF, 0xA3) + ascii("....webm....")
        val detectedWebm = sniffMedia(webm, "video/webm")
        assertEquals(MediaKind.VIDEO, detectedWebm?.kind)
        assertEquals("webm", detectedWebm?.extension)

        val avif = bytes(0, 0, 0, 0x1C) + ascii("ftypavif") + bytes(0, 0, 0, 0) + ascii("avifmif1")
        val detectedAvif = sniffMedia(avif, "image/avif")
        assertEquals(MediaKind.IMAGE, detectedAvif?.kind)
        assertEquals("avif", detectedAvif?.extension)
    }

    @Test
    fun rejectsHtmlErrorPagesAndNonMedia() {
        val html = ascii("<!DOCTYPE html><html><body>Login required</body></html>")
        assertNull(sniffMedia(html, "text/html"))
        assertTrue(looksLikeTextOrHtml(html, "text/html"))
        assertTrue(looksLikeTextOrHtml(html, "application/octet-stream"))
        assertFalse(looksLikeTextOrHtml(bytes(0xFF, 0xD8, 0xFF), "image/jpeg"))
        assertTrue(describeBytesForLog(html).startsWith("3c 21 44 4f"))
    }
}
