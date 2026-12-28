package com.example

import com.example.audio.SttUiState
import com.example.audio.VoiceSessionController
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class VoiceSessionControllerTest {

    @Test
    fun autoSendDefaultIsEnabled() {
        assertTrue(SttUiState().autoSendVoice)
    }

    @Test
    fun phraseCompletionSendsExactlyOnceEvenIfCallbackRepeats() {
        val controller = VoiceSessionController()
        val sid = controller.beginSession()
        val texts = mutableListOf<String>()
        var sendCount = 0

        val firstSent = controller.completeSession(
            sessionId = sid,
            recognizedText = "  привет мир  ",
            autoSend = true,
            onPutText = { texts += it },
            onSend = { sendCount += 1 },
        )
        val secondSent = controller.completeSession(
            sessionId = sid,
            recognizedText = "привет мир дубль",
            autoSend = true,
            onPutText = { texts += it },
            onSend = { sendCount += 1 },
        )

        assertTrue(firstSent)
        assertFalse(secondSent)
        assertEquals(listOf("привет мир"), texts)
        assertEquals(1, sendCount)
        assertFalse(controller.isActive(sid))
    }

    @Test
    fun autoSendDisabledPlacesTextWithoutSending() {
        val controller = VoiceSessionController()
        val sid = controller.beginSession()
        var putText: String? = null
        var sendCount = 0

        val sent = controller.completeSession(
            sessionId = sid,
            recognizedText = "запиши мысль",
            autoSend = false,
            onPutText = { putText = it },
            onSend = { sendCount += 1 },
        )

        assertFalse(sent)
        assertEquals("запиши мысль", putText)
        assertEquals(0, sendCount)
    }

    @Test
    fun emptyOrWhitespaceResultIsNeverInsertedOrSent() {
        val controller = VoiceSessionController()
        val sid = controller.beginSession()
        var putCalls = 0
        var sendCount = 0

        val emptySent = controller.completeSession(
            sessionId = sid,
            recognizedText = "",
            autoSend = true,
            onPutText = { putCalls += 1 },
            onSend = { sendCount += 1 },
        )
        val sid2 = controller.beginSession()
        val blankSent = controller.completeSession(
            sessionId = sid2,
            recognizedText = "   \n\t  ",
            autoSend = true,
            onPutText = { putCalls += 1 },
            onSend = { sendCount += 1 },
        )

        assertFalse(emptySent)
        assertFalse(blankSent)
        assertEquals(0, putCalls)
        assertEquals(0, sendCount)
    }

    @Test
    fun cancelDropsDelayedRecognitionCallback() {
        val controller = VoiceSessionController()
        val sid = controller.beginSession()
        var putCalls = 0
        var sendCount = 0

        assertTrue(controller.cancelSession(sid))
        assertFalse(controller.isActive(sid))

        val sent = controller.completeSession(
            sessionId = sid,
            recognizedText = "который час?",
            autoSend = true,
            onPutText = { putCalls += 1 },
            onSend = { sendCount += 1 },
        )

        assertFalse(sent)
        assertEquals(0, putCalls)
        assertEquals(0, sendCount)
    }

    @Test
    fun staleSessionIdCannotCompleteOrCancelNewSession() {
        val controller = VoiceSessionController()
        val oldSid = controller.beginSession()
        val newSid = controller.beginSession()
        var putText: String? = null
        var sendCount = 0

        assertFalse(controller.cancelSession(oldSid))
        assertTrue(controller.isActive(newSid))

        val staleCompleted = controller.completeSession(
            sessionId = oldSid,
            recognizedText = "старая фраза",
            autoSend = true,
            onPutText = { putText = it },
            onSend = { sendCount += 1 },
        )
        assertFalse(staleCompleted)
        assertEquals(0, sendCount)
        assertTrue(controller.isActive(newSid))

        val freshCompleted = controller.completeSession(
            sessionId = newSid,
            recognizedText = "новая фраза",
            autoSend = true,
            onPutText = { putText = it },
            onSend = { sendCount += 1 },
        )
        assertTrue(freshCompleted)
        assertEquals("новая фраза", putText)
        assertEquals(1, sendCount)
    }
}
