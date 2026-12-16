package com.example

import android.Manifest
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.View
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.updatePadding
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import com.example.data.SmsRepository
import com.example.databinding.ActivityMainBinding
import com.example.model.ScheduledSms
import com.example.model.SmsStatus
import com.example.scheduler.AlarmScheduler
import com.example.scheduler.NotificationHelper
import com.example.ui.SmsMessageAdapter
import com.google.android.material.snackbar.Snackbar
import kotlinx.coroutines.launch

class MainActivity : AppCompatActivity() {

  private lateinit var binding: ActivityMainBinding
  private lateinit var repository: SmsRepository
  private lateinit var adapter: SmsMessageAdapter

  private var allMessages: List<ScheduledSms> = emptyList()
  private var activeFilter: SmsStatus? = null
  private var userDismissedBanner = false

  private val smsPermissionLauncher =
    registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
      refreshPermissionBanner()
      if (!granted) {
        Snackbar.make(
            binding.rootCoordinator,
            R.string.validation_sms_permission_required,
            Snackbar.LENGTH_LONG,
          )
          .show()
      }
    }

  private val notificationPermissionLauncher =
    registerForActivityResult(ActivityResultContracts.RequestPermission()) {
      refreshPermissionBanner()
    }

  private val messagesUpdatedReceiver =
    object : BroadcastReceiver() {
      override fun onReceive(context: Context?, intent: Intent?) {
        if (intent?.action == SmsRepository.ACTION_MESSAGES_UPDATED) {
          loadMessages()
        }
      }
    }

  override fun onCreate(savedInstanceState: Bundle?) {
    super.onCreate(savedInstanceState)
    WindowCompat.setDecorFitsSystemWindows(window, false)
    binding = ActivityMainBinding.inflate(layoutInflater)
    setContentView(binding.root)

    repository = SmsRepository(this)
    NotificationHelper(this).ensureChannel()

    applyWindowInsets()
    setupRecyclerView()
    setupFilterChips()
    setupButtons()
  }

  override fun onStart() {
    super.onStart()
    val filter = IntentFilter(SmsRepository.ACTION_MESSAGES_UPDATED)
    ContextCompat.registerReceiver(
      this,
      messagesUpdatedReceiver,
      filter,
      ContextCompat.RECEIVER_NOT_EXPORTED,
    )
  }

  override fun onStop() {
    super.onStop()
    try {
      unregisterReceiver(messagesUpdatedReceiver)
    } catch (_: IllegalArgumentException) {
      // Ignore if receiver was not registered.
    }
  }

  override fun onResume() {
    super.onResume()
    refreshPermissionBanner()
    loadMessages()
  }

  private fun applyWindowInsets() {
    val initialFabBottomMargin =
      (binding.fabNewMessage.layoutParams as? android.view.ViewGroup.MarginLayoutParams)
        ?.bottomMargin ?: 0

    ViewCompat.setOnApplyWindowInsetsListener(binding.rootCoordinator) { _, insets ->
      val sysBars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
      binding.appBarLayout.updatePadding(top = sysBars.top)
      binding.recyclerMessages.updatePadding(
        bottom = sysBars.bottom + resources.getDimensionPixelSize(R.dimen.list_bottom_padding)
      )
      val fabParams =
        binding.fabNewMessage.layoutParams as? android.view.ViewGroup.MarginLayoutParams
      if (fabParams != null) {
        fabParams.bottomMargin = initialFabBottomMargin + sysBars.bottom
        binding.fabNewMessage.layoutParams = fabParams
      }
      insets
    }
  }

  private fun setupRecyclerView() {
    adapter =
      SmsMessageAdapter(
        onEditClick = { sms -> openEditor(smsId = sms.id, rescheduleOnly = false) },
        onRescheduleClick = { sms -> openEditor(smsId = sms.id, rescheduleOnly = true) },
        onDeleteClick = { sms -> confirmDelete(sms) },
      )
    binding.recyclerMessages.layoutManager = LinearLayoutManager(this)
    binding.recyclerMessages.adapter = adapter
  }

  private fun setupFilterChips() {
    binding.chipGroupFilter.setOnCheckedStateChangeListener { _, checkedIds ->
      val checkedId = checkedIds.firstOrNull() ?: R.id.chipFilterAll
      activeFilter =
        when (checkedId) {
          R.id.chipFilterScheduled -> SmsStatus.SCHEDULED
          R.id.chipFilterSent -> SmsStatus.SENT
          R.id.chipFilterFailed -> SmsStatus.FAILED
          else -> null
        }
      applyFilter()
    }
  }

  private fun setupButtons() {
    binding.fabNewMessage.setOnClickListener {
      openEditor(smsId = -1L, rescheduleOnly = false)
    }

    binding.btnInfoDialog.setOnClickListener { showPermissionsAndLimitsDialog() }

    binding.btnDismissBanner.setOnClickListener {
      userDismissedBanner = true
      binding.cardPermissions.visibility = View.GONE
    }

    binding.btnGrantSms.setOnClickListener {
      if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
        smsPermissionLauncher.launch(Manifest.permission.SEND_SMS)
      }
    }

    binding.btnGrantExactAlarm.setOnClickListener {
      if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        val intent =
          Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM).apply {
            data = Uri.parse("package:$packageName")
          }
        try {
          startActivity(intent)
        } catch (_: Exception) {
          startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName")))
        }
      }
    }

    binding.btnGrantNotifications.setOnClickListener {
      if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
      }
    }
  }

  private fun refreshPermissionBanner() {
    val hasSendSms =
      ContextCompat.checkSelfPermission(this, Manifest.permission.SEND_SMS) ==
        PackageManager.PERMISSION_GRANTED
    val hasExactAlarm = AlarmScheduler.canScheduleExactAlarms(this)
    val hasNotifications =
      Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
        ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) ==
          PackageManager.PERMISSION_GRANTED

    val needsAnyAction = !hasSendSms || !hasExactAlarm || !hasNotifications

    if (!needsAnyAction) {
      binding.cardPermissions.visibility = View.GONE
      return
    }

    if (userDismissedBanner) {
      binding.cardPermissions.visibility = View.GONE
      return
    }

    binding.cardPermissions.visibility = View.VISIBLE
    binding.btnGrantSms.visibility =
      if (!hasSendSms && Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) View.VISIBLE else View.GONE
    binding.btnGrantExactAlarm.visibility =
      if (!hasExactAlarm && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) View.VISIBLE else View.GONE
    binding.btnGrantNotifications.visibility =
      if (!hasNotifications && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        View.VISIBLE
      } else {
        View.GONE
      }

    val extraNotes = buildList {
      if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && !hasExactAlarm) {
        add(getString(R.string.permission_exact_alarm_note))
      }
      if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && !hasNotifications) {
        add(getString(R.string.permission_notif_note))
      }
    }
    if (extraNotes.isNotEmpty()) {
      binding.tvPermissionExtraNotes.visibility = View.VISIBLE
      binding.tvPermissionExtraNotes.text = extraNotes.joinToString("\n")
    } else {
      binding.tvPermissionExtraNotes.visibility = View.GONE
    }
  }

  private fun showPermissionsAndLimitsDialog() {
    val builder =
      AlertDialog.Builder(this)
        .setTitle(R.string.dialog_permissions_title)
        .setMessage(R.string.dialog_permissions_body)
        .setPositiveButton(R.string.btn_ok, null)

    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
      builder.setNeutralButton(R.string.btn_battery_settings) { _, _ ->
        try {
          startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
        } catch (_: Exception) {
          startActivity(
            Intent(
              Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
              Uri.parse("package:$packageName"),
            )
          )
        }
      }
    }
    builder.show()
  }

  private fun loadMessages() {
    lifecycleScope.launch {
      allMessages = repository.getAllMessages()
      updateFilterCounts()
      applyFilter()
    }
  }

  private fun updateFilterCounts() {
    val totalCount = allMessages.size
    val scheduledCount = allMessages.count { it.status == SmsStatus.SCHEDULED }
    val sentCount = allMessages.count { it.status == SmsStatus.SENT }
    val failedCount = allMessages.count { it.status == SmsStatus.FAILED }

    binding.chipFilterAll.text = getString(R.string.filter_all, totalCount)
    binding.chipFilterScheduled.text = getString(R.string.filter_scheduled, scheduledCount)
    binding.chipFilterSent.text = getString(R.string.filter_sent, sentCount)
    binding.chipFilterFailed.text = getString(R.string.filter_failed, failedCount)
  }

  private fun applyFilter() {
    val filtered =
      when (val filter = activeFilter) {
        null -> allMessages
        else -> allMessages.filter { it.status == filter }
      }
    adapter.submitList(filtered)
    binding.layoutEmptyState.visibility = if (filtered.isEmpty()) View.VISIBLE else View.GONE
  }

  private fun openEditor(smsId: Long, rescheduleOnly: Boolean) {
    val intent =
      Intent(this, ScheduleEditActivity::class.java).apply {
        putExtra(ScheduleEditActivity.EXTRA_SMS_ID, smsId)
        putExtra(ScheduleEditActivity.EXTRA_RESCHEDULE_MODE, rescheduleOnly)
      }
    startActivity(intent)
  }

  private fun confirmDelete(sms: ScheduledSms) {
    AlertDialog.Builder(this)
      .setTitle(R.string.dialog_delete_title)
      .setMessage(R.string.dialog_delete_message)
      .setPositiveButton(R.string.btn_confirm_delete) { _, _ ->
        lifecycleScope.launch {
          repository.deleteMessage(sms.id)
          loadMessages()
          Snackbar.make(binding.rootCoordinator, R.string.msg_deleted, Snackbar.LENGTH_SHORT).show()
        }
      }
      .setNegativeButton(R.string.btn_cancel, null)
      .show()
  }
}
