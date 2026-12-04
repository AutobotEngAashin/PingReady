package com.example.notifications

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.example.model.TargetType

class ReminderAlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val reminderId = intent.getStringExtra(NotificationHelper.EXTRA_REMINDER_ID) ?: return
        val recipientName = intent.getStringExtra(ReminderScheduler.EXTRA_RECIPIENT_NAME) ?: "Contact"
        val phone = intent.getStringExtra(ReminderScheduler.EXTRA_PHONE) ?: ""
        val targetType = intent.getStringExtra(ReminderScheduler.EXTRA_TARGET_TYPE) ?: TargetType.INDIVIDUAL.name
        val role = intent.getStringExtra(ReminderScheduler.EXTRA_ROLE) ?: "Personal"
        val category = intent.getStringExtra(ReminderScheduler.EXTRA_CATEGORY) ?: "Reminder"
        val draft = intent.getStringExtra(ReminderScheduler.EXTRA_DRAFT) ?: ""
        val scheduledAt = intent.getLongExtra(ReminderScheduler.EXTRA_SCHEDULED_AT, System.currentTimeMillis())
        val recurring = intent.getBooleanExtra(ReminderScheduler.EXTRA_RECURRING_ANNUAL, false)

        NotificationHelper.showReminderNotification(
            context = context,
            reminderId = reminderId,
            recipientName = recipientName,
            recipientPhone = phone,
            targetType = targetType,
            relationshipRole = role,
            category = category,
            draftMessage = draft,
            scheduledAtMillis = scheduledAt,
            recurringAnnual = recurring
        )
        AlarmLocalStore.remove(context, reminderId)
    }
}
