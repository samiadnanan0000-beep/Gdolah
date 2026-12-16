package com.example.scheduler

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.PowerManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

class SmsAlarmReceiver : BroadcastReceiver() {
  override fun onReceive(context: Context, intent: Intent) {
    if (intent.action != AlarmScheduler.ACTION_TRIGGER_SMS) return
    val smsId = intent.getLongExtra(AlarmScheduler.EXTRA_SMS_ID, -1L)
    if (smsId <= 0L) return

    val pendingResult = goAsync()
    val appContext = context.applicationContext
    val powerManager = appContext.getSystemService(Context.POWER_SERVICE) as PowerManager
    val wakeLock =
      powerManager.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "Mirsal:SmsDispatchWakeLock")
    wakeLock.setReferenceCounted(false)
    try {
      wakeLock.acquire(15_000L)
    } catch (_: SecurityException) {
      // Proceed even if wakelock acquisition fails on restricted OEM builds.
    }

    CoroutineScope(Dispatchers.IO).launch {
      try {
        SmsDispatcher(appContext).dispatch(smsId)
      } finally {
        try {
          if (wakeLock.isHeld) wakeLock.release()
        } catch (_: RuntimeException) {
          // Ignore already-released wakelock.
        }
        pendingResult.finish()
      }
    }
  }
}
