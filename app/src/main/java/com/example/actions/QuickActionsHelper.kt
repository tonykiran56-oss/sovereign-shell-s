package com.example.actions

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.media.AudioManager
import android.provider.AlarmClock
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Native quick actions executed without loading or calling the LLM:
 * time, flashlight (via CameraManager.setTorchMode without CAMERA permission),
 * volume, timer, and alarm. Notes are persisted directly to memory.db.
 */
object QuickActionsHelper {

    fun formatCurrentTimeReport(now: Date = Date()): String {
        val ru = Locale.forLanguageTag("ru-RU")
        val timeStr = SimpleDateFormat("HH:mm", ru).format(now)
        val dateStr = SimpleDateFormat("d MMMM yyyy", ru).format(now)
        val dayStr = SimpleDateFormat("EEEE", ru).format(now)
        val dayCap = dayStr.replaceFirstChar { if (it.isLowerCase()) it.titlecase(ru) else it.toString() }
        return "Сейчас $timeStr. $dayCap, $dateStr."
    }

    fun toggleFlashlight(context: Context, enable: Boolean): Result<Boolean> = runCatching {
        val cameraManager = context.getSystemService(Context.CAMERA_SERVICE) as? CameraManager
            ?: throw IllegalStateException("CameraManager недоступен")
        val torchCameraId = cameraManager.cameraIdList.firstOrNull { id ->
            val chars = cameraManager.getCameraCharacteristics(id)
            chars.get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
        } ?: throw IllegalStateException("Вспышка/фонарик не найдены на устройстве")
        cameraManager.setTorchMode(torchCameraId, enable)
        enable
    }

    fun adjustVolume(context: Context, direction: Int): Result<Unit> = runCatching {
        val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
            ?: throw IllegalStateException("AudioManager недоступен")
        audioManager.adjustStreamVolume(
            AudioManager.STREAM_MUSIC,
            direction,
            AudioManager.FLAG_SHOW_UI
        )
    }

    fun setTimer(context: Context, minutes: Int, label: String = "Sovereign Shell S"): Result<String> {
        val safeMinutes = minutes.coerceIn(1, 720)
        val intent = Intent(AlarmClock.ACTION_SET_TIMER).apply {
            putExtra(AlarmClock.EXTRA_LENGTH, safeMinutes * 60)
            putExtra(AlarmClock.EXTRA_MESSAGE, label)
            putExtra(AlarmClock.EXTRA_SKIP_UI, true)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return runCatching {
            context.startActivity(intent)
            "Таймер установлен на $safeMinutes мин."
        }.recoverCatching { err ->
            if (err is ActivityNotFoundException) {
                throw IllegalStateException("Системное приложение часов не найдено")
            }
            throw err
        }
    }

    fun setAlarm(context: Context, hour: Int, minute: Int, label: String = "Sovereign Shell S"): Result<String> {
        val h = hour.coerceIn(0, 23)
        val m = minute.coerceIn(0, 59)
        val formatted = String.format(Locale.US, "%02d:%02d", h, m)
        val intent = Intent(AlarmClock.ACTION_SET_ALARM).apply {
            putExtra(AlarmClock.EXTRA_HOUR, h)
            putExtra(AlarmClock.EXTRA_MINUTES, m)
            putExtra(AlarmClock.EXTRA_MESSAGE, label)
            putExtra(AlarmClock.EXTRA_SKIP_UI, true)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return runCatching {
            context.startActivity(intent)
            "Будильник установлен на $formatted."
        }.recoverCatching { err ->
            if (err is ActivityNotFoundException) {
                throw IllegalStateException("Системное приложение часов не найдено")
            }
            throw err
        }
    }
}
