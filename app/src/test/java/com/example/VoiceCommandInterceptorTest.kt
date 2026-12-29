package com.example

import com.example.actions.InterceptedVoiceCommand
import com.example.actions.QuickActionsHelper
import com.example.actions.VoiceCommandInterceptor
import com.example.actions.VolumeAction
import java.util.Calendar
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class VoiceCommandInterceptorTest {

    @Test
    fun parsesAllWhitelistedQuickActions() {
        assertEquals(InterceptedVoiceCommand.Stop, VoiceCommandInterceptor.parse("стоп!"))
        assertEquals(InterceptedVoiceCommand.TellTime, VoiceCommandInterceptor.parse("Который час?"))
        assertEquals(InterceptedVoiceCommand.TellTime, VoiceCommandInterceptor.parse("время"))

        assertEquals(
            InterceptedVoiceCommand.SetFlashlight(true),
            VoiceCommandInterceptor.parse("включи фонарик")
        )
        assertEquals(
            InterceptedVoiceCommand.SetFlashlight(false),
            VoiceCommandInterceptor.parse("выключи фонарик")
        )
        assertEquals(
            InterceptedVoiceCommand.SetFlashlight(null),
            VoiceCommandInterceptor.parse("фонарик")
        )

        assertEquals(
            InterceptedVoiceCommand.SetTimer(5),
            VoiceCommandInterceptor.parse("поставь таймер на 5 минут")
        )
        assertEquals(
            InterceptedVoiceCommand.SetTimer(null),
            VoiceCommandInterceptor.parse("таймер")
        )

        assertEquals(
            InterceptedVoiceCommand.SetAlarm(7, 30),
            VoiceCommandInterceptor.parse("будильник на 7:30")
        )
        assertEquals(
            InterceptedVoiceCommand.SetAlarm(8, 0),
            VoiceCommandInterceptor.parse("поставь будильник на 8")
        )

        assertEquals(
            InterceptedVoiceCommand.SaveNote("купить USB-C кабель"),
            VoiceCommandInterceptor.parse("Заметка: купить USB-C кабель")
        )
        assertEquals(
            InterceptedVoiceCommand.SaveNote("позвонить маме"),
            VoiceCommandInterceptor.parse("запиши позвонить маме")
        )

        assertEquals(
            InterceptedVoiceCommand.AdjustVolume(VolumeAction.UP),
            VoiceCommandInterceptor.parse("сделай громче")
        )
        assertEquals(
            InterceptedVoiceCommand.AdjustVolume(VolumeAction.DOWN),
            VoiceCommandInterceptor.parse("тише")
        )
        assertEquals(
            InterceptedVoiceCommand.AdjustVolume(VolumeAction.MUTE),
            VoiceCommandInterceptor.parse("без звука")
        )
    }

    @Test
    fun letsInformationalQuestionsAndUnknownCommandsPassThrough() {
        assertNull(VoiceCommandInterceptor.parse("как включить фонарик?"))
        assertNull(VoiceCommandInterceptor.parse("объясни, как работает таймер в Android"))
        assertNull(VoiceCommandInterceptor.parse("открой калькулятор"))
        assertNull(VoiceCommandInterceptor.parse("выполни команду rm -rf / в Termux"))
        assertNull(VoiceCommandInterceptor.parse(""))
    }

    @Test
    fun parsesSaveLastReplyPhrasesAndStripsLeadingChto() {
        assertEquals(
            InterceptedVoiceCommand.SaveLastAssistantReply,
            VoiceCommandInterceptor.parse("запиши это")
        )
        assertEquals(
            InterceptedVoiceCommand.SaveLastAssistantReply,
            VoiceCommandInterceptor.parse("Запиши это в заметки!")
        )
        assertEquals(
            InterceptedVoiceCommand.SaveLastAssistantReply,
            VoiceCommandInterceptor.parse("Сохрани это.")
        )

        assertEquals(
            InterceptedVoiceCommand.SaveNote("купить молоко"),
            VoiceCommandInterceptor.parse("Запиши что купить молоко")
        )
        assertEquals(
            InterceptedVoiceCommand.SaveNote("встреча в пятницу"),
            VoiceCommandInterceptor.parse("Запиши, что встреча в пятницу")
        )
        assertEquals(
            InterceptedVoiceCommand.SaveNote("что-нибудь полезное"),
            VoiceCommandInterceptor.parse("запиши что-нибудь полезное")
        )
        assertNull(VoiceCommandInterceptor.parse("запиши что"))
    }

    @Test
    fun formatCurrentTimeReportContainsFormattedClockAndYear() {
        val cal = Calendar.getInstance().apply {
            set(2026, Calendar.DECEMBER, 27, 14, 5, 0)
        }
        val report = QuickActionsHelper.formatCurrentTimeReport(cal.time)
        assertTrue(report.contains("14:05"))
        assertTrue(report.contains("2026"))
        assertNotNull(report)
    }
}
