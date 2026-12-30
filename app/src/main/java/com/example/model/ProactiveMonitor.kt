package com.example.model

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Foreground-only battery monitor for Stage R5.2 proactive alerts.
 * - Zero background services, zero AlarmManager/WorkManager, zero permissions.
 * - When stopped (app in background OR master switch off), the receiver is unregistered
 *   and the polling timer coroutine is cancelled completely.
 */
class ProactiveMonitor(
    context: Context,
    private val scope: CoroutineScope,
    private val onSnapshot: (BatteryStatusSnapshot) -> Unit,
) {
    private val appContext = context.applicationContext
    private var receiver: BroadcastReceiver? = null
    private var pollJob: Job? = null

    val isActive: Boolean
        get() = receiver != null || pollJob?.isActive == true

    fun start() {
        if (isActive) return
        val filter = IntentFilter(Intent.ACTION_BATTERY_CHANGED)
        val newReceiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context?, intent: Intent?) {
                onSnapshot(parseBatteryIntent(intent))
            }
        }
        runCatching {
            val sticky = appContext.registerReceiver(newReceiver, filter)
            receiver = newReceiver
            if (sticky != null) {
                onSnapshot(parseBatteryIntent(sticky))
            }
        }
        pollJob = scope.launch {
            while (isActive) {
                delay(ProactiveRulesEngine.POLL_INTERVAL_MS)
                val snap = readCurrentBatterySnapshot(appContext)
                onSnapshot(snap)
            }
        }
    }

    fun stop() {
        pollJob?.cancel()
        pollJob = null
        val activeReceiver = receiver
        receiver = null
        if (activeReceiver != null) {
            runCatching { appContext.unregisterReceiver(activeReceiver) }
        }
    }

    companion object {
        fun readCurrentBatterySnapshot(context: Context): BatteryStatusSnapshot {
            val sticky = runCatching {
                context.applicationContext.registerReceiver(
                    null,
                    IntentFilter(Intent.ACTION_BATTERY_CHANGED),
                )
            }.getOrNull()
            return parseBatteryIntent(sticky)
        }

        fun parseBatteryIntent(intent: Intent?): BatteryStatusSnapshot {
            if (intent == null) {
                return BatteryStatusSnapshot(levelPercent = null, isCharging = false, tempCelsius = null)
            }
            val rawLevel = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
            val rawScale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, -1)
            val levelPercent = if (rawLevel >= 0 && rawScale > 0) {
                ((rawLevel * 100f) / rawScale.toFloat()).toInt().coerceIn(0, 100)
            } else {
                null
            }
            val status = intent.getIntExtra(BatteryManager.EXTRA_STATUS, -1)
            val plugged = intent.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0)
            val isCharging = status == BatteryManager.BATTERY_STATUS_CHARGING ||
                status == BatteryManager.BATTERY_STATUS_FULL ||
                plugged > 0
            val tenths = intent.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, Int.MIN_VALUE)
            val tempC = if (tenths != Int.MIN_VALUE && tenths > 0) tenths / 10f else null
            return BatteryStatusSnapshot(
                levelPercent = levelPercent,
                isCharging = isCharging,
                tempCelsius = tempC,
            )
        }
    }
}
