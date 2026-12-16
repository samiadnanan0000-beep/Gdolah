package com.example.scheduler

import android.Manifest
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.telephony.SmsManager
import android.telephony.SubscriptionManager
import androidx.core.content.ContextCompat
import com.example.R
import com.example.data.SmsRepository
import com.example.model.RecurrenceType
import com.example.model.ScheduledSms
import com.example.model.SmsStatus

class SmsDispatcher(private val context: Context) {
  private val appContext = context.applicationContext
  private val repository = SmsRepository(appContext)
  private val notificationHelper = NotificationHelper(appContext)

  fun dispatch(smsId: Long) {
    val sms = repository.getByIdSync(smsId) ?: return
    if (sms.status != SmsStatus.SCHEDULED) return

    // Schedule next occurrence first if recurring so repeat cadence stays deterministic.
    scheduleNextOccurrenceIfNeeded(sms)

    val hasPermission =
      ContextCompat.checkSelfPermission(appContext, Manifest.permission.SEND_SMS) ==
        PackageManager.PERMISSION_GRANTED
    if (!hasPermission) {
      val reason = appContext.getString(R.string.error_missing_send_sms_permission)
      repository.markFailedSync(sms.id, reason)
      notificationHelper.showSendResultNotification(
        sms.copy(status = SmsStatus.FAILED, failureReason = reason)
      )
      return
    }

    val smsManager = resolveDefaultSmsManager()
    val rawParts = smsManager.divideMessage(sms.messageBody)
    val parts =
      if (rawParts.isNullOrEmpty()) arrayListOf(sms.messageBody) else ArrayList(rawParts)

    repository.markSendingSync(sms.id, parts.size)

    val sentIntents = ArrayList<PendingIntent>(parts.size)
    for (index in parts.indices) {
      sentIntents.add(createSentPendingIntent(sms.id, index))
    }

    try {
      if (parts.size <= 1) {
        smsManager.sendTextMessage(
          sms.phoneNumber,
          null,
          parts.first(),
          sentIntents.first(),
          null,
        )
      } else {
        smsManager.sendMultipartTextMessage(
          sms.phoneNumber,
          null,
          parts,
          sentIntents,
          null,
        )
      }
    } catch (e: SecurityException) {
      val reason = appContext.getString(R.string.error_missing_send_sms_permission)
      repository.markFailedSync(sms.id, reason)
      notificationHelper.showSendResultNotification(
        sms.copy(status = SmsStatus.FAILED, failureReason = reason)
      )
    } catch (e: Exception) {
      val reason =
        e.localizedMessage?.takeIf { it.isNotBlank() }
          ?: appContext.getString(R.string.error_generic_failure)
      repository.markFailedSync(sms.id, reason)
      notificationHelper.showSendResultNotification(
        sms.copy(status = SmsStatus.FAILED, failureReason = reason)
      )
    }
  }

  fun scheduleNextOccurrenceIfNeeded(sms: ScheduledSms) {
    if (sms.recurrenceType == RecurrenceType.ONCE) return
    val now = System.currentTimeMillis()
    var nextTime = sms.recurrenceType.computeNextTriggerMillis(sms.scheduledTimeMillis) ?: return
    while (nextTime <= now) {
      nextTime = sms.recurrenceType.computeNextTriggerMillis(nextTime) ?: return
    }
    val nextSms =
      ScheduledSms(
        recipientName = sms.recipientName,
        phoneNumber = sms.phoneNumber,
        messageBody = sms.messageBody,
        scheduledTimeMillis = nextTime,
        recurrenceType = sms.recurrenceType,
        status = SmsStatus.SCHEDULED,
        createdAtMillis = now,
      )
    repository.insertAndScheduleNextSync(nextSms)
  }

  @Suppress("DEPRECATION")
  private fun resolveDefaultSmsManager(): SmsManager {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
      val manager = appContext.getSystemService(SmsManager::class.java)
      if (manager != null) return manager
    }
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
      val defaultSubId = SubscriptionManager.getDefaultSmsSubscriptionId()
      if (defaultSubId != SubscriptionManager.INVALID_SUBSCRIPTION_ID) {
        return SmsManager.getSmsManagerForSubscriptionId(defaultSubId)
      }
    }
    return SmsManager.getDefault()
  }

  private fun createSentPendingIntent(smsId: Long, partIndex: Int): PendingIntent {
    val intent =
      Intent(appContext, SmsSentStatusReceiver::class.java).apply {
        action = SmsSentStatusReceiver.ACTION_SMS_SENT
        putExtra(SmsSentStatusReceiver.EXTRA_SMS_ID, smsId)
        putExtra(SmsSentStatusReceiver.EXTRA_PART_INDEX, partIndex)
      }
    val flags =
      if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE
      } else {
        PendingIntent.FLAG_UPDATE_CURRENT
      }
    val requestCode = ((smsId % 10_000_000L) * 100L + partIndex).toInt()
    return PendingIntent.getBroadcast(appContext, requestCode, intent, flags)
  }
}
