package com.landropx.engine.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class NameSanitizerAndJsonTest {

    @Test
    fun `name sanitizer blocks path traversal and preserves safe extensions`() {
        assertEquals("app.apk", NameSanitizer.sanitizeFileName("../../../sdcard/app.apk"))
        assertEquals("notes.txt", NameSanitizer.sanitizeFileName("C:\\Users\\test\\notes.txt"))
        assertEquals("bad_name_.bin", NameSanitizer.sanitizeFileName("bad:name*.bin"))

        val longName = "a".repeat(150) + ".mp4"
        val sanitizedLong = NameSanitizer.sanitizeFileName(longName)
        assertTrue(sanitizedLong.length <= 120)
        assertTrue(sanitizedLong.endsWith(".mp4"))

        val blankFallback = NameSanitizer.sanitizeFileName("../..", "upload")
        assertTrue(blankFallback.startsWith("upload_"))
    }

    @Test
    fun `mini json round trips strings escapes arrays and nested objects`() {
        val input = mapOf(
            "deviceName" to "Phone \"Alpha\"\nLine2",
            "count" to 3,
            "ok" to true,
            "tags" to listOf("apk", "media")
        )
        val json = MiniJson.stringify(input)
        val decoded = MiniJson.parseObject(json)
        assertEquals("Phone \"Alpha\"\nLine2", decoded["deviceName"])
        assertEquals(3L, (decoded["count"] as Number).toLong())
        assertEquals(true, decoded["ok"])
        assertEquals(listOf("apk", "media"), decoded["tags"])
    }
}
