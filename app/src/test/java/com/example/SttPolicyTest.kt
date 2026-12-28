package com.example

import com.example.audio.SttPolicy
import com.example.nativebridge.VoskCapabilities
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SttPolicyTest {

    @Test
    fun resolveVoskAvailabilityReasonExplainsEachFailureMode() {
        val noJni = SttPolicy.resolveVoskAvailabilityReason(
            modelInstalled = true,
            capabilities = VoskCapabilities(jniLoaded = false, loadError = "UnsatisfiedLinkError")
        )
        assertNotNull(noJni)
        assertTrue(noJni!!.contains("libsovereign_vosk.so"))

        val notLinked = SttPolicy.resolveVoskAvailabilityReason(
            modelInstalled = true,
            capabilities = VoskCapabilities(jniLoaded = true, voskLinked = false, modelLoaded = false)
        )
        assertNotNull(notLinked)
        assertTrue(notLinked!!.contains("libvosk.so"))

        val noModel = SttPolicy.resolveVoskAvailabilityReason(
            modelInstalled = false,
            capabilities = VoskCapabilities(jniLoaded = true, voskLinked = true, modelLoaded = false)
        )
        assertNotNull(noModel)
        assertTrue(noModel!!.contains("vosk-model-small-ru-0.22"))

        val notLoaded = SttPolicy.resolveVoskAvailabilityReason(
            modelInstalled = true,
            capabilities = VoskCapabilities(jniLoaded = true, voskLinked = true, modelLoaded = false)
        )
        assertNotNull(notLoaded)
        assertTrue(notLoaded!!.contains("не загружена"))

        val ready = SttPolicy.resolveVoskAvailabilityReason(
            modelInstalled = true,
            capabilities = VoskCapabilities(
                jniLoaded = true,
                voskLinked = true,
                modelLoaded = true,
                loadedModelPath = "/data/user/0/com.sovereignshell.s/files/vosk_models/vosk-model-small-ru-0.22"
            )
        )
        assertNull(ready)
    }

    @Test
    fun appendRecognizedTextMergesCleanlyWithoutExtraSpaces() {
        assertEquals("Привет мир", SttPolicy.appendRecognizedText("", "  Привет мир  "))
        assertEquals("Запрос привет мир", SttPolicy.appendRecognizedText("Запрос ", "привет мир"))
        assertEquals("Оставить", SttPolicy.appendRecognizedText("Оставить", "   "))
    }
}
