package com.example.model

import java.util.Calendar

enum class SmsStatus(val dbValue: String) {
  SCHEDULED("SCHEDULED"),
  SENDING("SENDING"),
  SENT("SENT"),
  FAILED("FAILED");

  companion object {
    fun fromDb(value: String?): SmsStatus {
      return values().firstOrNull { it.dbValue == value } ?: SCHEDULED
    }
  }
}

enum class RecurrenceType(val dbValue: String) {
  ONCE("ONCE"),
  DAILY("DAILY"),
  WEEKLY("WEEKLY"),
  MONTHLY("MONTHLY");

  fun computeNextTriggerMillis(fromMillis: Long): Long? {
    if (this == ONCE) return null
    val cal = Calendar.getInstance().apply { timeInMillis = fromMillis }
    when (this) {
      DAILY -> cal.add(Calendar.DAY_OF_YEAR, 1)
      WEEKLY -> cal.add(Calendar.WEEK_OF_YEAR, 1)
      MONTHLY -> cal.add(Calendar.MONTH, 1)
      ONCE -> return null
    }
    return cal.timeInMillis
  }

  companion object {
    fun fromDb(value: String?): RecurrenceType {
      return values().firstOrNull { it.dbValue == value } ?: ONCE
    }
  }
}

data class ScheduledSms(
  val id: Long = 0L,
  val recipientName: String? = null,
  val phoneNumber: String,
  val messageBody: String,
  val scheduledTimeMillis: Long,
  val recurrenceType: RecurrenceType = RecurrenceType.ONCE,
  val status: SmsStatus = SmsStatus.SCHEDULED,
  val failureReason: String? = null,
  val partsTotal: Int = 1,
  val partsCompleted: Int = 0,
  val partsFailed: Int = 0,
  val createdAtMillis: Long = System.currentTimeMillis(),
  val sentAtMillis: Long? = null,
)
