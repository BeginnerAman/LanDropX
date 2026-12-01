package com.landropx.app.core.storage

import org.junit.Assert.assertEquals
import org.junit.Test

class PayloadCategoryClassifierTest {

    @Test
    fun `classifies apk, image, video, archive, and documents accurately`() {
        assertEquals(PayloadCategory.APK, PayloadCategoryClassifier.classify("LanDropX.apk", null))
        assertEquals(PayloadCategory.IMAGE, PayloadCategoryClassifier.classify("photo.HEIC", "image/heic"))
        assertEquals(PayloadCategory.VIDEO, PayloadCategoryClassifier.classify("clip.mp4", "video/mp4"))
        assertEquals(PayloadCategoryClassifier.ARCHIVE, PayloadCategoryClassifier.classify("bundle.7z", null))
        assertEquals(PayloadCategoryClassifier.DOCUMENT, PayloadCategoryClassifier.classify("spec.pdf", "application/pdf"))
    }

    @Test
    fun `sanitizeFileName strips traversal paths and illegal characters`() {
        assertEquals("evil.apk", PayloadCategoryClassifier.sanitizeFileName("../../evil.apk"))
        assertEquals("my_file.txt", PayloadCategoryClassifier.sanitizeFileName("folder\\my:file.txt"))
        assertEquals("landropx_file", PayloadCategoryClassifier.sanitizeFileName(".."))
    }
}
