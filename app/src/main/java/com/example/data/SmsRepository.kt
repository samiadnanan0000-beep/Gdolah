package com.example.data

import android.content.Context
import android.content.Intent
import com.example.model.ScheduledSms
import com.example.model.SmsStatus
import com.example.scheduler.AlarmScheduler
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class SmsRepository(context: Context) {
  private val appContext = context.applicationContext
  private val dbHelper = SmsDbHelper(appContext)
  private val alarmScheduler = AlarmScheduler(appContext)

  suspend fun getAllMessages(): List<ScheduledSms> =
    withContext(Dispatchers.IO) { dbHelper.getAll() }

  suspend fun getMessageById(id: Long): ScheduledSms? =
    withContext(Dispatchers.IO) { dbHelper.getById(id) }

  suspend fun scheduleNewMessage(sms: ScheduledSms): Pair<Long, Boolean> =
    withContext(Dispatchers.IO) {
      val clean =
        sms.copy(
          status = SmsStatus.SCHEDULED,
          failureReason = null,
          partsCompleted = 0,
          partsFailed = 0,
          sentAtMillis = null,
        )
      val id = dbHelper.insert(clean)
      val saved = clean.copy(id = id)
      val exactUsed = alarmScheduler.schedule(saved)
      notifyMessagesChanged()
      id to exactUsed
    }

  suspend fun updateScheduledMessage(sms: ScheduledSms): Boolean =
    withContext(Dispatchers.IO) {
      alarmScheduler.cancel(sms.id)
      val reset =
        sms.copy(
          status = SmsStatus.SCHEDULED,
          failureReason = null,
          partsCompleted = 0,
          partsFailed = 0,
          sentAtMillis = null,
        )
      dbHelper.update(reset)
      val exactUsed = alarmScheduler.schedule(reset)
      notifyMessagesChanged()
      exactUsed
    }

  suspend fun deleteMessage(id: Long) =
    withContext(Dispatchers.IO) {
      alarmScheduler.cancel(id)
      dbHelper.deleteById(id)
      notifyMessagesChanged()
    }

  fun getByIdSync(id: Long): ScheduledSms? = dbHelper.getById(id)

  fun getPendingScheduledSync(): List<ScheduledSms> = dbHelper.getPendingScheduled()

  fun insertAndScheduleNextSync(sms: ScheduledSms): Long {
    val id = dbHelper.insert(sms)
    val saved = sms.copy(id = id)
    alarmScheduler.schedule(saved)
    notifyMessagesChanged()
    return id
  }

  fun markSendingSync(id: Long, partsTotal: Int) {
    dbHelper.markSending(id, partsTotal)
    notifyMessagesChanged()
  }

  fun markFailedSync(id: Long, reason: String) {
    dbHelper.markFailed(id, reason)
    notifyMessagesChanged()
  }

  fun recordPartResultSync(id: Long, success: Boolean, failureReason: String?): ScheduledSms? {
    val updated = dbHelper.recordPartResult(id, success, failureReason)
    if (updated != null && updated.status != SmsStatus.SENDING) {
      notifyMessagesChanged()
    }
    return updated
  }

  fun notifyMessagesChanged() {
    val intent =
      Intent(ACTION_MESSAGES_UPDATED).apply {
        setPackage(appContext.packageName)
      }
    appContext.sendBroadcast(intent)
  }

  companion object {
    const val ACTION_MESSAGES_UPDATED = "com.example.ACTION_MESSAGES_UPDATED"
  }
}
