package com.example.scheduler

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import com.example.model.ScheduledSms

class AlarmScheduler(private val context: Context) {
  private val appContext = context.applicationContext
  private val alarmManager =
    appContext.getSystemService(Context.ALARM_SERVICE) as AlarmManager

  /**
   * Schedules an alarm for [sms]. Returns true if an exact alarm was set (or API < 31),
   * or false if exact alarm permission is denied on Android 12+ and an inexact fallback was used.
   */
  fun schedule(sms: ScheduledSms): Boolean {
    val pendingIntent = createAlarmPendingIntent(sms.id)
    val triggerAt = sms.scheduledTimeMillis

    return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
      if (alarmManager.canScheduleExactAlarms()) {
        alarmManager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAt, pendingIntent)
        true
      } else {
        alarmManager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAt, pendingIntent)
        false
      }
    } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
      alarmManager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAt, pendingIntent)
      true
    } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.KITKAT) {
      alarmManager.setExact(AlarmManager.RTC_WAKEUP, triggerAt, pendingIntent)
      true
    } else {
      alarmManager.set(AlarmManager.RTC_WAKEUP, triggerAt, pendingIntent)
      true
    }
  }

  fun cancel(smsId: Long) {
    val intent =
      Intent(appContext, SmsAlarmReceiver::class.java).apply {
        action = ACTION_TRIGGER_SMS
        putExtra(EXTRA_SMS_ID, smsId)
      }
    val flags =
      if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
        PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE
      } else {
        PendingIntent.FLAG_NO_CREATE
      }
    val existing = PendingIntent.getBroadcast(appContext, smsId.toInt(), intent, flags)
    if (existing != null) {
      alarmManager.cancel(existing)
      existing.cancel()
    }
  }

  private fun createAlarmPendingIntent(smsId: Long): PendingIntent {
    val intent =
      Intent(appContext, SmsAlarmReceiver::class.java).apply {
        action = ACTION_TRIGGER_SMS
        putExtra(EXTRA_SMS_ID, smsId)
      }
    val flags =
      if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
      } else {
        PendingIntent.FLAG_UPDATE_CURRENT
      }
    return PendingIntent.getBroadcast(appContext, smsId.toInt(), intent, flags)
  }

  companion object {
    const val ACTION_TRIGGER_SMS = "com.example.ACTION_TRIGGER_SMS"
    const val EXTRA_SMS_ID = "extra_sms_id"

    fun canScheduleExactAlarms(context: Context): Boolean {
      if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return true
      val am = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
      return am.canScheduleExactAlarms()
    }
  }
}
