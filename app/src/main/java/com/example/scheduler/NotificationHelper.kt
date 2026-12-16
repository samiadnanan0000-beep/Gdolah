package com.example.scheduler

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.example.MainActivity
import com.example.R
import com.example.model.ScheduledSms
import com.example.model.SmsStatus

class NotificationHelper(private val context: Context) {
  private val appContext = context.applicationContext

  fun ensureChannel() {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
      val manager =
        appContext.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
      if (manager.getNotificationChannel(CHANNEL_ID) == null) {
        val channel =
          NotificationChannel(
            CHANNEL_ID,
            appContext.getString(R.string.notification_channel_name),
            NotificationManager.IMPORTANCE_DEFAULT,
          ).apply {
            description = appContext.getString(R.string.notification_channel_desc)
          }
        manager.createNotificationChannel(channel)
      }
    }
  }

  fun showSendResultNotification(sms: ScheduledSms) {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
      val granted =
        ContextCompat.checkSelfPermission(appContext, Manifest.permission.POST_NOTIFICATIONS) ==
          PackageManager.PERMISSION_GRANTED
      if (!granted) return
    }

    ensureChannel()

    val openIntent =
      Intent(appContext, MainActivity::class.java).apply {
        flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
      }
    val piFlags =
      if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
      } else {
        PendingIntent.FLAG_UPDATE_CURRENT
      }
    val contentIntent = PendingIntent.getActivity(appContext, sms.id.toInt(), openIntent, piFlags)

    val recipient =
      if (!sms.recipientName.isNullOrBlank()) {
        "${sms.recipientName} (${sms.phoneNumber})"
      } else {
        sms.phoneNumber
      }

    val isSuccess = sms.status == SmsStatus.SENT
    val title =
      if (isSuccess) {
        appContext.getString(R.string.notif_sent_title)
      } else {
        appContext.getString(R.string.notif_failed_title)
      }

    val body =
      if (isSuccess) {
        appContext.getString(R.string.notif_sent_body, recipient)
      } else {
        val reason =
          sms.failureReason ?: appContext.getString(R.string.error_generic_failure)
        appContext.getString(R.string.notif_failed_body, recipient, reason)
      }

    val notification =
      NotificationCompat.Builder(appContext, CHANNEL_ID)
        .setSmallIcon(R.drawable.ic_notification_sms)
        .setContentTitle(title)
        .setContentText(body)
        .setStyle(NotificationCompat.BigTextStyle().bigText(body))
        .setAutoCancel(true)
        .setPriority(NotificationCompat.PRIORITY_DEFAULT)
        .setContentIntent(contentIntent)
        .build()

    try {
      NotificationManagerCompat.from(appContext).notify(sms.id.toInt(), notification)
    } catch (_: SecurityException) {
      // Ignored if notification permission was revoked concurrently.
    }
  }

  companion object {
    const val CHANNEL_ID = "mirsal_sms_status_channel"
  }
}
