package com.example.notifications

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Intent
import android.os.Bundle
import android.widget.Toast
import com.example.MainActivity
import com.example.model.TargetType
import com.example.util.WhatsAppHandoffHelper

/**
 * Lightweight transparent handoff activity launched directly from the notification action button.
 * Jumps straight into WhatsApp (either wa.me for individuals or share picker for WhatsApp groups)
 * and updates the shade with a one-tap "Mark Sent" confirmation notification so the user never
 * has to reopen PingReady.
 */
class WhatsAppHandoffActivity : Activity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val reminderId = intent.getStringExtra(NotificationHelper.EXTRA_REMINDER_ID).orEmpty()
        val recipientName = intent.getStringExtra(ReminderScheduler.EXTRA_RECIPIENT_NAME).orEmpty()
        val recipientPhone = intent.getStringExtra(ReminderScheduler.EXTRA_PHONE).orEmpty()
        val targetTypeRaw = intent.getStringExtra(ReminderScheduler.EXTRA_TARGET_TYPE) ?: TargetType.INDIVIDUAL.name
        val role = intent.getStringExtra(ReminderScheduler.EXTRA_ROLE) ?: "Personal"
        val category = intent.getStringExtra(ReminderScheduler.EXTRA_CATEGORY) ?: "Reminder"
        val draftMessage = intent.getStringExtra(ReminderScheduler.EXTRA_DRAFT).orEmpty()
        val scheduledAt = intent.getLongExtra(ReminderScheduler.EXTRA_SCHEDULED_AT, System.currentTimeMillis())
        val recurring = intent.getBooleanExtra(ReminderScheduler.EXTRA_RECURRING_ANNUAL, false)

        val targetType = TargetType.fromRaw(targetTypeRaw)
        val waIntent = WhatsAppHandoffHelper.buildSendIntent(
            context = this,
            targetType = targetType,
            recipientPhone = recipientPhone,
            message = draftMessage
        )

        if (waIntent == null) {
            // Individual contact has no phone number yet; open MainActivity ReadyToSend sheet to prompt once.
            val fallbackIntent = Intent(this, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
                putExtra(NotificationHelper.EXTRA_REMINDER_ID, reminderId)
            }
            startActivity(fallbackIntent)
            finish()
            return
        }

        try {
            NotificationHelper.cancelNotification(this, reminderId)
            startActivity(waIntent)
            NotificationHelper.showConfirmSentNotification(
                context = this,
                reminderId = reminderId,
                recipientName = recipientName.ifBlank { "Recipient" },
                recipientPhone = recipientPhone,
                targetType = targetTypeRaw,
                relationshipRole = role,
                category = category,
                draftMessage = draftMessage,
                scheduledAtMillis = scheduledAt,
                recurringAnnual = recurring
            )
        } catch (_: ActivityNotFoundException) {
            Toast.makeText(this, "WhatsApp or browser not available to open link.", Toast.LENGTH_SHORT).show()
        } finally {
            finish()
        }
    }
}
