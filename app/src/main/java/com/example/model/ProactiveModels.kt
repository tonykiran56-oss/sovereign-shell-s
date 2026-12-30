package com.example.model

import java.util.Calendar
import java.util.Locale
import java.util.TimeZone

enum class ProactiveTriggerType {
    BATTERY_TEMP_HIGH,
    BATTERY_LOW,
    BATTERY_CHARGED,
    RETURN_SUMMARY,
}

data class ProactiveSettings(
    val enabled: Boolean = false,
    val batteryTempEnabled: Boolean = true,
    val batteryLowEnabled: Boolean = true,
    val batteryLowThresholdPercent: Int = ProactiveRulesEngine.DEFAULT_LOW_BATTERY,
    val batteryChargedEnabled: Boolean = true,
    val batteryChargedThresholdPercent: Int = ProactiveRulesEngine.DEFAULT_CHARGED_BATTERY,
    val returnSummaryEnabled: Boolean = true,
    val returnBreakHours: Int = ProactiveRulesEngine.DEFAULT_RETURN_HOURS,
    val quietHoursStartHour: Int = ProactiveRulesEngine.DEFAULT_QUIET_START_HOUR,
    val quietHoursStartMinute: Int = 0,
    val quietHoursEndHour: Int = ProactiveRulesEngine.DEFAULT_QUIET_END_HOUR,
    val quietHoursEndMinute: Int = 0,
) {
    fun normalized(): ProactiveSettings = copy(
        batteryLowThresholdPercent = batteryLowThresholdPercent.coerceIn(
            ProactiveRulesEngine.MIN_LOW_BATTERY,
            ProactiveRulesEngine.MAX_LOW_BATTERY,
        ),
        batteryChargedThresholdPercent = batteryChargedThresholdPercent.coerceIn(
            ProactiveRulesEngine.MIN_CHARGED_BATTERY,
            ProactiveRulesEngine.MAX_CHARGED_BATTERY,
        ),
        returnBreakHours = returnBreakHours.coerceIn(
            ProactiveRulesEngine.MIN_RETURN_HOURS,
            ProactiveRulesEngine.MAX_RETURN_HOURS,
        ),
        quietHoursStartHour = quietHoursStartHour.coerceIn(0, 23),
        quietHoursStartMinute = quietHoursStartMinute.coerceIn(0, 59),
        quietHoursEndHour = quietHoursEndHour.coerceIn(0, 23),
        quietHoursEndMinute = quietHoursEndMinute.coerceIn(0, 59),
    )

    fun formatQuietHours(): String = String.format(
        Locale.US,
        "%02d:%02d–%02d:%02d",
        quietHoursStartHour,
        quietHoursStartMinute,
        quietHoursEndHour,
        quietHoursEndMinute,
    )
}

data class BatteryStatusSnapshot(
    val levelPercent: Int?,
    val isCharging: Boolean,
    val tempCelsius: Float?,
)

data class ReturnSummaryContext(
    val batteryPercent: Int?,
    val newNotesCount: Int,
    val lastChatTitle: String?,
)

data class ProactiveAlert(
    val type: ProactiveTriggerType,
    val message: String,
    val timestampMs: Long,
)

/**
 * Pure foreground proactive rules engine (Stage R5.2).
 * Produces ready-made Russian messages without launching the LLM.
 */
object ProactiveRulesEngine {

    const val BATTERY_TEMP_THRESHOLD_C = 42.0f
    const val MIN_LOW_BATTERY = 15
    const val MAX_LOW_BATTERY = 25
    const val DEFAULT_LOW_BATTERY = 20

    const val MIN_CHARGED_BATTERY = 75
    const val MAX_CHARGED_BATTERY = 80
    const val DEFAULT_CHARGED_BATTERY = 80

    const val MIN_RETURN_HOURS = 3
    const val MAX_RETURN_HOURS = 6
    const val DEFAULT_RETURN_HOURS = 4

    const val DEFAULT_QUIET_START_HOUR = 23
    const val DEFAULT_QUIET_END_HOUR = 8

    const val COOLDOWN_MS = 30L * 60L * 1000L // 30 minutes
    const val POLL_INTERVAL_MS = 60L * 1000L // 1 minute (foreground only)

    /**
     * Checks quiet hours for a given time-of-day.
     * Supports overnight windows across midnight (e.g., 23:00–08:00).
     */
    fun isQuietHours(
        hourOfDay: Int,
        minuteOfHour: Int,
        startHour: Int,
        startMinute: Int,
        endHour: Int,
        endMinute: Int,
    ): Boolean {
        val nowMin = hourOfDay.coerceIn(0, 23) * 60 + minuteOfHour.coerceIn(0, 59)
        val startMin = startHour.coerceIn(0, 23) * 60 + startMinute.coerceIn(0, 59)
        val endMin = endHour.coerceIn(0, 23) * 60 + endMinute.coerceIn(0, 59)
        if (startMin == endMin) return false
        return if (startMin > endMin) {
            // Overnight window crossing midnight (e.g., 23:00 -> 08:00)
            nowMin >= startMin || nowMin < endMin
        } else {
            // Same-day window (e.g., 01:00 -> 07:00)
            nowMin in startMin until endMin
        }
    }

    fun isQuietHours(
        settings: ProactiveSettings,
        nowMs: Long,
        timeZone: TimeZone = TimeZone.getDefault(),
    ): Boolean {
        val cal = Calendar.getInstance(timeZone).apply { timeInMillis = nowMs }
        return isQuietHours(
            hourOfDay = cal.get(Calendar.HOUR_OF_DAY),
            minuteOfHour = cal.get(Calendar.MINUTE),
            startHour = settings.quietHoursStartHour,
            startMinute = settings.quietHoursStartMinute,
            endHour = settings.quietHoursEndHour,
            endMinute = settings.quietHoursEndMinute,
        )
    }

    fun canEmit(
        type: ProactiveTriggerType,
        lastEmittedByType: Map<ProactiveTriggerType, Long>,
        nowMs: Long,
    ): Boolean {
        val last = lastEmittedByType[type] ?: return true
        return (nowMs - last) >= COOLDOWN_MS
    }

    fun evaluateBatteryTriggers(
        settings: ProactiveSettings,
        snapshot: BatteryStatusSnapshot,
        lastEmittedByType: Map<ProactiveTriggerType, Long>,
        nowMs: Long,
        isBusy: Boolean,
        inQuietHours: Boolean,
    ): List<ProactiveAlert> {
        val s = settings.normalized()
        if (!s.enabled || isBusy || inQuietHours) return emptyList()

        val alerts = ArrayList<ProactiveAlert>(2)

        // 1) АКБ temperature strictly above 42 °C (labeled "АКБ", never SoC)
        val temp = snapshot.tempCelsius
        if (s.batteryTempEnabled &&
            temp != null &&
            temp > BATTERY_TEMP_THRESHOLD_C &&
            canEmit(ProactiveTriggerType.BATTERY_TEMP_HIGH, lastEmittedByType, nowMs)
        ) {
            alerts += ProactiveAlert(
                type = ProactiveTriggerType.BATTERY_TEMP_HIGH,
                message = String.format(
                    Locale.US,
                    "АКБ нагрелась до %.1f °C (выше 42 °C). Сделайте небольшую паузу.",
                    temp,
                ),
                timestampMs = nowMs,
            )
        }

        // 2) Low battery strictly below threshold (15–25%, default 20%), ONLY while discharging
        val level = snapshot.levelPercent
        if (s.batteryLowEnabled &&
            !snapshot.isCharging &&
            level != null &&
            level < s.batteryLowThresholdPercent &&
            canEmit(ProactiveTriggerType.BATTERY_LOW, lastEmittedByType, nowMs)
        ) {
            alerts += ProactiveAlert(
                type = ProactiveTriggerType.BATTERY_LOW,
                message = "Заряд АКБ $level% (ниже ${s.batteryLowThresholdPercent}%). Подключите зарядку.",
                timestampMs = nowMs,
            )
        }

        // 3) Charging and reached threshold (75–80%, default 80%)
        if (s.batteryChargedEnabled &&
            snapshot.isCharging &&
            level != null &&
            level >= s.batteryChargedThresholdPercent &&
            canEmit(ProactiveTriggerType.BATTERY_CHARGED, lastEmittedByType, nowMs)
        ) {
            alerts += ProactiveAlert(
                type = ProactiveTriggerType.BATTERY_CHARGED,
                message = "Идёт зарядка: АКБ достигла $level% (порог ${s.batteryChargedThresholdPercent}%).",
                timestampMs = nowMs,
            )
        }

        return alerts
    }

    fun evaluateReturnSummary(
        settings: ProactiveSettings,
        lastActiveAtMs: Long,
        nowMs: Long,
        summary: ReturnSummaryContext,
        lastEmittedByType: Map<ProactiveTriggerType, Long>,
        isBusy: Boolean,
        inQuietHours: Boolean,
    ): ProactiveAlert? {
        val s = settings.normalized()
        if (!s.enabled || !s.returnSummaryEnabled || isBusy || inQuietHours) return null
        if (lastActiveAtMs <= 0L) return null
        val breakThresholdMs = s.returnBreakHours * 3_600_000L
        if ((nowMs - lastActiveAtMs) <= breakThresholdMs) return null
        if (!canEmit(ProactiveTriggerType.RETURN_SUMMARY, lastEmittedByType, nowMs)) return null

        val parts = ArrayList<String>(4)
        parts += "С возвращением!"
        if (summary.batteryPercent != null) {
            parts += "АКБ: ${summary.batteryPercent}%."
        }
        parts += "Новых заметок: ${summary.newNotesCount.coerceAtLeast(0)}."
        val chatTitle = summary.lastChatTitle?.trim()?.takeIf { it.isNotEmpty() }
        if (chatTitle != null) {
            val shortTitle = if (chatTitle.length <= 36) chatTitle else chatTitle.take(35).trimEnd() + "…"
            parts += "Последний чат: «$shortTitle»."
        }

        return ProactiveAlert(
            type = ProactiveTriggerType.RETURN_SUMMARY,
            message = parts.joinToString(" "),
            timestampMs = nowMs,
        )
    }
}
