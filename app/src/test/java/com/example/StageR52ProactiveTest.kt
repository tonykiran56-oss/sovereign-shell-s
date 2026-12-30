package com.example

import android.app.Application
import android.content.Context
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ApplicationProvider
import com.example.data.ChatHistoryDatabaseHelper
import com.example.data.MemoryDatabaseHelper
import com.example.model.BatteryStatusSnapshot
import com.example.model.ModelSpec
import com.example.model.ProactiveRulesEngine
import com.example.model.ProactiveSettings
import com.example.model.ProactiveTriggerType
import com.example.model.ReturnSummaryContext
import com.example.ui.BenchmarkViewModel
import com.example.ui.components.AboutSettingsSectionBody
import com.example.ui.components.ProactiveSettingsCard
import com.example.ui.theme.SovereignShellSTheme
import java.util.Calendar
import java.util.TimeZone
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w411dp-h891dp-xxhdpi")
class StageR52ProactiveTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private lateinit var app: Application

    @Before
    fun setUp() {
        app = ApplicationProvider.getApplicationContext()
        app.getSharedPreferences("sovereign_shell_s_mode_prefs", Context.MODE_PRIVATE)
            .edit().clear().commit()
        app.getDatabasePath(ChatHistoryDatabaseHelper.DB_NAME).delete()
        app.getDatabasePath(MemoryDatabaseHelper.DB_NAME).delete()
    }

    @After
    fun tearDown() {
        app.getDatabasePath(ChatHistoryDatabaseHelper.DB_NAME).delete()
        app.getDatabasePath(MemoryDatabaseHelper.DB_NAME).delete()
    }

    private fun timeAt(hour: Int, minute: Int): Long {
        val tz = TimeZone.getTimeZone("UTC")
        return Calendar.getInstance(tz).apply {
            set(2026, Calendar.DECEMBER, 30, hour, minute, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis
    }

    @Test
    fun batteryThresholds_respectExactBoundariesAndChargingState() {
        val settings = ProactiveSettings(enabled = true)
        val now = timeAt(14, 0)

        // Temp АКБ: 42.0 does NOT trigger; 42.1 triggers and says "АКБ" (never SoC)
        val at42 = ProactiveRulesEngine.evaluateBatteryTriggers(
            settings = settings,
            snapshot = BatteryStatusSnapshot(levelPercent = 50, isCharging = false, tempCelsius = 42.0f),
            lastEmittedByType = emptyMap(),
            nowMs = now,
            isBusy = false,
            inQuietHours = false,
        )
        assertTrue(at42.isEmpty())

        val above42 = ProactiveRulesEngine.evaluateBatteryTriggers(
            settings = settings,
            snapshot = BatteryStatusSnapshot(levelPercent = 50, isCharging = false, tempCelsius = 42.5f),
            lastEmittedByType = emptyMap(),
            nowMs = now,
            isBusy = false,
            inQuietHours = false,
        )
        assertEquals(1, above42.size)
        assertEquals(ProactiveTriggerType.BATTERY_TEMP_HIGH, above42[0].type)
        assertTrue(above42[0].message.contains("АКБ"))
        assertFalse(above42[0].message.contains("SoC", ignoreCase = true))

        // Low battery: default 20%, discharging only
        val at20 = ProactiveRulesEngine.evaluateBatteryTriggers(
            settings = settings,
            snapshot = BatteryStatusSnapshot(levelPercent = 20, isCharging = false, tempCelsius = 32f),
            lastEmittedByType = emptyMap(),
            nowMs = now,
            isBusy = false,
            inQuietHours = false,
        )
        assertTrue(at20.isEmpty())

        val lowCharging = ProactiveRulesEngine.evaluateBatteryTriggers(
            settings = settings,
            snapshot = BatteryStatusSnapshot(levelPercent = 15, isCharging = true, tempCelsius = 32f),
            lastEmittedByType = emptyMap(),
            nowMs = now,
            isBusy = false,
            inQuietHours = false,
        )
        assertTrue(lowCharging.isEmpty())

        val lowDischarging = ProactiveRulesEngine.evaluateBatteryTriggers(
            settings = settings,
            snapshot = BatteryStatusSnapshot(levelPercent = 19, isCharging = false, tempCelsius = 32f),
            lastEmittedByType = emptyMap(),
            nowMs = now,
            isBusy = false,
            inQuietHours = false,
        )
        assertEquals(1, lowDischarging.size)
        assertEquals(ProactiveTriggerType.BATTERY_LOW, lowDischarging[0].type)

        // Charging target: default 80%, charging only
        val chargedDischarging = ProactiveRulesEngine.evaluateBatteryTriggers(
            settings = settings,
            snapshot = BatteryStatusSnapshot(levelPercent = 85, isCharging = false, tempCelsius = 32f),
            lastEmittedByType = emptyMap(),
            nowMs = now,
            isBusy = false,
            inQuietHours = false,
        )
        assertTrue(chargedDischarging.isEmpty())

        val chargedAt79 = ProactiveRulesEngine.evaluateBatteryTriggers(
            settings = settings.copy(batteryChargedThresholdPercent = 80),
            snapshot = BatteryStatusSnapshot(levelPercent = 79, isCharging = true, tempCelsius = 32f),
            lastEmittedByType = emptyMap(),
            nowMs = now,
            isBusy = false,
            inQuietHours = false,
        )
        assertTrue(chargedAt79.isEmpty())

        val chargedAt80 = ProactiveRulesEngine.evaluateBatteryTriggers(
            settings = settings.copy(batteryChargedThresholdPercent = 80),
            snapshot = BatteryStatusSnapshot(levelPercent = 80, isCharging = true, tempCelsius = 32f),
            lastEmittedByType = emptyMap(),
            nowMs = now,
            isBusy = false,
            inQuietHours = false,
        )
        assertEquals(1, chargedAt80.size)
        assertEquals(ProactiveTriggerType.BATTERY_CHARGED, chargedAt80[0].type)

        // Clamping checks
        val clamped = ProactiveSettings(
            batteryLowThresholdPercent = 5,
            batteryChargedThresholdPercent = 99,
            returnBreakHours = 1,
        ).normalized()
        assertEquals(15, clamped.batteryLowThresholdPercent)
        assertEquals(80, clamped.batteryChargedThresholdPercent)
        assertEquals(3, clamped.returnBreakHours)
    }

    @Test
    fun quietHours_handlesOvernightMidnightWindow_andSuppressesAlerts() {
        val tz = TimeZone.getTimeZone("UTC")
        val settings = ProactiveSettings(
            enabled = true,
            quietHoursStartHour = 23,
            quietHoursEndHour = 8,
        )

        assertFalse(ProactiveRulesEngine.isQuietHours(settings, timeAt(22, 59), tz))
        assertTrue(ProactiveRulesEngine.isQuietHours(settings, timeAt(23, 0), tz))
        assertTrue(ProactiveRulesEngine.isQuietHours(settings, timeAt(0, 30), tz))
        assertTrue(ProactiveRulesEngine.isQuietHours(settings, timeAt(7, 59), tz))
        assertFalse(ProactiveRulesEngine.isQuietHours(settings, timeAt(8, 0), tz))
        assertFalse(ProactiveRulesEngine.isQuietHours(settings, timeAt(14, 15), tz))

        // Same-day range
        val sameDay = settings.copy(quietHoursStartHour = 1, quietHoursEndHour = 7)
        assertFalse(ProactiveRulesEngine.isQuietHours(sameDay, timeAt(0, 59), tz))
        assertTrue(ProactiveRulesEngine.isQuietHours(sameDay, timeAt(3, 0), tz))
        assertFalse(ProactiveRulesEngine.isQuietHours(sameDay, timeAt(7, 0), tz))

        // Equal start == end disables quiet hours
        val equal = settings.copy(quietHoursStartHour = 8, quietHoursEndHour = 8)
        assertFalse(ProactiveRulesEngine.isQuietHours(equal, timeAt(8, 0), tz))

        // Alerts suppressed in quiet hours
        val suppressed = ProactiveRulesEngine.evaluateBatteryTriggers(
            settings = settings,
            snapshot = BatteryStatusSnapshot(levelPercent = 10, isCharging = false, tempCelsius = 45f),
            lastEmittedByType = emptyMap(),
            nowMs = timeAt(2, 0),
            isBusy = false,
            inQuietHours = true,
        )
        assertTrue(suppressed.isEmpty())
    }

    @Test
    fun cooldown30Min_busyGuard_andReturnSummaryWork() {
        val settings = ProactiveSettings(enabled = true, returnBreakHours = 4)
        val t0 = timeAt(12, 0)
        val emitted = mapOf(ProactiveTriggerType.BATTERY_TEMP_HIGH to t0)

        // 29 minutes later -> suppressed
        val at29 = ProactiveRulesEngine.evaluateBatteryTriggers(
            settings = settings,
            snapshot = BatteryStatusSnapshot(levelPercent = 50, isCharging = false, tempCelsius = 44f),
            lastEmittedByType = emitted,
            nowMs = t0 + 29L * 60L * 1000L,
            isBusy = false,
            inQuietHours = false,
        )
        assertTrue(at29.isEmpty())

        // 30 minutes later -> allowed
        val at30 = ProactiveRulesEngine.evaluateBatteryTriggers(
            settings = settings,
            snapshot = BatteryStatusSnapshot(levelPercent = 50, isCharging = false, tempCelsius = 44f),
            lastEmittedByType = emitted,
            nowMs = t0 + 30L * 60L * 1000L,
            isBusy = false,
            inQuietHours = false,
        )
        assertEquals(1, at30.size)

        // Busy guard suppresses alerts
        val whileBusy = ProactiveRulesEngine.evaluateBatteryTriggers(
            settings = settings,
            snapshot = BatteryStatusSnapshot(levelPercent = 10, isCharging = false, tempCelsius = 45f),
            lastEmittedByType = emptyMap(),
            nowMs = t0,
            isBusy = true,
            inQuietHours = false,
        )
        assertTrue(whileBusy.isEmpty())

        // Return summary: strictly > 4h
        val tooSoon = ProactiveRulesEngine.evaluateReturnSummary(
            settings = settings,
            lastActiveAtMs = t0 - 4L * 3_600_000L,
            nowMs = t0,
            summary = ReturnSummaryContext(batteryPercent = 66, newNotesCount = 2, lastChatTitle = "План"),
            lastEmittedByType = emptyMap(),
            isBusy = false,
            inQuietHours = false,
        )
        assertNull(tooSoon)

        val returned = ProactiveRulesEngine.evaluateReturnSummary(
            settings = settings,
            lastActiveAtMs = t0 - (4L * 3_600_000L + 60_000L),
            nowMs = t0,
            summary = ReturnSummaryContext(batteryPercent = 66, newNotesCount = 2, lastChatTitle = "План"),
            lastEmittedByType = emptyMap(),
            isBusy = false,
            inQuietHours = false,
        )
        assertNotNull(returned)
        assertTrue(returned!!.message.contains("66%"))
        assertTrue(returned.message.contains("2"))
        assertTrue(returned.message.contains("План"))
    }

    @Test
    fun masterToggleOff_stopsMonitorAndSuppressesAllTriggers() {
        val vm = BenchmarkViewModel(app)
        // Starts OFF by default
        assertFalse(vm.uiState.value.proactiveSettings.enabled)
        assertFalse(vm.isProactiveMonitoringActiveForTest())

        // Foreground while OFF -> monitor stays stopped
        vm.onAppForegroundChanged(true)
        assertFalse(vm.isProactiveMonitoringActiveForTest())

        // Enable master switch while foreground -> monitor starts
        vm.updateProactiveSettings(ProactiveSettings(enabled = true))
        assertTrue(vm.isProactiveMonitoringActiveForTest())

        // Disable master switch -> monitor stops immediately
        vm.updateProactiveSettings(ProactiveSettings(enabled = false))
        assertFalse(vm.isProactiveMonitoringActiveForTest())

        // Even with critical snapshot, no alert emitted while OFF
        vm.consumeTransientMessage()
        vm.evaluateProactiveBatteryForTest(
            snapshot = BatteryStatusSnapshot(levelPercent = 5, isCharging = false, tempCelsius = 50f),
            nowMs = timeAt(14, 0),
        )
        assertNull(vm.uiState.value.transientMessage)

        // Enable again, then go to background -> monitor stops
        vm.updateProactiveSettings(ProactiveSettings(enabled = true))
        assertTrue(vm.isProactiveMonitoringActiveForTest())
        vm.onAppForegroundChanged(false)
        assertFalse(vm.isProactiveMonitoringActiveForTest())
    }

    @Test
    fun proactiveCardAndAboutLicenses_renderExpectedTexts() {
        composeTestRule.setContent {
            SovereignShellSTheme {
                Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                    ProactiveSettingsCard(
                        settings = ProactiveSettings(enabled = true),
                        onUpdateSettings = {},
                    )
                    AboutSettingsSectionBody(
                        catalog = ModelSpec.DEFAULT_CATALOG,
                        onCopyAboutReport = {},
                    )
                }
            }
        }

        composeTestRule.onNodeWithTag("settings_proactive_master_toggle").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithTag("settings_proactive_foreground_note").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithTag("settings_proactive_temp_toggle").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithTag("settings_proactive_low_toggle").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithTag("settings_proactive_charged_toggle").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithTag("settings_proactive_return_toggle").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithTag("settings_proactive_quiet_hours_label").performScrollTo().assertIsDisplayed()

        composeTestRule.onNodeWithText("Inter").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithText("JetBrains Mono").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithText("Space Grotesk").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithText("Sovereign Shell S: Apache-2.0").performScrollTo().assertIsDisplayed()
    }
}
