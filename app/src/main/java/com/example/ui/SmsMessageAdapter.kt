package com.example.ui

import android.content.Context
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.core.content.ContextCompat
import androidx.core.graphics.drawable.DrawableCompat
import androidx.core.view.ViewCompat
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.example.R
import com.example.databinding.ItemScheduledSmsBinding
import com.example.model.RecurrenceType
import com.example.model.ScheduledSms
import com.example.model.SmsStatus
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class SmsMessageAdapter(
  private val onEditClick: (ScheduledSms) -> Unit,
  private val onRescheduleClick: (ScheduledSms) -> Unit,
  private val onDeleteClick: (ScheduledSms) -> Unit,
) : ListAdapter<ScheduledSms, SmsMessageAdapter.SmsViewHolder>(DiffCallback) {

  private val dateFormat = SimpleDateFormat("yyyy/MM/dd • hh:mm a", Locale("ar"))

  override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): SmsViewHolder {
    val binding =
      ItemScheduledSmsBinding.inflate(LayoutInflater.from(parent.context), parent, false)
    return SmsViewHolder(binding)
  }

  override fun onBindViewHolder(holder: SmsViewHolder, position: Int) {
    holder.bind(getItem(position))
  }

  inner class SmsViewHolder(private val binding: ItemScheduledSmsBinding) :
    RecyclerView.ViewHolder(binding.root) {

    fun bind(item: ScheduledSms) {
      val context = binding.root.context

      if (!item.recipientName.isNullOrBlank()) {
        binding.tvRecipientPrimary.text = item.recipientName
        binding.tvRecipientSecondary.text = item.phoneNumber
        binding.tvRecipientSecondary.visibility = View.VISIBLE
      } else {
        binding.tvRecipientPrimary.text = item.phoneNumber
        binding.tvRecipientSecondary.visibility = View.GONE
      }

      binding.tvMessageBody.text = item.messageBody

      val formattedSchedule = dateFormat.format(Date(item.scheduledTimeMillis))
      binding.tvScheduledTime.text =
        if (item.status == SmsStatus.SENT && item.sentAtMillis != null) {
          context.getString(R.string.sent_at_format, dateFormat.format(Date(item.sentAtMillis)))
        } else {
          context.getString(R.string.scheduled_at_format, formattedSchedule)
        }

      if (item.recurrenceType != RecurrenceType.ONCE) {
        binding.layoutRecurrenceBadge.visibility = View.VISIBLE
        binding.tvRecurrenceLabel.text = recurrenceLabel(context, item.recurrenceType)
      } else {
        binding.layoutRecurrenceBadge.visibility = View.GONE
      }

      bindStatusBadge(context, item.status)

      if (item.status == SmsStatus.FAILED && !item.failureReason.isNullOrBlank()) {
        binding.tvFailureReason.visibility = View.VISIBLE
        binding.tvFailureReason.text =
          context.getString(R.string.failure_reason_prefix, item.failureReason)
      } else {
        binding.tvFailureReason.visibility = View.GONE
      }

      val isScheduled = item.status == SmsStatus.SCHEDULED
      binding.btnEditItem.visibility = if (isScheduled) View.VISIBLE else View.GONE
      binding.btnRescheduleItem.visibility =
        if (item.status == SmsStatus.FAILED || item.status == SmsStatus.SENT) {
          View.VISIBLE
        } else {
          View.GONE
        }

      binding.btnEditItem.setOnClickListener { onEditClick(item) }
      binding.btnRescheduleItem.setOnClickListener { onRescheduleClick(item) }
      binding.btnDeleteItem.setOnClickListener { onDeleteClick(item) }
    }

    private fun bindStatusBadge(context: Context, status: SmsStatus) {
      val (labelRes, bgRes, textRes) =
        when (status) {
          SmsStatus.SCHEDULED ->
            Triple(R.string.status_scheduled, R.color.statusScheduledBg, R.color.statusScheduledText)
          SmsStatus.SENDING ->
            Triple(R.string.status_sending, R.color.statusSendingBg, R.color.statusSendingText)
          SmsStatus.SENT ->
            Triple(R.string.status_sent, R.color.statusSentBg, R.color.statusSentText)
          SmsStatus.FAILED ->
            Triple(R.string.status_failed, R.color.statusFailedBg, R.color.statusFailedText)
        }

      binding.tvStatusBadge.setText(labelRes)
      binding.tvStatusBadge.setTextColor(ContextCompat.getColor(context, textRes))
      val bg = ContextCompat.getDrawable(context, R.drawable.bg_status_pill)?.mutate()
      if (bg != null) {
        DrawableCompat.setTint(bg, ContextCompat.getColor(context, bgRes))
        ViewCompat.setBackground(binding.tvStatusBadge, bg)
      }
    }

    private fun recurrenceLabel(context: Context, type: RecurrenceType): String {
      return when (type) {
        RecurrenceType.ONCE -> context.getString(R.string.recurrence_once)
        RecurrenceType.DAILY -> context.getString(R.string.recurrence_daily)
        RecurrenceType.WEEKLY -> context.getString(R.string.recurrence_weekly)
        RecurrenceType.MONTHLY -> context.getString(R.string.recurrence_monthly)
      }
    }
  }

  private object DiffCallback : DiffUtil.ItemCallback<ScheduledSms>() {
    override fun areItemsTheSame(oldItem: ScheduledSms, newItem: ScheduledSms): Boolean =
      oldItem.id == newItem.id

    override fun areContentsTheSame(oldItem: ScheduledSms, newItem: ScheduledSms): Boolean =
      oldItem == newItem
  }
}
