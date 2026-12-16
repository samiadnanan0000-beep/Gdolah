package com.example.scheduler

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.example.R
import com.example.data.SmsRepository
import com.example.model.SmsStatus
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

class BootReceiver : BroadcastReceiver() {
  override fun onReceive(context: Context, intent: Intent) {
    val action = intent.action ?: return
    if (
      action != Intent.ACTION_BOOT_COMPLETED &&
        action != Intent.ACTION_MY_PACKAGE_REPLACED &&
        action != "android.intent.action.QUICKBOOT_POWERON" &&
        action != "com.htc.intent.action.QUICKBOOT_POWERON"
    ) {
      return
    }

    val pendingResult = goAsync()
    val appContext = context.applicationContext

    CoroutineScope(Dispatchers.IO).launch {
      try {
        val repository = SmsRepository(appContext)
        val alarmScheduler = AlarmScheduler(appContext)
        val dispatcher = SmsDispatcher(appContext)
        val notificationHelper = NotificationHelper(appContext)
        val now = System.currentTimeMillis()
        val pendingList = repository.getPendingScheduledSync()

        for (sms in pendingList) {
          if (sms.scheduledTimeMillis > now) {
            alarmScheduler.schedule(sms)
          } else {
            val delayMillis = now - sms.scheduledTimeMillis
            if (delayMillis <= GRACE_WINDOW_MILLIS) {
              dispatcher.dispatch(sms.id)
            } else {
              val reason = appContext.getString(R.string.error_missed_while_device_off)
              repository.markFailedSync(sms.id, reason)
              notificationHelper.showSendResultNotification(
                sms.copy(status = SmsStatus.FAILED, failureReason = reason)
              )
              dispatcher.scheduleNextOccurrenceIfNeeded(sms)
            }
          }
        }
      } finally {
        pendingResult.finish()
      }
    }
  }

  companion object {
    private const val GRACE_WINDOW_MILLIS = 15 * 60 * 1000L
  }
}
