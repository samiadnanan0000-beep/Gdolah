package com.example.scheduler

import android.app.Activity
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.telephony.SmsManager
import com.example.R
import com.example.data.SmsRepository
import com.example.model.SmsStatus
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

class SmsSentStatusReceiver : BroadcastReceiver() {
  override fun onReceive(context: Context, intent: Intent) {
    if (intent.action != ACTION_SMS_SENT) return
    val smsId = intent.getLongExtra(EXTRA_SMS_ID, -1L)
    if (smsId <= 0L) return

    val resultCode = resultCode
    val errorCode = intent.getIntExtra("errorCode", -1)
    val appContext = context.applicationContext
    val pendingResult = goAsync()

    CoroutineScope(Dispatchers.IO).launch {
      try {
        val isSuccess = resultCode == Activity.RESULT_OK
        val failureReason =
          if (isSuccess) null else mapFailureReason(appContext, resultCode, errorCode)
        val repository = SmsRepository(appContext)
        val updated = repository.recordPartResultSync(smsId, isSuccess, failureReason)
        if (updated != null && updated.status != SmsStatus.SENDING) {
          NotificationHelper(appContext).showSendResultNotification(updated)
        }
      } finally {
        pendingResult.finish()
      }
    }
  }

  private fun mapFailureReason(context: Context, resultCode: Int, errorCode: Int): String {
    return when (resultCode) {
      SmsManager.RESULT_ERROR_GENERIC_FAILURE -> {
        if (errorCode > 0) {
          context.getString(R.string.error_generic_with_code, errorCode)
        } else {
          context.getString(R.string.error_generic_failure)
        }
      }
      SmsManager.RESULT_ERROR_RADIO_OFF -> context.getString(R.string.error_radio_off)
      SmsManager.RESULT_ERROR_NULL_PDU -> context.getString(R.string.error_null_pdu)
      SmsManager.RESULT_ERROR_NO_SERVICE -> context.getString(R.string.error_no_service)
      29, 30, 31, 32 -> context.getString(R.string.error_short_code_blocked)
      else -> {
        if (resultCode == 5) { // SmsManager.RESULT_ERROR_LIMIT_EXCEEDED (API 29+)
          context.getString(R.string.error_limit_exceeded)
        } else {
          context.getString(R.string.error_unknown_with_code, resultCode)
        }
      }
    }
  }

  companion object {
    const val ACTION_SMS_SENT = "com.example.ACTION_SMS_SENT"
    const val EXTRA_SMS_ID = "extra_sms_id"
    const val EXTRA_PART_INDEX = "extra_part_index"
  }
}
