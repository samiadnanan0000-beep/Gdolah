package com.example

import android.Manifest
import android.app.Activity
import android.app.DatePickerDialog
import android.app.TimePickerDialog
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.provider.ContactsContract
import android.telephony.SmsMessage
import android.text.Editable
import android.text.TextWatcher
import android.text.format.DateFormat
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.updatePadding
import androidx.lifecycle.lifecycleScope
import com.example.data.SmsRepository
import com.example.databinding.ActivityScheduleEditBinding
import com.example.model.RecurrenceType
import com.example.model.ScheduledSms
import com.example.model.SmsStatus
import com.google.android.material.snackbar.Snackbar
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale
import kotlinx.coroutines.launch

class ScheduleEditActivity : AppCompatActivity() {

  private lateinit var binding: ActivityScheduleEditBinding
  private lateinit var repository: SmsRepository

  private var editingSmsId: Long = -1L
  private var isRescheduleMode: Boolean = false
  private var existingSms: ScheduledSms? = null

  private val selectedCalendar: Calendar =
    Calendar.getInstance().apply {
      add(Calendar.MINUTE, 5)
      set(Calendar.SECOND, 0)
      set(Calendar.MILLISECOND, 0)
    }

  private val dateDisplayFormat = SimpleDateFormat("yyyy/MM/dd", Locale("ar"))
  private val timeDisplayFormat = SimpleDateFormat("hh:mm a", Locale("ar"))

  private val contactsPermissionLauncher =
    registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
      if (granted) {
        launchContactsPicker()
      } else {
        Snackbar.make(
            binding.rootEditCoordinator,
            R.string.contacts_permission_denied,
            Snackbar.LENGTH_LONG,
          )
          .show()
      }
    }

  private val contactPickerLauncher =
    registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
      if (result.resultCode == Activity.RESULT_OK) {
        val uri = result.data?.data ?: return@registerForActivityResult
        readSelectedContact(uri)
      }
    }

  private val smsPermissionLauncher =
    registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
      if (granted) {
        attemptSave()
      } else {
        Snackbar.make(
            binding.rootEditCoordinator,
            R.string.validation_sms_permission_required,
            Snackbar.LENGTH_LONG,
          )
          .show()
      }
    }

  override fun onCreate(savedInstanceState: Bundle?) {
    super.onCreate(savedInstanceState)
    WindowCompat.setDecorFitsSystemWindows(window, false)
    binding = ActivityScheduleEditBinding.inflate(layoutInflater)
    setContentView(binding.root)

    repository = SmsRepository(this)
    editingSmsId = intent.getLongExtra(EXTRA_SMS_ID, -1L)
    isRescheduleMode = intent.getBooleanExtra(EXTRA_RESCHEDULE_MODE, false)

    applyWindowInsets()
    setupToolbar()
    setupListeners()
    updateDateTimeButtons()
    updateCharCounter("")

    if (editingSmsId > 0L) {
      loadExistingSms(editingSmsId)
    }
  }

  private fun applyWindowInsets() {
    ViewCompat.setOnApplyWindowInsetsListener(binding.rootEditCoordinator) { _, insets ->
      val sysBars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
      val ime = insets.getInsets(WindowInsetsCompat.Type.ime())
      binding.appBarEdit.updatePadding(top = sysBars.top)
      binding.scrollEdit.updatePadding(bottom = maxOf(sysBars.bottom, ime.bottom))
      insets
    }
  }

  private fun setupToolbar() {
    binding.toolbarEdit.title =
      if (editingSmsId > 0L && !isRescheduleMode) {
        getString(R.string.title_edit_sms)
      } else {
        getString(R.string.title_new_sms)
      }
    binding.toolbarEdit.setNavigationOnClickListener { finish() }
  }

  private fun setupListeners() {
    binding.btnPickContact.setOnClickListener { onPickContactClicked() }

    binding.btnPickDate.setOnClickListener { showDatePicker() }
    binding.btnPickTime.setOnClickListener { showTimePicker() }

    binding.etMessageBody.addTextChangedListener(
      object : TextWatcher {
        override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit

        override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
          updateCharCounter(s?.toString().orEmpty())
        }

        override fun afterTextChanged(s: Editable?) = Unit
      }
    )

    binding.btnSaveSchedule.setOnClickListener { attemptSave() }
  }

  private fun loadExistingSms(id: Long) {
    lifecycleScope.launch {
      val sms = repository.getMessageById(id) ?: return@launch
      existingSms = sms
      binding.etPhone.setText(sms.phoneNumber)
      binding.etRecipientName.setText(sms.recipientName.orEmpty())
      binding.etMessageBody.setText(sms.messageBody)

      if (!isRescheduleMode && sms.scheduledTimeMillis > System.currentTimeMillis()) {
        selectedCalendar.timeInMillis = sms.scheduledTimeMillis
      } else {
        selectedCalendar.timeInMillis = System.currentTimeMillis()
        selectedCalendar.add(Calendar.MINUTE, 5)
        selectedCalendar.set(Calendar.SECOND, 0)
        selectedCalendar.set(Calendar.MILLISECOND, 0)
      }
      updateDateTimeButtons()

      val recurrenceChipId =
        when (sms.recurrenceType) {
          RecurrenceType.ONCE -> R.id.chipRecurrenceOnce
          RecurrenceType.DAILY -> R.id.chipRecurrenceDaily
          RecurrenceType.WEEKLY -> R.id.chipRecurrenceWeekly
          RecurrenceType.MONTHLY -> R.id.chipRecurrenceMonthly
        }
      binding.chipGroupRecurrence.check(recurrenceChipId)

      if (!isRescheduleMode) {
        binding.btnSaveSchedule.setText(R.string.btn_update_schedule)
      }
    }
  }

  private fun onPickContactClicked() {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
      val granted =
        ContextCompat.checkSelfPermission(this, Manifest.permission.READ_CONTACTS) ==
          PackageManager.PERMISSION_GRANTED
      if (!granted) {
        if (shouldShowRequestPermissionRationale(Manifest.permission.READ_CONTACTS)) {
          AlertDialog.Builder(this)
            .setTitle(R.string.btn_pick_contact)
            .setMessage(R.string.permission_banner_desc)
            .setPositiveButton(R.string.btn_ok) { _, _ ->
              contactsPermissionLauncher.launch(Manifest.permission.READ_CONTACTS)
            }
            .setNegativeButton(R.string.btn_cancel, null)
            .show()
        } else {
          contactsPermissionLauncher.launch(Manifest.permission.READ_CONTACTS)
        }
        return
      }
    }
    launchContactsPicker()
  }

  private fun launchContactsPicker() {
    val intent =
      Intent(Intent.ACTION_PICK, ContactsContract.CommonDataKinds.Phone.CONTENT_URI)
    try {
      contactPickerLauncher.launch(intent)
    } catch (_: Exception) {
      Snackbar.make(binding.rootEditCoordinator, R.string.contact_pick_failed, Snackbar.LENGTH_SHORT)
        .show()
    }
  }

  private fun readSelectedContact(contactUri: android.net.Uri) {
    val projection =
      arrayOf(
        ContactsContract.CommonDataKinds.Phone.NUMBER,
        ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME,
      )
    try {
      val cursor = contentResolver.query(contactUri, projection, null, null, null)
      if (cursor != null) {
        try {
          if (cursor.moveToFirst()) {
            val numberIdx = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Phone.NUMBER)
            val nameIdx = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME)
            val rawNumber = if (numberIdx >= 0) cursor.getString(numberIdx) else null
            val displayName = if (nameIdx >= 0) cursor.getString(nameIdx) else null
            if (!rawNumber.isNullOrBlank()) {
              binding.etPhone.setText(rawNumber.replace("\\s+".toRegex(), ""))
            }
            if (!displayName.isNullOrBlank()) {
              binding.etRecipientName.setText(displayName)
            }
            return
          }
        } finally {
          cursor.close()
        }
      }
      Snackbar.make(binding.rootEditCoordinator, R.string.contact_pick_failed, Snackbar.LENGTH_SHORT)
        .show()
    } catch (_: SecurityException) {
      Snackbar.make(
          binding.rootEditCoordinator,
          R.string.contacts_permission_denied,
          Snackbar.LENGTH_SHORT,
        )
        .show()
    }
  }

  private fun showDatePicker() {
    val dialog =
      DatePickerDialog(
        this,
        { _, year, month, dayOfMonth ->
          selectedCalendar.set(Calendar.YEAR, year)
          selectedCalendar.set(Calendar.MONTH, month)
          selectedCalendar.set(Calendar.DAY_OF_MONTH, dayOfMonth)
          updateDateTimeButtons()
        },
        selectedCalendar.get(Calendar.YEAR),
        selectedCalendar.get(Calendar.MONTH),
        selectedCalendar.get(Calendar.DAY_OF_MONTH),
      )
    dialog.datePicker.minDate = System.currentTimeMillis() - 60_000L
    dialog.show()
  }

  private fun showTimePicker() {
    val is24Hour = DateFormat.is24HourFormat(this)
    TimePickerDialog(
        this,
        { _, hourOfDay, minute ->
          selectedCalendar.set(Calendar.HOUR_OF_DAY, hourOfDay)
          selectedCalendar.set(Calendar.MINUTE, minute)
          selectedCalendar.set(Calendar.SECOND, 0)
          selectedCalendar.set(Calendar.MILLISECOND, 0)
          updateDateTimeButtons()
        },
        selectedCalendar.get(Calendar.HOUR_OF_DAY),
        selectedCalendar.get(Calendar.MINUTE),
        is24Hour,
      )
      .show()
  }

  private fun updateDateTimeButtons() {
    binding.btnPickDate.text = dateDisplayFormat.format(selectedCalendar.time)
    binding.btnPickTime.text = timeDisplayFormat.format(selectedCalendar.time)
  }

  private fun updateCharCounter(text: String) {
    if (text.isEmpty()) {
      binding.tvCharCounter.text =
        getString(R.string.char_counter_format, 0, 1, getString(R.string.encoding_arabic))
      return
    }
    val metrics = SmsMessage.calculateLength(text, false)
    val partsCount = metrics[0].coerceAtLeast(1)
    val codeUnitSize = metrics[3]
    val encodingLabel =
      if (codeUnitSize == SmsMessage.ENCODING_7BIT) {
        getString(R.string.encoding_gsm)
      } else {
        getString(R.string.encoding_arabic)
      }
    binding.tvCharCounter.text =
      getString(R.string.char_counter_format, text.length, partsCount, encodingLabel)
  }

  private fun selectedRecurrence(): RecurrenceType {
    return when (binding.chipGroupRecurrence.checkedChipId) {
      R.id.chipRecurrenceDaily -> RecurrenceType.DAILY
      R.id.chipRecurrenceWeekly -> RecurrenceType.WEEKLY
      R.id.chipRecurrenceMonthly -> RecurrenceType.MONTHLY
      else -> RecurrenceType.ONCE
    }
  }

  private fun attemptSave() {
    val phone = binding.etPhone.text?.toString()?.trim().orEmpty()
    val name = binding.etRecipientName.text?.toString()?.trim()?.takeIf { it.isNotEmpty() }
    val body = binding.etMessageBody.text?.toString()?.trim().orEmpty()

    if (phone.length < 3) {
      binding.tilPhone.error = getString(R.string.validation_empty_phone)
      return
    } else {
      binding.tilPhone.error = null
    }

    if (body.isEmpty()) {
      binding.tilMessageBody.error = getString(R.string.validation_empty_message)
      return
    } else {
      binding.tilMessageBody.error = null
    }

    if (selectedCalendar.timeInMillis <= System.currentTimeMillis()) {
      Snackbar.make(binding.rootEditCoordinator, R.string.validation_past_time, Snackbar.LENGTH_LONG)
        .show()
      return
    }

    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
      val hasSmsPermission =
        ContextCompat.checkSelfPermission(this, Manifest.permission.SEND_SMS) ==
          PackageManager.PERMISSION_GRANTED
      if (!hasSmsPermission) {
        AlertDialog.Builder(this)
          .setTitle(R.string.permission_banner_title)
          .setMessage(R.string.permission_banner_desc)
          .setPositiveButton(R.string.btn_grant_sms_permission) { _, _ ->
            smsPermissionLauncher.launch(Manifest.permission.SEND_SMS)
          }
          .setNegativeButton(R.string.btn_cancel, null)
          .show()
        return
      }
    }

    binding.btnSaveSchedule.isEnabled = false
    val recurrence = selectedRecurrence()
    val triggerAt = selectedCalendar.timeInMillis

    lifecycleScope.launch {
      val existing = existingSms
      val exactUsed: Boolean
      if (existing != null && !isRescheduleMode) {
        val updated =
          existing.copy(
            recipientName = name,
            phoneNumber = phone,
            messageBody = body,
            scheduledTimeMillis = triggerAt,
            recurrenceType = recurrence,
            status = SmsStatus.SCHEDULED,
          )
        exactUsed = repository.updateScheduledMessage(updated)
        Toast.makeText(this@ScheduleEditActivity, R.string.msg_updated_success, Toast.LENGTH_SHORT)
          .show()
      } else {
        val newSms =
          ScheduledSms(
            recipientName = name,
            phoneNumber = phone,
            messageBody = body,
            scheduledTimeMillis = triggerAt,
            recurrenceType = recurrence,
            status = SmsStatus.SCHEDULED,
          )
        exactUsed = repository.scheduleNewMessage(newSms).second
        val feedbackRes =
          if (exactUsed) R.string.msg_scheduled_success else R.string.msg_scheduled_inexact_warning
        Toast.makeText(
            this@ScheduleEditActivity,
            feedbackRes,
            if (exactUsed) Toast.LENGTH_SHORT else Toast.LENGTH_LONG,
          )
          .show()
      }
      finish()
    }
  }

  companion object {
    const val EXTRA_SMS_ID = "extra_sms_id"
    const val EXTRA_RESCHEDULE_MODE = "extra_reschedule_mode"
  }
}
