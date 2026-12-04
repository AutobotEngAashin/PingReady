package com.example.data

import android.content.Context
import com.example.R
import com.example.model.Contact
import com.example.model.RelationshipRole
import com.example.model.Reminder
import com.example.model.ReminderCategory
import com.example.model.ReminderStatus
import com.example.model.TargetType
import com.example.model.UserSettings
import com.example.util.DateTimeUtils
import com.example.util.DeviceContactEntry
import com.example.util.OperationType
import com.example.util.PhoneUtils
import com.example.util.handleFirestoreError
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.auth
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.snapshots
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.tasks.await

class PingReadyRepository(
    private val db: FirebaseFirestore,
    private val auth: FirebaseAuth = Firebase.auth
) {
    constructor(context: Context) : this(
        FirebaseFirestore.getInstance(
            context.applicationContext.getString(R.string.firestore_database_id)
        )
    )

    private fun requireUserId(expectedUserId: String? = null): String {
        val uid = auth.currentUser?.uid
            ?: throw IllegalStateException("User must be signed in with Google before accessing Firestore.")
        if (expectedUserId != null && uid != expectedUserId) {
            throw IllegalStateException("Signed-in user changed; refusing cross-user access.")
        }
        return uid
    }

    fun observeContacts(userId: String): Flow<List<Contact>> = flow {
        val uid = requireUserId(userId)
        val path = "users/$uid/contacts"
        emitAll(
            db.collection("users").document(uid).collection("contacts")
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(
                        Contact::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    ).sortedBy { it.fullName.lowercase() }
                }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    val exceptionToLog = firestoreError ?: (error as? Exception)
                    if (exceptionToLog != null && auth.currentUser?.uid == uid) {
                        handleFirestoreError(exceptionToLog, OperationType.LIST, path)
                    }
                    throw error
                }
        )
    }

    fun observeReminders(userId: String): Flow<List<Reminder>> = flow {
        val uid = requireUserId(userId)
        val path = "users/$uid/reminders"
        emitAll(
            db.collection("users").document(uid).collection("reminders")
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(
                        Reminder::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    ).sortedBy { it.scheduledAtMillis }
                }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    val exceptionToLog = firestoreError ?: (error as? Exception)
                    if (exceptionToLog != null && auth.currentUser?.uid == uid) {
                        handleFirestoreError(exceptionToLog, OperationType.LIST, path)
                    }
                    throw error
                }
        )
    }

    fun observeSettings(userId: String): Flow<UserSettings> = flow {
        val uid = requireUserId(userId)
        val docRef = db.collection("users").document(uid)
        emitAll(
            docRef.snapshots()
                .map { snapshot ->
                    if (!snapshot.exists()) {
                        UserSettings(userId = uid)
                    } else {
                        UserSettings(
                            id = snapshot.id,
                            userId = snapshot.getString("userId") ?: uid,
                            defaultCountryCode = snapshot.getString("defaultCountryCode") ?: "91",
                            morningHour = (snapshot.getLong("morningHour") ?: 9L).coerceIn(0L, 23L),
                            morningMinute = (snapshot.getLong("morningMinute") ?: 0L).coerceIn(0L, 59L),
                            createdAt = snapshot.getTimestamp(
                                "createdAt",
                                DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                            ),
                            updatedAt = snapshot.getTimestamp(
                                "updatedAt",
                                DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                            )
                        )
                    }
                }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    val exceptionToLog = firestoreError ?: (error as? Exception)
                    if (exceptionToLog != null && auth.currentUser?.uid == uid) {
                        handleFirestoreError(exceptionToLog, OperationType.GET, docRef.path)
                    }
                    throw error
                }
        )
    }

    suspend fun upsertSettings(
        userId: String,
        defaultCountryCode: String,
        morningHour: Long,
        morningMinute: Long
    ): Result<Unit> {
        val cleanCode = defaultCountryCode.filter { it.isDigit() }.take(5).ifEmpty { "91" }
        val hour = morningHour.coerceIn(0L, 23L)
        val minute = morningMinute.coerceIn(0L, 59L)
        val docPath = "users/$userId"
        return try {
            val uid = requireUserId(userId)
            val docRef = db.collection("users").document(uid)
            val snapshot = docRef.get().await()
            if (!snapshot.exists()) {
                docRef.set(
                    mapOf(
                        "userId" to uid,
                        "defaultCountryCode" to cleanCode,
                        "morningHour" to hour,
                        "morningMinute" to minute,
                        "createdAt" to FieldValue.serverTimestamp(),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            } else {
                docRef.update(
                    mapOf(
                        "defaultCountryCode" to cleanCode,
                        "morningHour" to hour,
                        "morningMinute" to minute,
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, docPath)
            Result.failure(e)
        }
    }

    suspend fun saveContact(
        userId: String,
        existingId: String?,
        fullName: String,
        rawPhone: String,
        defaultCountryCode: String,
        relationshipRole: RelationshipRole,
        targetType: TargetType = TargetType.INDIVIDUAL,
        birthdayMonth: Int?,
        birthdayDay: Int?,
        birthdayYear: Int?,
        autoBirthdayWish: Boolean
    ): Result<String> {
        val trimmedName = fullName.trim().take(100)
        val isGroup = targetType == TargetType.GROUP
        val normalizedPhone = if (isGroup) "" else PhoneUtils.normalizeWhatsAppPhone(rawPhone, defaultCountryCode)
        val effectiveRole = if (isGroup) RelationshipRole.WHATSAPP_GROUP else relationshipRole

        if (trimmedName.isEmpty()) {
            return Result.failure(IllegalArgumentException(if (isGroup) "Group name is required." else "Contact name is required."))
        }
        if (!isGroup && !PhoneUtils.isValidOptionalPhone(normalizedPhone)) {
            return Result.failure(IllegalArgumentException("Enter a valid phone number (7–15 digits) or leave blank."))
        }
        var docPath = "users/$userId/contacts"
        return try {
            val uid = requireUserId(userId)
            val colRef = db.collection("users").document(uid).collection("contacts")
            val docRef = if (existingId.isNullOrBlank()) colRef.document() else colRef.document(existingId)
            docPath = docRef.path

            val safeMonth = if (isGroup) null else birthdayMonth?.coerceIn(1, 12)?.toLong()
            val safeDay = if (isGroup) null else birthdayDay?.coerceIn(1, 31)?.toLong()
            val safeYear = if (isGroup) null else birthdayYear?.coerceIn(1900, 2100)?.toLong()
            val hasValidBirthday = !isGroup && safeMonth != null && safeDay != null

            if (existingId.isNullOrBlank()) {
                val payload = mutableMapOf<String, Any?>(
                    "userId" to uid,
                    "fullName" to trimmedName,
                    "phoneNumber" to normalizedPhone,
                    "relationshipRole" to effectiveRole.label,
                    "targetType" to targetType.name,
                    "birthdayMonth" to if (hasValidBirthday) safeMonth else null,
                    "birthdayDay" to if (hasValidBirthday) safeDay else null,
                    "birthdayYear" to if (hasValidBirthday) safeYear else null,
                    "autoBirthdayWish" to (autoBirthdayWish && hasValidBirthday),
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                ).filterValues { it != null } as Map<String, Any>
                docRef.set(payload).await()
            } else {
                val updates = mutableMapOf<String, Any>(
                    "fullName" to trimmedName,
                    "phoneNumber" to normalizedPhone,
                    "relationshipRole" to effectiveRole.label,
                    "targetType" to targetType.name,
                    "autoBirthdayWish" to (autoBirthdayWish && hasValidBirthday),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
                if (hasValidBirthday) {
                    updates["birthdayMonth"] = safeMonth
                    updates["birthdayDay"] = safeDay
                    if (safeYear != null) {
                        updates["birthdayYear"] = safeYear
                    } else {
                        updates["birthdayYear"] = FieldValue.delete()
                    }
                } else {
                    updates["birthdayMonth"] = FieldValue.delete()
                    updates["birthdayDay"] = FieldValue.delete()
                    updates["birthdayYear"] = FieldValue.delete()
                }
                docRef.update(updates).await()
            }
            Result.success(docRef.id)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, if (existingId.isNullOrBlank()) OperationType.CREATE else OperationType.UPDATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun importDeviceContacts(
        userId: String,
        entries: List<DeviceContactEntry>,
        role: RelationshipRole,
        existingContacts: List<Contact>
    ): Result<Int> {
        val docPath = "users/$userId/contacts"
        return try {
            val uid = requireUserId(userId)
            val existingPhones = existingContacts
                .mapNotNull { it.phoneNumber.takeIf(String::isNotBlank) }
                .toHashSet()
            val toCreate = entries.filter { entry ->
                entry.displayName.isNotBlank() &&
                    PhoneUtils.isValidRequiredPhone(entry.normalizedPhone) &&
                    existingPhones.add(entry.normalizedPhone)
            }
            if (toCreate.isEmpty()) {
                return Result.success(0)
            }
            val effectiveRole = if (role == RelationshipRole.WHATSAPP_GROUP) {
                RelationshipRole.FRIEND
            } else {
                role
            }
            val colRef = db.collection("users").document(uid).collection("contacts")
            toCreate.chunked(400).forEach { chunk ->
                val batch = db.batch()
                chunk.forEach { entry ->
                    val docRef = colRef.document()
                    val payload = mapOf<String, Any>(
                        "userId" to uid,
                        "fullName" to entry.displayName.trim().take(100),
                        "phoneNumber" to entry.normalizedPhone,
                        "relationshipRole" to effectiveRole.label,
                        "targetType" to TargetType.INDIVIDUAL.name,
                        "autoBirthdayWish" to false,
                        "createdAt" to FieldValue.serverTimestamp(),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                    batch.set(docRef, payload)
                }
                batch.commit().await()
            }
            Result.success(toCreate.size)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun deleteContact(userId: String, contactId: String): Result<Unit> {
        val docPath = "users/$userId/contacts/$contactId"
        return try {
            val uid = requireUserId(userId)
            require(contactId.isNotBlank()) { "Contact ID must not be blank." }
            db.collection("users").document(uid).collection("contacts").document(contactId)
                .delete().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, docPath)
            Result.failure(e)
        }
    }

    suspend fun createReminder(
        userId: String,
        contactId: String?,
        recipientName: String,
        recipientPhone: String,
        targetType: TargetType = TargetType.INDIVIDUAL,
        relationshipRole: String,
        category: ReminderCategory,
        draftMessage: String,
        originalInput: String?,
        scheduledAtMillis: Long,
        recurringAnnual: Boolean
    ): Result<String> {
        val cleanName = recipientName.trim().take(100)
        val isGroup = targetType == TargetType.GROUP
        val cleanPhone = if (isGroup) "" else recipientPhone.filter { it.isDigit() }.take(20)
        val cleanDraft = draftMessage.trim().take(2000)
        if (cleanName.isEmpty()) return Result.failure(IllegalArgumentException("Recipient name is required."))
        if (cleanDraft.isEmpty()) return Result.failure(IllegalArgumentException("Draft message cannot be empty."))
        if (!isGroup && !PhoneUtils.isValidOptionalPhone(cleanPhone)) {
            return Result.failure(IllegalArgumentException("Phone number must be 7–15 digits or empty."))
        }
        val effectiveRole = if (isGroup) {
            RelationshipRole.WHATSAPP_GROUP.label
        } else {
            RelationshipRole.fromLabel(relationshipRole).label
        }
        val safeSchedule = scheduledAtMillis.coerceAtLeast(1L)
        var docPath = "users/$userId/reminders"
        return try {
            val uid = requireUserId(userId)
            val docRef = db.collection("users").document(uid).collection("reminders").document()
            docPath = docRef.path
            val status = if (safeSchedule <= System.currentTimeMillis()) {
                ReminderStatus.DUE.name
            } else {
                ReminderStatus.SCHEDULED.name
            }
            val payload = mutableMapOf<String, Any?>(
                "userId" to uid,
                "contactId" to contactId?.takeIf { it.isNotBlank() }?.take(128),
                "recipientName" to cleanName,
                "recipientPhone" to cleanPhone,
                "targetType" to targetType.name,
                "relationshipRole" to effectiveRole,
                "category" to category.label,
                "draftMessage" to cleanDraft,
                "originalInput" to originalInput?.trim()?.takeIf { it.isNotBlank() }?.take(500),
                "scheduledAtMillis" to safeSchedule,
                "status" to status,
                "recurringAnnual" to recurringAnnual,
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp()
            ).filterValues { it != null } as Map<String, Any>
            docRef.set(payload).await()
            Result.success(docRef.id)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun updateReminderDetails(
        userId: String,
        reminderId: String,
        recipientName: String,
        recipientPhone: String,
        draftMessage: String,
        scheduledAtMillis: Long,
        targetType: TargetType? = null
    ): Result<Unit> {
        val cleanName = recipientName.trim().take(100)
        val isGroup = targetType == TargetType.GROUP
        val cleanPhone = if (isGroup) "" else recipientPhone.filter { it.isDigit() }.take(20)
        val cleanDraft = draftMessage.trim().take(2000)
        if (cleanName.isEmpty() || cleanDraft.isEmpty()) {
            return Result.failure(IllegalArgumentException("Name and draft message are required."))
        }
        if (!isGroup && !PhoneUtils.isValidOptionalPhone(cleanPhone)) {
            return Result.failure(IllegalArgumentException("Enter a valid phone number (7–15 digits)."))
        }
        val docPath = "users/$userId/reminders/$reminderId"
        return try {
            val uid = requireUserId(userId)
            require(reminderId.isNotBlank())
            val safeSchedule = scheduledAtMillis.coerceAtLeast(1L)
            val newStatus = if (safeSchedule <= System.currentTimeMillis()) {
                ReminderStatus.DUE.name
            } else {
                ReminderStatus.SCHEDULED.name
            }
            val updates = mutableMapOf<String, Any>(
                "recipientName" to cleanName,
                "recipientPhone" to cleanPhone,
                "draftMessage" to cleanDraft,
                "scheduledAtMillis" to safeSchedule,
                "status" to newStatus,
                "updatedAt" to FieldValue.serverTimestamp()
            )
            if (targetType != null) {
                updates["targetType"] = targetType.name
            }
            db.collection("users").document(uid).collection("reminders").document(reminderId)
                .update(updates).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun snoozeReminder(
        userId: String,
        reminderId: String,
        newScheduledAtMillis: Long
    ): Result<Unit> {
        val docPath = "users/$userId/reminders/$reminderId"
        return try {
            val uid = requireUserId(userId)
            require(reminderId.isNotBlank())
            db.collection("users").document(uid).collection("reminders").document(reminderId)
                .update(
                    mapOf(
                        "scheduledAtMillis" to newScheduledAtMillis.coerceAtLeast(1L),
                        "status" to ReminderStatus.SCHEDULED.name,
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun markReminderSent(
        userId: String,
        reminder: Reminder,
        finalDraftMessage: String
    ): Result<String?> {
        val docPath = "users/$userId/reminders/${reminder.id}"
        val cleanDraft = finalDraftMessage.trim().ifEmpty { reminder.draftMessage }.take(2000)
        return try {
            val uid = requireUserId(userId)
            require(reminder.id.isNotBlank())
            val nowMillis = System.currentTimeMillis().coerceAtLeast(1L)
            db.collection("users").document(uid).collection("reminders").document(reminder.id)
                .update(
                    mapOf(
                        "draftMessage" to cleanDraft,
                        "status" to ReminderStatus.COMPLETED.name,
                        "sentAtMillis" to nowMillis,
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()

            // If this is an annual recurring birthday reminder, schedule next year's occurrence automatically.
            var nextYearReminderId: String? = null
            if (reminder.recurringAnnual) {
                val cal = java.util.Calendar.getInstance().apply {
                    timeInMillis = reminder.scheduledAtMillis
                }
                val nextYearMillis = DateTimeUtils.nextBirthdayMillis(
                    month = cal.get(java.util.Calendar.MONTH) + 1,
                    day = cal.get(java.util.Calendar.DAY_OF_MONTH),
                    hour = cal.get(java.util.Calendar.HOUR_OF_DAY),
                    minute = cal.get(java.util.Calendar.MINUTE),
                    forceNextYear = true
                )
                val nextResult = createReminder(
                    userId = uid,
                    contactId = reminder.contactId,
                    recipientName = reminder.recipientName,
                    recipientPhone = reminder.recipientPhone,
                    targetType = reminder.resolvedTargetType(),
                    relationshipRole = reminder.relationshipRole,
                    category = ReminderCategory.fromLabel(reminder.category),
                    draftMessage = cleanDraft,
                    originalInput = reminder.originalInput,
                    scheduledAtMillis = nextYearMillis,
                    recurringAnnual = true
                )
                nextYearReminderId = nextResult.getOrNull()
            }
            Result.success(nextYearReminderId)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun deleteReminder(userId: String, reminderId: String): Result<Unit> {
        val docPath = "users/$userId/reminders/$reminderId"
        return try {
            val uid = requireUserId(userId)
            require(reminderId.isNotBlank())
            db.collection("users").document(uid).collection("reminders").document(reminderId)
                .delete().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, docPath)
            Result.failure(e)
        }
    }
}
