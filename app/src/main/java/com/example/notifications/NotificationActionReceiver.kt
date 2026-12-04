package com.example.notifications

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import com.example.R
import com.example.data.PingReadyRepository
import com.example.model.Reminder
import com.example.model.ReminderStatus
import com.example.model.TargetType
import com.google.firebase.Firebase
import com.google.firebase.auth.auth
import com.google.firebase.firestore.FirebaseFirestore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class NotificationActionReceiver : BroadcastReceiver() {

    companion object {
        const val ACTION_MARK_SENT = "com.example.pingready.ACTION_MARK_SENT"
        const val ACTION_SNOOZE_15M = "com.example.pingready.ACTION_SNOOZE_15M"
        private const val TAG = "NotifActionReceiver"
    }

    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action ?: return
        val reminderId = intent.getStringExtra(NotificationHelper.EXTRA_REMINDER_ID) ?: return
        val recipientName = intent.getStringExtra(ReminderScheduler.EXTRA_RECIPIENT_NAME) ?: "Contact"
        val phone = intent.getStringExtra(ReminderScheduler.EXTRA_PHONE) ?: ""
        val targetType = intent.getStringExtra(ReminderScheduler.EXTRA_TARGET_TYPE) ?: TargetType.INDIVIDUAL.name
        val role = intent.getStringExtra(ReminderScheduler.EXTRA_ROLE) ?: "Personal"
        val category = intent.getStringExtra(ReminderScheduler.EXTRA_CATEGORY) ?: "Reminder"
        val draft = intent.getStringExtra(ReminderScheduler.EXTRA_DRAFT) ?: ""
        val scheduledAt = intent.getLongExtra(ReminderScheduler.EXTRA_SCHEDULED_AT, System.currentTimeMillis())
        val recurring = intent.getBooleanExtra(ReminderScheduler.EXTRA_RECURRING_ANNUAL, false)

        val pendingResult = goAsync()
        val appContext = context.applicationContext

        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                NotificationHelper.cancelNotification(appContext, reminderId)
                val uid = Firebase.auth.currentUser?.uid
                val db = FirebaseFirestore.getInstance(
                    appContext.getString(R.string.firestore_database_id)
                )
                val repository = PingReadyRepository(db)

                when (action) {
                    ACTION_MARK_SENT -> {
                        ReminderScheduler.cancelReminder(appContext, reminderId)
                        if (!uid.isNullOrBlank()) {
                            val reminder = Reminder(
                                id = reminderId,
                                userId = uid,
                                recipientName = recipientName,
                                recipientPhone = phone,
                                targetType = targetType,
                                relationshipRole = role,
                                category = category,
                                draftMessage = draft,
                                scheduledAtMillis = scheduledAt,
                                status = ReminderStatus.DUE.name,
                                recurringAnnual = recurring
                            )
                            val res = repository.markReminderSent(uid, reminder, draft)
                            val nextId = res.getOrNull()
                            if (!nextId.isNullOrBlank() && recurring) {
                                val cal = java.util.Calendar.getInstance().apply {
                                    timeInMillis = scheduledAt
                                }
                                val nextYearMillis = com.example.util.DateTimeUtils.nextBirthdayMillis(
                                    month = cal.get(java.util.Calendar.MONTH) + 1,
                                    day = cal.get(java.util.Calendar.DAY_OF_MONTH),
                                    hour = cal.get(java.util.Calendar.HOUR_OF_DAY),
                                    minute = cal.get(java.util.Calendar.MINUTE),
                                    forceNextYear = true
                                )
                                ReminderScheduler.scheduleReminder(
                                    appContext,
                                    reminder.copy(
                                        id = nextId,
                                        scheduledAtMillis = nextYearMillis,
                                        status = ReminderStatus.SCHEDULED.name
                                    )
                                )
                            }
                        }
                        NotificationHelper.showTaskDoneNotification(appContext, reminderId, recipientName)
                    }
                    ACTION_SNOOZE_15M -> {
                        val newMillis = System.currentTimeMillis() + 15 * 60_000L
                        val snoozed = Reminder(
                            id = reminderId,
                            userId = uid.orEmpty(),
                            recipientName = recipientName,
                            recipientPhone = phone,
                            targetType = targetType,
                            relationshipRole = role,
                            category = category,
                            draftMessage = draft,
                            scheduledAtMillis = newMillis,
                            status = ReminderStatus.SCHEDULED.name,
                            recurringAnnual = recurring
                        )
                        ReminderScheduler.scheduleReminder(appContext, snoozed)
                        if (!uid.isNullOrBlank()) {
                            repository.snoozeReminder(uid, reminderId, newMillis)
                        }
                    }
                }
            } catch (e: Exception) {
                Log.e(TAG, "Failed handling notification action $action", e)
            } finally {
                pendingResult.finish()
            }
        }
    }
}
