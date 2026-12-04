package com.example.notifications

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import android.util.Log
import com.example.model.Reminder
import com.example.model.ReminderStatus

object ReminderScheduler {
    private const val TAG = "ReminderScheduler"
    const val EXTRA_RECIPIENT_NAME = "extra_recipient_name"
    const val EXTRA_PHONE = "extra_phone"
    const val EXTRA_TARGET_TYPE = "extra_target_type"
    const val EXTRA_ROLE = "extra_role"
    const val EXTRA_CATEGORY = "extra_category"
    const val EXTRA_DRAFT = "extra_draft"
    const val EXTRA_SCHEDULED_AT = "extra_scheduled_at"
    const val EXTRA_RECURRING_ANNUAL = "extra_recurring_annual"

    fun scheduleReminder(context: Context, reminder: Reminder) {
        if (reminder.id.isBlank()) return
        if (ReminderStatus.fromRaw(reminder.status) == ReminderStatus.COMPLETED) {
            cancelReminder(context, reminder.id)
            return
        }
        val triggerAt = reminder.scheduledAtMillis
        if (triggerAt <= System.currentTimeMillis()) {
            return
        }

        val payload = StoredAlarmPayload(
            reminderId = reminder.id,
            recipientName = reminder.recipientName,
            recipientPhone = reminder.recipientPhone,
            targetType = reminder.targetType,
            relationshipRole = reminder.relationshipRole,
            category = reminder.category,
            draftMessage = reminder.draftMessage,
            scheduledAtMillis = triggerAt,
            recurringAnnual = reminder.recurringAnnual
        )
        AlarmLocalStore.save(context, payload)
        schedulePayload(context, payload)
    }

    private fun schedulePayload(context: Context, payload: StoredAlarmPayload) {
        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val intent = Intent(context, ReminderAlarmReceiver::class.java).apply {
            putExtra(NotificationHelper.EXTRA_REMINDER_ID, payload.reminderId)
            putExtra(EXTRA_RECIPIENT_NAME, payload.recipientName)
            putExtra(EXTRA_PHONE, payload.recipientPhone)
            putExtra(EXTRA_TARGET_TYPE, payload.targetType)
            putExtra(EXTRA_ROLE, payload.relationshipRole)
            putExtra(EXTRA_CATEGORY, payload.category)
            putExtra(EXTRA_DRAFT, payload.draftMessage)
            putExtra(EXTRA_SCHEDULED_AT, payload.scheduledAtMillis)
            putExtra(EXTRA_RECURRING_ANNUAL, payload.recurringAnnual)
        }

        val pendingIntent = PendingIntent.getBroadcast(
            context,
            payload.reminderId.hashCode(),
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && !alarmManager.canScheduleExactAlarms()) {
                alarmManager.setAndAllowWhileIdle(
                    AlarmManager.RTC_WAKEUP,
                    payload.scheduledAtMillis,
                    pendingIntent
                )
                Log.d(TAG, "Scheduled inexact allow-while-idle alarm for ${payload.reminderId}")
            } else {
                alarmManager.setExactAndAllowWhileIdle(
                    AlarmManager.RTC_WAKEUP,
                    payload.scheduledAtMillis,
                    pendingIntent
                )
                Log.d(TAG, "Scheduled exact allow-while-idle alarm for ${payload.reminderId}")
            }
        } catch (se: SecurityException) {
            Log.w(TAG, "Exact alarm permission missing; falling back to setAndAllowWhileIdle", se)
            alarmManager.setAndAllowWhileIdle(
                AlarmManager.RTC_WAKEUP,
                payload.scheduledAtMillis,
                pendingIntent
            )
        }
    }

    fun syncAlarms(context: Context, reminders: List<Reminder>) {
        val now = System.currentTimeMillis()
        val activeIds = reminders
            .filter {
                ReminderStatus.fromRaw(it.status) != ReminderStatus.COMPLETED &&
                    it.scheduledAtMillis > now
            }
            .map { it.id }
            .toSet()

        AlarmLocalStore.getAll(context).forEach { stored ->
            if (stored.reminderId !in activeIds) {
                cancelReminder(context, stored.reminderId)
            }
        }

        reminders.forEach { reminder ->
            if (reminder.id in activeIds) {
                scheduleReminder(context, reminder)
            }
        }
    }

    fun cancelReminder(context: Context, reminderId: String) {
        if (reminderId.isBlank()) return
        AlarmLocalStore.remove(context, reminderId)
        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val intent = Intent(context, ReminderAlarmReceiver::class.java)
        val pendingIntent = PendingIntent.getBroadcast(
            context,
            reminderId.hashCode(),
            intent,
            PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE
        )
        if (pendingIntent != null) {
            alarmManager.cancel(pendingIntent)
            pendingIntent.cancel()
        }
    }

    fun rescheduleAllFromStore(context: Context) {
        val now = System.currentTimeMillis()
        AlarmLocalStore.getAll(context).forEach { payload ->
            if (payload.scheduledAtMillis > now) {
                schedulePayload(context, payload)
            } else {
                NotificationHelper.showReminderNotification(
                    context = context,
                    reminderId = payload.reminderId,
                    recipientName = payload.recipientName,
                    recipientPhone = payload.recipientPhone,
                    targetType = payload.targetType,
                    relationshipRole = payload.relationshipRole,
                    category = payload.category,
                    draftMessage = payload.draftMessage,
                    scheduledAtMillis = payload.scheduledAtMillis,
                    recurringAnnual = payload.recurringAnnual
                )
                AlarmLocalStore.remove(context, payload.reminderId)
            }
        }
    }
}
