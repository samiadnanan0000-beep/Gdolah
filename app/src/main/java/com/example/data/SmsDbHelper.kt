package com.example.data

import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import com.example.model.RecurrenceType
import com.example.model.ScheduledSms
import com.example.model.SmsStatus

class SmsDbHelper(context: Context) :
  SQLiteOpenHelper(context.applicationContext, DATABASE_NAME, null, DATABASE_VERSION) {

  override fun onCreate(db: SQLiteDatabase) {
    db.execSQL(
      """
      CREATE TABLE $TABLE_MESSAGES (
        $COL_ID INTEGER PRIMARY KEY AUTOINCREMENT,
        $COL_RECIPIENT_NAME TEXT,
        $COL_PHONE_NUMBER TEXT NOT NULL,
        $COL_MESSAGE_BODY TEXT NOT NULL,
        $COL_SCHEDULED_AT INTEGER NOT NULL,
        $COL_RECURRENCE TEXT NOT NULL,
        $COL_STATUS TEXT NOT NULL,
        $COL_FAILURE_REASON TEXT,
        $COL_PARTS_TOTAL INTEGER NOT NULL DEFAULT 1,
        $COL_PARTS_COMPLETED INTEGER NOT NULL DEFAULT 0,
        $COL_PARTS_FAILED INTEGER NOT NULL DEFAULT 0,
        $COL_CREATED_AT INTEGER NOT NULL,
        $COL_SENT_AT INTEGER
      )
      """.trimIndent()
    )
    db.execSQL(
      "CREATE INDEX idx_status_scheduled ON $TABLE_MESSAGES($COL_STATUS, $COL_SCHEDULED_AT)"
    )
  }

  override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
    db.execSQL("DROP TABLE IF EXISTS $TABLE_MESSAGES")
    onCreate(db)
  }

  fun insert(sms: ScheduledSms): Long {
    val values = toContentValues(sms)
    return writableDatabase.insertOrThrow(TABLE_MESSAGES, null, values)
  }

  fun update(sms: ScheduledSms): Int {
    val values = toContentValues(sms)
    return writableDatabase.update(
      TABLE_MESSAGES,
      values,
      "$COL_ID = ?",
      arrayOf(sms.id.toString()),
    )
  }

  fun deleteById(id: Long): Int {
    return writableDatabase.delete(
      TABLE_MESSAGES,
      "$COL_ID = ?",
      arrayOf(id.toString()),
    )
  }

  fun getById(id: Long): ScheduledSms? {
    val cursor =
      readableDatabase.query(
        TABLE_MESSAGES,
        null,
        "$COL_ID = ?",
        arrayOf(id.toString()),
        null,
        null,
        null,
      )
    try {
      return if (cursor.moveToFirst()) fromCursor(cursor) else null
    } finally {
      cursor.close()
    }
  }

  fun getAll(): List<ScheduledSms> {
    val list = mutableListOf<ScheduledSms>()
    val cursor =
      readableDatabase.query(
        TABLE_MESSAGES,
        null,
        null,
        null,
        null,
        null,
        "CASE WHEN $COL_STATUS = 'SCHEDULED' THEN 0 WHEN $COL_STATUS = 'SENDING' THEN 1 ELSE 2 END ASC, $COL_SCHEDULED_AT ASC",
      )
    try {
      while (cursor.moveToNext()) {
        list.add(fromCursor(cursor))
      }
    } finally {
      cursor.close()
    }
    return list
  }

  fun getPendingScheduled(): List<ScheduledSms> {
    val list = mutableListOf<ScheduledSms>()
    val cursor =
      readableDatabase.query(
        TABLE_MESSAGES,
        null,
        "$COL_STATUS = ?",
        arrayOf(SmsStatus.SCHEDULED.dbValue),
        null,
        null,
        "$COL_SCHEDULED_AT ASC",
      )
    try {
      while (cursor.moveToNext()) {
        list.add(fromCursor(cursor))
      }
    } finally {
      cursor.close()
    }
    return list
  }

  fun markSending(id: Long, partsTotal: Int) {
    val values =
      ContentValues().apply {
        put(COL_STATUS, SmsStatus.SENDING.dbValue)
        putNull(COL_FAILURE_REASON)
        put(COL_PARTS_TOTAL, partsTotal.coerceAtLeast(1))
        put(COL_PARTS_COMPLETED, 0)
        put(COL_PARTS_FAILED, 0)
      }
    writableDatabase.update(TABLE_MESSAGES, values, "$COL_ID = ?", arrayOf(id.toString()))
  }

  fun markFailed(id: Long, reason: String) {
    val values =
      ContentValues().apply {
        put(COL_STATUS, SmsStatus.FAILED.dbValue)
        put(COL_FAILURE_REASON, reason)
      }
    writableDatabase.update(TABLE_MESSAGES, values, "$COL_ID = ?", arrayOf(id.toString()))
  }

  /**
   * Records the result of a single SMS part and returns the updated [ScheduledSms] once updated.
   * Thread-safe via synchronized transaction.
   */
  @Synchronized
  fun recordPartResult(id: Long, success: Boolean, failureReason: String?): ScheduledSms? {
    val db = writableDatabase
    db.beginTransaction()
    try {
      val current = getById(id) ?: return null
      val newCompleted = current.partsCompleted + 1
      val newFailed = current.partsFailed + if (success) 0 else 1
      val combinedReason =
        when {
          success -> current.failureReason
          current.failureReason.isNullOrBlank() -> failureReason
          else -> current.failureReason
        }
      val allDone = newCompleted >= current.partsTotal.coerceAtLeast(1)
      val newStatus =
        when {
          !allDone -> SmsStatus.SENDING
          newFailed > 0 -> SmsStatus.FAILED
          else -> SmsStatus.SENT
        }
      val sentAt = if (newStatus == SmsStatus.SENT) System.currentTimeMillis() else current.sentAtMillis

      val values =
        ContentValues().apply {
          put(COL_PARTS_COMPLETED, newCompleted)
          put(COL_PARTS_FAILED, newFailed)
          put(COL_STATUS, newStatus.dbValue)
          if (combinedReason != null) {
            put(COL_FAILURE_REASON, combinedReason)
          } else {
            putNull(COL_FAILURE_REASON)
          }
          if (sentAt != null) {
            put(COL_SENT_AT, sentAt)
          }
        }
      db.update(TABLE_MESSAGES, values, "$COL_ID = ?", arrayOf(id.toString()))
      db.setTransactionSuccessful()
      return current.copy(
        partsCompleted = newCompleted,
        partsFailed = newFailed,
        status = newStatus,
        failureReason = combinedReason,
        sentAtMillis = sentAt,
      )
    } finally {
      db.endTransaction()
    }
  }

  private fun toContentValues(sms: ScheduledSms): ContentValues {
    return ContentValues().apply {
      if (sms.recipientName.isNullOrBlank()) {
        putNull(COL_RECIPIENT_NAME)
      } else {
        put(COL_RECIPIENT_NAME, sms.recipientName.trim())
      }
      put(COL_PHONE_NUMBER, sms.phoneNumber.trim())
      put(COL_MESSAGE_BODY, sms.messageBody)
      put(COL_SCHEDULED_AT, sms.scheduledTimeMillis)
      put(COL_RECURRENCE, sms.recurrenceType.dbValue)
      put(COL_STATUS, sms.status.dbValue)
      if (sms.failureReason.isNullOrBlank()) {
        putNull(COL_FAILURE_REASON)
      } else {
        put(COL_FAILURE_REASON, sms.failureReason)
      }
      put(COL_PARTS_TOTAL, sms.partsTotal)
      put(COL_PARTS_COMPLETED, sms.partsCompleted)
      put(COL_PARTS_FAILED, sms.partsFailed)
      put(COL_CREATED_AT, sms.createdAtMillis)
      if (sms.sentAtMillis != null) {
        put(COL_SENT_AT, sms.sentAtMillis)
      } else {
        putNull(COL_SENT_AT)
      }
    }
  }

  private fun fromCursor(cursor: Cursor): ScheduledSms {
    val recipientIdx = cursor.getColumnIndexOrThrow(COL_RECIPIENT_NAME)
    val failureIdx = cursor.getColumnIndexOrThrow(COL_FAILURE_REASON)
    val sentAtIdx = cursor.getColumnIndexOrThrow(COL_SENT_AT)
    return ScheduledSms(
      id = cursor.getLong(cursor.getColumnIndexOrThrow(COL_ID)),
      recipientName = if (cursor.isNull(recipientIdx)) null else cursor.getString(recipientIdx),
      phoneNumber = cursor.getString(cursor.getColumnIndexOrThrow(COL_PHONE_NUMBER)),
      messageBody = cursor.getString(cursor.getColumnIndexOrThrow(COL_MESSAGE_BODY)),
      scheduledTimeMillis = cursor.getLong(cursor.getColumnIndexOrThrow(COL_SCHEDULED_AT)),
      recurrenceType =
        RecurrenceType.fromDb(cursor.getString(cursor.getColumnIndexOrThrow(COL_RECURRENCE))),
      status = SmsStatus.fromDb(cursor.getString(cursor.getColumnIndexOrThrow(COL_STATUS))),
      failureReason = if (cursor.isNull(failureIdx)) null else cursor.getString(failureIdx),
      partsTotal = cursor.getInt(cursor.getColumnIndexOrThrow(COL_PARTS_TOTAL)),
      partsCompleted = cursor.getInt(cursor.getColumnIndexOrThrow(COL_PARTS_COMPLETED)),
      partsFailed = cursor.getInt(cursor.getColumnIndexOrThrow(COL_PARTS_FAILED)),
      createdAtMillis = cursor.getLong(cursor.getColumnIndexOrThrow(COL_CREATED_AT)),
      sentAtMillis = if (cursor.isNull(sentAtIdx)) null else cursor.getLong(sentAtIdx),
    )
  }

  companion object {
    private const val DATABASE_NAME = "mirsal_sms.db"
    private const val DATABASE_VERSION = 1

    const val TABLE_MESSAGES = "scheduled_messages"
    const val COL_ID = "id"
    const val COL_RECIPIENT_NAME = "recipient_name"
    const val COL_PHONE_NUMBER = "phone_number"
    const val COL_MESSAGE_BODY = "message_body"
    const val COL_SCHEDULED_AT = "scheduled_at_millis"
    const val COL_RECURRENCE = "recurrence_type"
    const val COL_STATUS = "status"
    const val COL_FAILURE_REASON = "failure_reason"
    const val COL_PARTS_TOTAL = "parts_total"
    const val COL_PARTS_COMPLETED = "parts_completed"
    const val COL_PARTS_FAILED = "parts_failed"
    const val COL_CREATED_AT = "created_at_millis"
    const val COL_SENT_AT = "sent_at_millis"
  }
}
