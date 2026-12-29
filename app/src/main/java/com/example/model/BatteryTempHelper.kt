package com.example.model

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager

/**
 * Reads the real battery temperature (°C) from Android's sticky ACTION_BATTERY_CHANGED intent.
 * Requires zero permissions. Returns null if unavailable or invalid.
 */
object BatteryTempHelper {
  fun readBatteryTempCelsius(context: Context): Float? {
    return runCatching {
      val intent = context.applicationContext.registerReceiver(
        null,
        IntentFilter(Intent.ACTION_BATTERY_CHANGED),
      ) ?: return null
      val tenths = intent.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, Int.MIN_VALUE)
      if (tenths == Int.MIN_VALUE || tenths <= 0) return null
      tenths / 10f
    }.getOrNull()
  }
}
