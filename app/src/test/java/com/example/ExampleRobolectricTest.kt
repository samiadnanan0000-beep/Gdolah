package com.example

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.data.SmsDbHelper
import com.example.model.RecurrenceType
import com.example.model.ScheduledSms
import com.example.model.SmsStatus
import java.util.Calendar
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ExampleRobolectricTest {

  @Test
  fun `app name matches Mirsal`() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    assertEquals("مِرسال", context.getString(R.string.app_name))
  }

  @Test
  fun `sqlite crud and multipart result transitions work`() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val dbHelper = SmsDbHelper(context)
    val triggerAt = System.currentTimeMillis() + 60_000L

    val id =
      dbHelper.insert(
        ScheduledSms(
          recipientName = "سعيد",
          phoneNumber = "+966500000000",
          messageBody = "رسالة اختبار مجدولة",
          scheduledTimeMillis = triggerAt,
          recurrenceType = RecurrenceType.DAILY,
        )
      )
    assertTrue(id > 0L)

    val loaded = dbHelper.getById(id)
    assertNotNull(loaded)
    assertEquals(SmsStatus.SCHEDULED, loaded?.status)

    dbHelper.markSending(id, partsTotal = 2)
    val part1 = dbHelper.recordPartResult(id, success = true, failureReason = null)
    assertEquals(SmsStatus.SENDING, part1?.status)

    val part2 = dbHelper.recordPartResult(id, success = true, failureReason = null)
    assertEquals(SmsStatus.SENT, part2?.status)
    assertNotNull(part2?.sentAtMillis)

    dbHelper.deleteById(id)
    assertNull(dbHelper.getById(id))
  }

  @Test
  fun `recurrence computes next trigger accurately`() {
    val cal =
      Calendar.getInstance().apply {
        set(2026, Calendar.JANUARY, 15, 9, 30, 0)
        set(Calendar.MILLISECOND, 0)
      }
    val base = cal.timeInMillis

    assertNull(RecurrenceType.ONCE.computeNextTriggerMillis(base))

    val nextDaily = RecurrenceType.DAILY.computeNextTriggerMillis(base)!!
    assertEquals(24 * 60 * 60 * 1000L, nextDaily - base)

    val nextWeekly = RecurrenceType.WEEKLY.computeNextTriggerMillis(base)!!
    assertEquals(7L * 24 * 60 * 60 * 1000L, nextWeekly - base)

    val nextMonthly = RecurrenceType.MONTHLY.computeNextTriggerMillis(base)!!
    val monthlyCal = Calendar.getInstance().apply { timeInMillis = nextMonthly }
    assertEquals(Calendar.FEBRUARY, monthlyCal.get(Calendar.MONTH))
    assertEquals(15, monthlyCal.get(Calendar.DAY_OF_MONTH))
  }
}
