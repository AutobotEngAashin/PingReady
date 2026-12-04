package com.example.model

import androidx.annotation.Keep
import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentId
import com.google.firebase.firestore.IgnoreExtraProperties
import com.google.firebase.firestore.ServerTimestamp

enum class TargetType(val label: String) {
    INDIVIDUAL("Individual"),
    GROUP("WhatsApp Group");

    companion object {
        fun fromRaw(raw: String?): TargetType {
            return entries.firstOrNull {
                it.name.equals(raw?.trim(), ignoreCase = true) ||
                    it.label.equals(raw?.trim(), ignoreCase = true)
            } ?: INDIVIDUAL
        }
    }
}

enum class RelationshipRole(val label: String) {
    SENIOR_FACULTY("Senior Faculty"),
    MANAGER("Manager"),
    SUPERVISOR("Supervisor"),
    COLLEAGUE("Colleague"),
    FRIEND("Friend"),
    FAMILY("Family"),
    WHATSAPP_GROUP("WhatsApp Group");

    companion object {
        fun fromLabel(raw: String?): RelationshipRole {
            return entries.firstOrNull {
                it.label.equals(raw?.trim(), ignoreCase = true) ||
                    it.name.equals(raw?.trim(), ignoreCase = true)
            } ?: FRIEND
        }
    }
}

enum class ReminderCategory(val label: String) {
    WORK_REMINDER("Work Reminder"),
    FOLLOW_UP("Follow-up"),
    BIRTHDAY("Birthday"),
    PERSONAL("Personal");

    companion object {
        fun fromLabel(raw: String?): ReminderCategory {
            return entries.firstOrNull {
                it.label.equals(raw?.trim(), ignoreCase = true) ||
                    it.name.equals(raw?.trim(), ignoreCase = true)
            } ?: PERSONAL
        }
    }
}

enum class ReminderStatus {
    SCHEDULED,
    DUE,
    COMPLETED;

    companion object {
        fun fromRaw(raw: String?): ReminderStatus {
            return entries.firstOrNull { it.name.equals(raw?.trim(), ignoreCase = true) } ?: SCHEDULED
        }
    }
}

enum class MessageTone(val label: String) {
    FORMAL("Formal"),
    FRIENDLY("Friendly"),
    BRIEF("Brief")
}

@Keep
@IgnoreExtraProperties
data class Contact(
    @DocumentId val id: String = "",
    val userId: String = "",
    val fullName: String = "",
    val phoneNumber: String = "",
    val relationshipRole: String = RelationshipRole.FRIEND.label,
    val targetType: String = TargetType.INDIVIDUAL.name,
    val birthdayMonth: Long? = null,
    val birthdayDay: Long? = null,
    val birthdayYear: Long? = null,
    val autoBirthdayWish: Boolean = false,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
) {
    fun hasBirthday(): Boolean = birthdayMonth != null && birthdayDay != null
    fun resolvedTargetType(): TargetType = TargetType.fromRaw(targetType)
}

@Keep
@IgnoreExtraProperties
data class Reminder(
    @DocumentId val id: String = "",
    val userId: String = "",
    val contactId: String? = null,
    val recipientName: String = "",
    val recipientPhone: String = "",
    val targetType: String = TargetType.INDIVIDUAL.name,
    val relationshipRole: String = RelationshipRole.FRIEND.label,
    val category: String = ReminderCategory.PERSONAL.label,
    val draftMessage: String = "",
    val originalInput: String? = null,
    val scheduledAtMillis: Long = 0L,
    val status: String = ReminderStatus.SCHEDULED.name,
    val recurringAnnual: Boolean = false,
    val sentAtMillis: Long? = null,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
) {
    fun effectiveStatus(nowMillis: Long = System.currentTimeMillis()): ReminderStatus {
        val stored = ReminderStatus.fromRaw(status)
        if (stored == ReminderStatus.COMPLETED) return ReminderStatus.COMPLETED
        return if (scheduledAtMillis in 1..nowMillis) ReminderStatus.DUE else ReminderStatus.SCHEDULED
    }

    fun resolvedTargetType(): TargetType = TargetType.fromRaw(targetType)
}

@Keep
@IgnoreExtraProperties
data class UserSettings(
    @DocumentId val id: String = "",
    val userId: String = "",
    val defaultCountryCode: String = "91",
    val morningHour: Long = 9L,
    val morningMinute: Long = 0L,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

data class ParsedReminderDraft(
    val recipientName: String,
    val matchedContactId: String?,
    val matchedPhone: String,
    val targetType: TargetType,
    val relationshipRole: RelationshipRole,
    val scheduledAtMillis: Long,
    val category: ReminderCategory,
    val draftMessage: String,
    val originalInput: String,
    val recurringAnnual: Boolean
)
