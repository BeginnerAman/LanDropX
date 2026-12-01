package com.landropx.app.core.smarttext

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.system.measureTimeMillis

class SmartTextEntityDetectorTest {

    @Test
    fun `detects OTPs, phone numbers, and URLs cleanly`() {
        val sample = "Your OTP is 482910. Call +1 (415) 555-0199 or visit https://example.com/setup?v=2."
        val entities = SmartTextEntityDetector.detect(sample)

        assertTrue(entities.any { it == SmartTextEntity.WebUrl("https://example.com/setup?v=2") })
        assertTrue(entities.any { it == SmartTextEntity.Otp("482910") })
        assertTrue(
            entities.any {
                it is SmartTextEntity.PhoneNumber && it.dialUri == "tel:+14155550199"
            },
        )
    }

    @Test
    fun `standalone 4 to 8 digit note triggers OTP chip while plain text renders zero chips`() {
        val otpEntities = SmartTextEntityDetector.detect("739204")
        assertEquals(listOf(SmartTextEntity.Otp("739204")), otpEntities)

        assertTrue(SmartTextEntityDetector.detect("Meet me at 5pm downstairs.").isEmpty())
        assertTrue(SmartTextEntityDetector.detect("Today is 2026-12-02 and I bought 3 apples.").isEmpty())
        assertTrue(SmartTextEntityDetector.detect("Just checking if Wi-Fi is working smoothly!").isEmpty())
    }

    @Test
    fun `enforces 16 KB UTF-8 limit and completes pathological input fast without ReDoS`() {
        val overLimit = "a".repeat(SmartTextEntityDetector.MAX_TEXT_BYTES + 1)
        assertFalse(SmartTextEntityDetector.isWithinByteLimit(overLimit))
        assertTrue(SmartTextEntityDetector.detect(overLimit).isEmpty())

        val syncManager = SmartTextSyncManager()
        val (tooLargeOutcome, _) = syncManager.publishLocalText(overLimit)
        assertTrue(tooLargeOutcome is TextPublishOutcome.PayloadTooLarge)

        val adversarial = "0-0 1-2 ".repeat(1800) + "otp 123456 +91 98765-43210 https://example.org/x"
        assertTrue(SmartTextEntityDetector.isWithinByteLimit(adversarial))
        val elapsedMs = measureTimeMillis {
            val found = SmartTextEntityDetector.detect(adversarial)
            assertTrue(found.isNotEmpty())
        }
        assertTrue("ReDoS guard exceeded 500ms: ${elapsedMs}ms", elapsedMs < 500L)
    }
}
