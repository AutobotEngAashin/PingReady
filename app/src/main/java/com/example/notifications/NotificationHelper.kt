package com.example.notifications

import android.Manifest
import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.example.MainActivity
import com.example.R
import com.example.model.TargetType

object NotificationHelper {

    const val CHANNEL_REMINDERS = "pingready_reminders"
    const val CHANNEL_CONFIRMATIONS = "pingready_confirmations"
    const val EXTRA_REMINDER_ID = "extra_reminder_id"

    fun ensureChannels(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

            val reminderChannel = NotificationChannel(
                CHANNEL_REMINDERS,
                "Scheduled WhatsApp Reminders",
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "Alerts when a scheduled WhatsApp message or birthday wish is ready to send."
                enableVibration(true)
            }

            val doneChannel = NotificationChannel(
                CHANNEL_CONFIRMATIONS,
                "Task Done Confirmations",
                NotificationManager.IMPORTANCE_DEFAULT
            ).apply {
                description = "Brief confirmations after marking a message reminder as sent."
            }

            manager.createNotificationChannel(reminderChannel)
            manager.createNotificationChannel(doneChannel)
        }
    }

    fun hasNotificationPermission(context: Context): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            NotificationManagerCompat.from(context).areNotificationsEnabled()
        }
    }

    fun canScheduleExactAlarms(context: Context): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
            alarmManager.canScheduleExactAlarms()
        } else {
            true
        }
    }

    fun showReminderNotification(
        context: Context,
        reminderId: String,
        recipientName: String,
        recipientPhone: String,
        targetType: String,
        relationshipRole: String,
        category: String,
        draftMessage: String,
        scheduledAtMillis: Long,
        recurringAnnual: Boolean
    ) {
        ensureChannels(context)
        if (!hasNotificationPermission(context)) return

        val resolvedTarget = TargetType.fromRaw(targetType)
        val openAppIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
            putExtra(EXTRA_REMINDER_ID, reminderId)
        }
        val openAppPendingIntent = PendingIntent.getActivity(
            context,
            reminderId.hashCode(),
            openAppIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val handoffIntent = Intent(context, WhatsAppHandoffActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(EXTRA_REMINDER_ID, reminderId)
            putExtra(ReminderScheduler.EXTRA_RECIPIENT_NAME, recipientName)
            putExtra(ReminderScheduler.EXTRA_PHONE, recipientPhone)
            putExtra(ReminderScheduler.EXTRA_TARGET_TYPE, targetType)
            putExtra(ReminderScheduler.EXTRA_ROLE, relationshipRole)
            putExtra(ReminderScheduler.EXTRA_CATEGORY, category)
            putExtra(ReminderScheduler.EXTRA_DRAFT, draftMessage)
            putExtra(ReminderScheduler.EXTRA_SCHEDULED_AT, scheduledAtMillis)
            putExtra(ReminderScheduler.EXTRA_RECURRING_ANNUAL, recurringAnnual)
        }
        val handoffPendingIntent = PendingIntent.getActivity(
            context,
            ("handoff_$reminderId").hashCode(),
            handoffIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val snoozeIntent = Intent(context, NotificationActionReceiver::class.java).apply {
            action = NotificationActionReceiver.ACTION_SNOOZE_15M
            putExtra(EXTRA_REMINDER_ID, reminderId)
            putExtra(ReminderScheduler.EXTRA_RECIPIENT_NAME, recipientName)
            putExtra(ReminderScheduler.EXTRA_PHONE, recipientPhone)
            putExtra(ReminderScheduler.EXTRA_TARGET_TYPE, targetType)
            putExtra(ReminderScheduler.EXTRA_ROLE, relationshipRole)
            putExtra(ReminderScheduler.EXTRA_CATEGORY, category)
            putExtra(ReminderScheduler.EXTRA_DRAFT, draftMessage)
            putExtra(ReminderScheduler.EXTRA_SCHEDULED_AT, scheduledAtMillis)
            putExtra(ReminderScheduler.EXTRA_RECURRING_ANNUAL, recurringAnnual)
        }
        val snoozePendingIntent = PendingIntent.getBroadcast(
            context,
            ("snooze_$reminderId").hashCode(),
            snoozeIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val markSentIntent = Intent(context, NotificationActionReceiver::class.java).apply {
            action = NotificationActionReceiver.ACTION_MARK_SENT
            putExtra(EXTRA_REMINDER_ID, reminderId)
            putExtra(ReminderScheduler.EXTRA_RECIPIENT_NAME, recipientName)
            putExtra(ReminderScheduler.EXTRA_PHONE, recipientPhone)
            putExtra(ReminderScheduler.EXTRA_TARGET_TYPE, targetType)
            putExtra(ReminderScheduler.EXTRA_ROLE, relationshipRole)
            putExtra(ReminderScheduler.EXTRA_CATEGORY, category)
            putExtra(ReminderScheduler.EXTRA_DRAFT, draftMessage)
            putExtra(ReminderScheduler.EXTRA_SCHEDULED_AT, scheduledAtMillis)
            putExtra(ReminderScheduler.EXTRA_RECURRING_ANNUAL, recurringAnnual)
        }
        val markSentPendingIntent = PendingIntent.getBroadcast(
            context,
            ("sent_$reminderId").hashCode(),
            markSentIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val title = if (resolvedTarget == TargetType.GROUP) {
            "$category: Group \"$recipientName\""
        } else {
            "$category: Message $recipientName"
        }
        val preview = draftMessage.ifBlank { "Tap to send on WhatsApp" }
        val sendLabel = if (resolvedTarget == TargetType.GROUP) "Share to Group" else "Send on WhatsApp"

        val notification = NotificationCompat.Builder(context, CHANNEL_REMINDERS)
            .setSmallIcon(R.drawable.ic_pingready_symbol)
            .setContentTitle(title)
            .setContentText(preview)
            .setSubText(relationshipRole)
            .setStyle(
                NotificationCompat.BigTextStyle()
                    .bigText(preview)
                    .setBigContentTitle(title)
            )
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setAutoCancel(true)
            .setContentIntent(openAppPendingIntent)
            .addAction(0, sendLabel, handoffPendingIntent)
            .addAction(0, "Snooze 15m", snoozePendingIntent)
            .addAction(0, "Mark Sent", markSentPendingIntent)
            .build()

        NotificationManagerCompat.from(context).notify(reminderId.hashCode(), notification)
    }

    fun showConfirmSentNotification(
        context: Context,
        reminderId: String,
        recipientName: String,
        recipientPhone: String,
        targetType: String,
        relationshipRole: String,
        category: String,
        draftMessage: String,
        scheduledAtMillis: Long,
        recurringAnnual: Boolean
    ) {
        ensureChannels(context)
        if (!hasNotificationPermission(context)) return

        val markSentIntent = Intent(context, NotificationActionReceiver::class.java).apply {
            action = NotificationActionReceiver.ACTION_MARK_SENT
            putExtra(EXTRA_REMINDER_ID, reminderId)
            putExtra(ReminderScheduler.EXTRA_RECIPIENT_NAME, recipientName)
            putExtra(ReminderScheduler.EXTRA_PHONE, recipientPhone)
            putExtra(ReminderScheduler.EXTRA_TARGET_TYPE, targetType)
            putExtra(ReminderScheduler.EXTRA_ROLE, relationshipRole)
            putExtra(ReminderScheduler.EXTRA_CATEGORY, category)
            putExtra(ReminderScheduler.EXTRA_DRAFT, draftMessage)
            putExtra(ReminderScheduler.EXTRA_SCHEDULED_AT, scheduledAtMillis)
            putExtra(ReminderScheduler.EXTRA_RECURRING_ANNUAL, recurringAnnual)
        }
        val markSentPendingIntent = PendingIntent.getBroadcast(
            context,
            ("confirm_sent_$reminderId").hashCode(),
            markSentIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val snoozeIntent = Intent(context, NotificationActionReceiver::class.java).apply {
            action = NotificationActionReceiver.ACTION_SNOOZE_15M
            putExtra(EXTRA_REMINDER_ID, reminderId)
            putExtra(ReminderScheduler.EXTRA_RECIPIENT_NAME, recipientName)
            putExtra(ReminderScheduler.EXTRA_PHONE, recipientPhone)
            putExtra(ReminderScheduler.EXTRA_TARGET_TYPE, targetType)
            putExtra(ReminderScheduler.EXTRA_ROLE, relationshipRole)
            putExtra(ReminderScheduler.EXTRA_CATEGORY, category)
            putExtra(ReminderScheduler.EXTRA_DRAFT, draftMessage)
            putExtra(ReminderScheduler.EXTRA_SCHEDULED_AT, scheduledAtMillis)
            putExtra(ReminderScheduler.EXTRA_RECURRING_ANNUAL, recurringAnnual)
        }
        val snoozePendingIntent = PendingIntent.getBroadcast(
            context,
            ("confirm_snooze_$reminderId").hashCode(),
            snoozeIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val notification = NotificationCompat.Builder(context, CHANNEL_CONFIRMATIONS)
            .setSmallIcon(R.drawable.ic_pingready_symbol)
            .setContentTitle("Did you send the message to $recipientName?")
            .setContentText("Tap Mark Sent to log Task Done without reopening PingReady.")
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setAutoCancel(true)
            .addAction(0, "Mark Sent", markSentPendingIntent)
            .addAction(0, "Snooze 15m", snoozePendingIntent)
            .build()

        NotificationManagerCompat.from(context).notify(reminderId.hashCode(), notification)
    }

    fun showTaskDoneNotification(
        context: Context,
        reminderId: String,
        recipientName: String
    ) {
        ensureChannels(context)
        if (!hasNotificationPermission(context)) return

        val notification = NotificationCompat.Builder(context, CHANNEL_CONFIRMATIONS)
            .setSmallIcon(R.drawable.ic_pingready_symbol)
            .setContentTitle("Task Done: Message to $recipientName completed")
            .setContentText("Logged in your Completed reminders tab.")
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setAutoCancel(true)
            .build()

        val notificationId = ("done_$reminderId").hashCode()
        NotificationManagerCompat.from(context).notify(notificationId, notification)
    }

    fun cancelNotification(context: Context, reminderId: String) {
        NotificationManagerCompat.from(context).cancel(reminderId.hashCode())
    }
}
