package com.landropx.engine.smarttext

import com.landropx.engine.model.SmartTextActionType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SmartTextDetectorTest {

    @Test
    fun `detects otp variants without misclassifying plain numbers`() {
        val msg1 = SmartTextDetector.detect("Your verification code is 492817 for staging login.")
        assertEquals(1, msg1.size)
        assertEquals(SmartTextActionType.OTP, msg1[0].type)
        assertEquals("Copy OTP", msg1[0].label)
        assertEquals("492817", msg1[0].value)

        val msg2 = SmartTextDetector.detect("Use 839201 OTP to confirm login")
        assertEquals(1, msg2.size)
        assertEquals(SmartTextActionType.OTP, msg2[0].type)
        assertEquals("839201", msg2[0].value)

        val standalone = SmartTextDetector.detect(" 731920 ")
        assertEquals(1, standalone.size)
        assertEquals(SmartTextActionType.OTP, standalone[0].type)
        assertEquals("731920", standalone[0].value)
    }

    @Test
    fun `detects international and local phone numbers safely`() {
        val intl = SmartTextDetector.detect("Call +1 (415) 555-0198 right away")
        assertEquals(1, intl.size)
        assertEquals(SmartTextActionType.PHONE, intl[0].type)
        assertEquals("Call", intl[0].label)
        assertEquals("+14155550198", intl[0].value)

        val local = SmartTextDetector.detect("Support desk: 555-0199")
        assertEquals(1, local.size)
        assertEquals(SmartTextActionType.PHONE, local[0].type)
        assertEquals("5550199", local[0].value)
    }

    @Test
    fun `detects valid http and https urls and ignores unsafe schemes`() {
        val mixed = SmartTextDetector.detect(
            "Docs at https://developer.android.com/guide?id=123456. Also ignore javascript:alert(1)"
        )
        assertEquals(1, mixed.size)
        assertEquals(SmartTextActionType.URL, mixed[0].type)
        assertEquals("Open Link", mixed[0].label)
        assertEquals("https://developer.android.com/guide?id=123456", mixed[0].value)

        val wiki = SmartTextDetector.detect("See https://en.wikipedia.org/wiki/Kotlin_(programming_language)!")
        assertEquals(1, wiki.size)
        assertEquals("https://en.wikipedia.org/wiki/Kotlin_(programming_language)", wiki[0].value)
    }

    @Test
    fun `detects multiple entities in reading order without overlap`() {
        val note = "OTP: 482910. Call +91 98765 43210 or open https://example.com/status"
        val actions = SmartTextDetector.detect(note)
        assertEquals(3, actions.size)
        assertEquals(SmartTextActionType.OTP, actions[0].type)
        assertEquals("482910", actions[0].value)
        assertEquals(SmartTextActionType.PHONE, actions[1].type)
        assertEquals("+919876543210", actions[1].value)
        assertEquals(SmartTextActionType.URL, actions[2].type)
        assertEquals("https://example.com/status", actions[2].value)
    }

    @Test
    fun `plain prose dates ips and order numbers produce zero entity chips`() {
        assertTrue(SmartTextDetector.detect("Remember to pick up the USB-C adapter.").isEmpty())
        assertTrue(SmartTextDetector.detect("Server 192.168.1.42 on 2026-12-01 size 2048576 order #9876543").isEmpty())
        assertTrue(SmartTextDetector.detect("Pin price 1234.56 or version 1234-56").isEmpty())
    }

    @Test
    fun `adversarial 16kb input runs instantaneously without catastrophic backtracking`() {
        val huge = ("otp --- 1-2-3-4-5-6-7-8-9 ").repeat(1000)
        val startMs = System.currentTimeMillis()
        SmartTextDetector.detect(huge)
        val elapsedMs = System.currentTimeMillis() - startMs
        assertTrue("Expected < 500ms, took ${elapsedMs}ms", elapsedMs < 500L)
    }
}
