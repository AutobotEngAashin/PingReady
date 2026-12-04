package com.example.ui

import android.content.Context
import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.ai.GeminiReminderService
import com.example.data.PingReadyRepository
import com.example.model.Contact
import com.example.model.MessageTone
import com.example.model.ParsedReminderDraft
import com.example.model.RelationshipRole
import com.example.model.Reminder
import com.example.model.ReminderCategory
import com.example.model.ReminderStatus
import com.example.model.TargetType
import com.example.model.UserSettings
import com.example.notifications.NotificationHelper
import com.example.notifications.ReminderScheduler
import com.example.util.DateTimeUtils
import com.example.util.DeviceContactEntry
import com.example.util.PhoneUtils
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

sealed interface UiState<out T> {
    data object Loading : UiState<Nothing>
    data class Success<T>(val data: T) : UiState<T>
    data class Error(val message: String) : UiState<Nothing>
}

sealed interface ParseUiState {
    data object Idle : ParseUiState
    data object Loading : ParseUiState
    data class Preview(val draft: ParsedReminderDraft) : ParseUiState
    data class Error(val message: String) : ParseUiState
}

sealed interface ToneUiState {
    data object Idle : ToneUiState
    data class Loading(val tone: MessageTone) : ToneUiState
    data class Error(val message: String) : ToneUiState
}

enum class ReminderFilter(val label: String) {
    DUE_NOW("Due Now"),
    UPCOMING("Upcoming"),
    COMPLETED("Completed")
}

class PingReadyViewModel(
    private val repository: PingReadyRepository,
    private val aiService: GeminiReminderService,
    private val currentUserId: String,
    private val appContext: Context
) : ViewModel() {

    private companion object {
        const val TAG = "PingReadyVM"
        const val STOP_TIMEOUT_MS = 5000L
    }

    val contactsState: StateFlow<UiState<List<Contact>>> = repository.observeContacts(currentUserId)
        .map<List<Contact>, UiState<List<Contact>>> { UiState.Success(it) }
        .catch { error ->
            val firestoreError = generateSequence(error) { it.cause }
                .filterIsInstance<FirebaseFirestoreException>()
                .firstOrNull()
            if (firestoreError == null && error is CancellationException) throw error
            val rootError = firestoreError ?: error
            Log.w(TAG, "Error observing contacts", rootError)
            emit(UiState.Error(rootError.message ?: "Failed to load contacts"))
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS),
            initialValue = UiState.Loading
        )

    val remindersState: StateFlow<UiState<List<Reminder>>> = repository.observeReminders(currentUserId)
        .map<List<Reminder>, UiState<List<Reminder>>> { list ->
            ReminderScheduler.syncAlarms(appContext, list)
            UiState.Success(list)
        }
        .catch { error ->
            val firestoreError = generateSequence(error) { it.cause }
                .filterIsInstance<FirebaseFirestoreException>()
                .firstOrNull()
            if (firestoreError == null && error is CancellationException) throw error
            val rootError = firestoreError ?: error
            Log.w(TAG, "Error observing reminders", rootError)
            emit(UiState.Error(rootError.message ?: "Failed to load reminders"))
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS),
            initialValue = UiState.Loading
        )

    val settingsState: StateFlow<UserSettings> = repository.observeSettings(currentUserId)
        .catch { error ->
            val firestoreError = generateSequence(error) { it.cause }
                .filterIsInstance<FirebaseFirestoreException>()
                .firstOrNull()
            if (firestoreError == null && error is CancellationException) throw error
            Log.w(TAG, "Error observing settings", firestoreError ?: error)
            emit(UserSettings(userId = currentUserId))
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS),
            initialValue = UserSettings(userId = currentUserId)
        )

    private val _quickNote = MutableStateFlow("")
    val quickNote: StateFlow<String> = _quickNote.asStateFlow()

    private val _parseState = MutableStateFlow<ParseUiState>(ParseUiState.Idle)
    val parseState: StateFlow<ParseUiState> = _parseState.asStateFlow()

    private val _toneState = MutableStateFlow<ToneUiState>(ToneUiState.Idle)
    val toneState: StateFlow<ToneUiState> = _toneState.asStateFlow()

    private val _selectedFilter = MutableStateFlow(ReminderFilter.DUE_NOW)
    val selectedFilter: StateFlow<ReminderFilter> = _selectedFilter.asStateFlow()

    private val _pendingSendConfirmation = MutableStateFlow<Reminder?>(null)
    val pendingSendConfirmation: StateFlow<Reminder?> = _pendingSendConfirmation.asStateFlow()

    private val _pendingSendDraft = MutableStateFlow("")
    val pendingSendDraft: StateFlow<String> = _pendingSendDraft.asStateFlow()

    private val _activeReadyReminderId = MutableStateFlow<String?>(null)
    val activeReadyReminderId: StateFlow<String?> = _activeReadyReminderId.asStateFlow()

    private val _snackbarMessage = MutableStateFlow<String?>(null)
    val snackbarMessage: StateFlow<String?> = _snackbarMessage.asStateFlow()

    private val _isSaving = MutableStateFlow(false)
    val isSaving: StateFlow<Boolean> = _isSaving.asStateFlow()

    fun setQuickNote(value: String) {
        _quickNote.value = value
    }

    fun selectFilter(filter: ReminderFilter) {
        _selectedFilter.value = filter
    }

    fun openReadyToSend(reminderId: String) {
        _activeReadyReminderId.value = reminderId
        _toneState.value = ToneUiState.Idle
    }

    fun closeReadyToSend() {
        _activeReadyReminderId.value = null
        _toneState.value = ToneUiState.Idle
    }

    fun consumeSnackbar() {
        _snackbarMessage.value = null
    }

    fun postMessage(msg: String) {
        _snackbarMessage.value = msg
    }

    fun parseQuickNote() {
        val note = _quickNote.value.trim()
        if (note.isEmpty()) {
            _snackbarMessage.value = "Type or dictate a reminder note first."
            return
        }
        val contacts = (contactsState.value as? UiState.Success)?.data ?: emptyList()
        val settings = settingsState.value

        viewModelScope.launch {
            _parseState.value = ParseUiState.Loading
            try {
                val parsed = aiService.parseReminderNote(
                    input = note,
                    contacts = contacts,
                    defaultMorningHour = settings.morningHour.toInt(),
                    defaultMorningMinute = settings.morningMinute.toInt()
                )
                _parseState.value = ParseUiState.Preview(parsed)
            } catch (e: TimeoutCancellationException) {
                Log.e(TAG, "AI note parsing timed out", e)
                _parseState.value = ParseUiState.Error("AI parsing timed out. Please try again.")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "AI note parsing failed", e)
                _parseState.value = ParseUiState.Error(
                    e.localizedMessage ?: "Unable to parse reminder with AI."
                )
            }
        }
    }

    fun updatePreviewDraft(transform: (ParsedReminderDraft) -> ParsedReminderDraft) {
        val current = (_parseState.value as? ParseUiState.Preview)?.draft ?: return
        _parseState.value = ParseUiState.Preview(transform(current))
    }

    fun clearPreview() {
        _parseState.value = ParseUiState.Idle
    }

    fun confirmSchedulePreview() {
        val draft = (_parseState.value as? ParseUiState.Preview)?.draft ?: return
        val settings = settingsState.value
        val isGroup = draft.targetType == TargetType.GROUP
        val normalizedPhone = if (isGroup) {
            ""
        } else {
            PhoneUtils.normalizeWhatsAppPhone(
                draft.matchedPhone,
                settings.defaultCountryCode
            )
        }
        if (!isGroup && !PhoneUtils.isValidOptionalPhone(normalizedPhone)) {
            _snackbarMessage.value = "Please enter a valid phone number or leave it blank."
            return
        }

        viewModelScope.launch {
            _isSaving.value = true
            val result = repository.createReminder(
                userId = currentUserId,
                contactId = draft.matchedContactId,
                recipientName = draft.recipientName,
                recipientPhone = normalizedPhone,
                targetType = draft.targetType,
                relationshipRole = draft.relationshipRole.label,
                category = draft.category,
                draftMessage = draft.draftMessage,
                originalInput = draft.originalInput,
                scheduledAtMillis = draft.scheduledAtMillis,
                recurringAnnual = draft.recurringAnnual && !isGroup
            )
            _isSaving.value = false
            result.onSuccess { newId ->
                val scheduledReminder = Reminder(
                    id = newId,
                    userId = currentUserId,
                    contactId = draft.matchedContactId,
                    recipientName = draft.recipientName,
                    recipientPhone = normalizedPhone,
                    targetType = draft.targetType.name,
                    relationshipRole = draft.relationshipRole.label,
                    category = draft.category.label,
                    draftMessage = draft.draftMessage,
                    scheduledAtMillis = draft.scheduledAtMillis,
                    status = ReminderStatus.SCHEDULED.name,
                    recurringAnnual = draft.recurringAnnual && !isGroup
                )
                ReminderScheduler.scheduleReminder(appContext, scheduledReminder)
                _quickNote.value = ""
                _parseState.value = ParseUiState.Idle
                _selectedFilter.value = if (draft.scheduledAtMillis <= System.currentTimeMillis()) {
                    ReminderFilter.DUE_NOW
                } else {
                    ReminderFilter.UPCOMING
                }
                _snackbarMessage.value = "Scheduled reminder for ${draft.recipientName}"
            }.onFailure { err ->
                _snackbarMessage.value = err.localizedMessage ?: "Failed to save reminder."
            }
        }
    }

    fun saveContact(
        existingId: String?,
        fullName: String,
        rawPhone: String,
        role: RelationshipRole,
        targetType: TargetType = TargetType.INDIVIDUAL,
        birthdayMonth: Int?,
        birthdayDay: Int?,
        birthdayYear: Int?,
        autoBirthdayWish: Boolean,
        onSaved: () -> Unit
    ) {
        val settings = settingsState.value
        val isGroup = targetType == TargetType.GROUP
        val effectiveRole = if (isGroup) RelationshipRole.WHATSAPP_GROUP else role
        viewModelScope.launch {
            _isSaving.value = true
            val result = repository.saveContact(
                userId = currentUserId,
                existingId = existingId,
                fullName = fullName,
                rawPhone = rawPhone,
                defaultCountryCode = settings.defaultCountryCode,
                relationshipRole = effectiveRole,
                targetType = targetType,
                birthdayMonth = birthdayMonth,
                birthdayDay = birthdayDay,
                birthdayYear = birthdayYear,
                autoBirthdayWish = autoBirthdayWish && !isGroup
            )
            result.onSuccess { contactId ->
                val normalizedPhone = if (isGroup) "" else PhoneUtils.normalizeWhatsAppPhone(rawPhone, settings.defaultCountryCode)
                if (!isGroup && autoBirthdayWish && birthdayMonth != null && birthdayDay != null) {
                    val existingBirthdayReminder = (remindersState.value as? UiState.Success)?.data
                        ?.firstOrNull {
                            it.contactId == contactId &&
                                it.category == ReminderCategory.BIRTHDAY.label &&
                                ReminderStatus.fromRaw(it.status) != ReminderStatus.COMPLETED
                        }

                    if (existingBirthdayReminder == null) {
                        val bdayMillis = DateTimeUtils.nextBirthdayMillis(
                            month = birthdayMonth,
                            day = birthdayDay,
                            hour = 9,
                            minute = 0
                        )
                        val wishDraft = when (effectiveRole) {
                            RelationshipRole.SENIOR_FACULTY,
                            RelationshipRole.MANAGER,
                            RelationshipRole.SUPERVISOR ->
                                "Wishing you a very Happy Birthday, ${fullName.trim()}! Hope you have a wonderful year ahead."
                            RelationshipRole.COLLEAGUE ->
                                "Happy Birthday, ${fullName.trim()}! Wishing you a fantastic year ahead."
                            RelationshipRole.FRIEND,
                            RelationshipRole.FAMILY,
                            RelationshipRole.WHATSAPP_GROUP ->
                                "Happy Birthday ${fullName.trim()}! Wishing you loads of happiness and a great year ahead!"
                        }
                        val bdayRes = repository.createReminder(
                            userId = currentUserId,
                            contactId = contactId,
                            recipientName = fullName.trim(),
                            recipientPhone = normalizedPhone,
                            targetType = TargetType.INDIVIDUAL,
                            relationshipRole = effectiveRole.label,
                            category = ReminderCategory.BIRTHDAY,
                            draftMessage = wishDraft,
                            originalInput = "Auto-scheduled annual birthday wish",
                            scheduledAtMillis = bdayMillis,
                            recurringAnnual = true
                        )
                        bdayRes.onSuccess { newReminderId ->
                            ReminderScheduler.scheduleReminder(
                                appContext,
                                Reminder(
                                    id = newReminderId,
                                    userId = currentUserId,
                                    contactId = contactId,
                                    recipientName = fullName.trim(),
                                    recipientPhone = normalizedPhone,
                                    targetType = TargetType.INDIVIDUAL.name,
                                    relationshipRole = effectiveRole.label,
                                    category = ReminderCategory.BIRTHDAY.label,
                                    draftMessage = wishDraft,
                                    scheduledAtMillis = bdayMillis,
                                    status = ReminderStatus.SCHEDULED.name,
                                    recurringAnnual = true
                                )
                            )
                        }
                    } else if (existingBirthdayReminder.recipientPhone != normalizedPhone ||
                        existingBirthdayReminder.recipientName != fullName.trim()
                    ) {
                        repository.updateReminderDetails(
                            userId = currentUserId,
                            reminderId = existingBirthdayReminder.id,
                            recipientName = fullName.trim(),
                            recipientPhone = normalizedPhone,
                            draftMessage = existingBirthdayReminder.draftMessage,
                            scheduledAtMillis = existingBirthdayReminder.scheduledAtMillis
                        )
                    }
                }
                _isSaving.value = false
                _snackbarMessage.value = when {
                    isGroup && existingId == null -> "WhatsApp Group added"
                    isGroup -> "WhatsApp Group updated"
                    existingId == null -> "Contact added"
                    else -> "Contact updated"
                }
                onSaved()
            }.onFailure { err ->
                _isSaving.value = false
                _snackbarMessage.value = err.localizedMessage ?: "Failed to save contact."
            }
        }
    }

    fun importDeviceContacts(
        entries: List<DeviceContactEntry>,
        role: RelationshipRole,
        onDone: () -> Unit
    ) {
        val existingContacts = (contactsState.value as? UiState.Success)?.data ?: emptyList()
        viewModelScope.launch {
            _isSaving.value = true
            repository.importDeviceContacts(
                userId = currentUserId,
                entries = entries,
                role = role,
                existingContacts = existingContacts
            ).onSuccess { count ->
                _isSaving.value = false
                _snackbarMessage.value = if (count > 0) {
                    "Imported $count contact${if (count == 1) "" else "s"} into PingReady"
                } else {
                    "All selected contacts are already saved"
                }
                onDone()
            }.onFailure { err ->
                _isSaving.value = false
                _snackbarMessage.value = err.localizedMessage ?: "Failed to import device contacts."
            }
        }
    }

    fun deleteContact(contact: Contact) {
        viewModelScope.launch {
            repository.deleteContact(currentUserId, contact.id)
                .onSuccess { _snackbarMessage.value = "Removed ${contact.fullName}" }
                .onFailure { _snackbarMessage.value = it.localizedMessage ?: "Failed to delete contact." }
        }
    }

    fun regenerateTone(
        reminder: Reminder,
        currentDraft: String,
        tone: MessageTone,
        onResult: (String) -> Unit
    ) {
        viewModelScope.launch {
            _toneState.value = ToneUiState.Loading(tone)
            try {
                val updated = aiService.regenerateDraftTone(
                    recipientName = reminder.recipientName,
                    relationshipRole = reminder.relationshipRole,
                    category = reminder.category,
                    currentDraft = currentDraft,
                    tone = tone
                )
                _toneState.value = ToneUiState.Idle
                onResult(updated)
            } catch (e: TimeoutCancellationException) {
                Log.e(TAG, "Tone regeneration timed out", e)
                _toneState.value = ToneUiState.Error("AI tone rewrite timed out. Please try again.")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Tone regeneration failed", e)
                _toneState.value = ToneUiState.Error(
                    e.localizedMessage ?: "Failed to regenerate message tone."
                )
            }
        }
    }

    fun updateReminderPhoneAndDraft(
        reminder: Reminder,
        rawPhone: String,
        draftMessage: String,
        onSuccess: (String) -> Unit = {}
    ) {
        val settings = settingsState.value
        val normalizedPhone = PhoneUtils.normalizeWhatsAppPhone(rawPhone, settings.defaultCountryCode)
        if (!PhoneUtils.isValidRequiredPhone(normalizedPhone)) {
            _snackbarMessage.value = "Enter a valid WhatsApp phone number (7–15 digits)."
            return
        }
        viewModelScope.launch {
            _isSaving.value = true
            repository.updateReminderDetails(
                userId = currentUserId,
                reminderId = reminder.id,
                recipientName = reminder.recipientName,
                recipientPhone = normalizedPhone,
                draftMessage = draftMessage,
                scheduledAtMillis = reminder.scheduledAtMillis
            ).onSuccess {
                // Also backfill the linked Contact's phone number if linked and empty
                val contacts = (contactsState.value as? UiState.Success)?.data ?: emptyList()
                val linked = contacts.firstOrNull { it.id == reminder.contactId }
                if (linked != null && linked.phoneNumber.isBlank()) {
                    repository.saveContact(
                        userId = currentUserId,
                        existingId = linked.id,
                        fullName = linked.fullName,
                        rawPhone = normalizedPhone,
                        defaultCountryCode = settings.defaultCountryCode,
                        relationshipRole = RelationshipRole.fromLabel(linked.relationshipRole),
                        birthdayMonth = linked.birthdayMonth?.toInt(),
                        birthdayDay = linked.birthdayDay?.toInt(),
                        birthdayYear = linked.birthdayYear?.toInt(),
                        autoBirthdayWish = linked.autoBirthdayWish
                    )
                }
                _isSaving.value = false
                _snackbarMessage.value = "WhatsApp number saved"
                onSuccess(normalizedPhone)
            }.onFailure { err ->
                _isSaving.value = false
                _snackbarMessage.value = err.localizedMessage ?: "Could not save phone number."
            }
        }
    }

    fun snoozeReminder(reminder: Reminder, minutes: Int) {
        val newMillis = System.currentTimeMillis() + minutes * 60_000L
        viewModelScope.launch {
            repository.snoozeReminder(currentUserId, reminder.id, newMillis)
                .onSuccess {
                    ReminderScheduler.scheduleReminder(
                        appContext,
                        reminder.copy(
                            scheduledAtMillis = newMillis,
                            status = ReminderStatus.SCHEDULED.name
                        )
                    )
                    _activeReadyReminderId.value = null
                    _pendingSendConfirmation.value = null
                    _snackbarMessage.value = if (minutes >= 60) {
                        "Snoozed ${reminder.recipientName} for 1 hour"
                    } else {
                        "Snoozed ${reminder.recipientName} for $minutes min"
                    }
                }
                .onFailure { err ->
                    _snackbarMessage.value = err.localizedMessage ?: "Failed to snooze reminder."
                }
        }
    }

    fun triggerTestNotificationNow(reminder: Reminder) {
        if (!NotificationHelper.hasNotificationPermission(appContext)) {
            _snackbarMessage.value = "Enable notification permission in Settings first to preview alerts."
            return
        }
        NotificationHelper.showReminderNotification(
            context = appContext,
            reminderId = reminder.id,
            recipientName = reminder.recipientName,
            recipientPhone = reminder.recipientPhone,
            targetType = reminder.targetType,
            relationshipRole = reminder.relationshipRole,
            category = reminder.category,
            draftMessage = reminder.draftMessage,
            scheduledAtMillis = reminder.scheduledAtMillis,
            recurringAnnual = reminder.recurringAnnual
        )
        _snackbarMessage.value = "Test notification sent! Tap Send on WhatsApp directly from the alert."
    }

    fun onWhatsAppHandoffStarted(reminder: Reminder, draftText: String) {
        _pendingSendConfirmation.value = reminder
        _pendingSendDraft.value = draftText
        _activeReadyReminderId.value = null
    }

    fun confirmTaskDone() {
        val reminder = _pendingSendConfirmation.value ?: return
        val draft = _pendingSendDraft.value.ifBlank { reminder.draftMessage }
        viewModelScope.launch {
            repository.markReminderSent(currentUserId, reminder, draft)
                .onSuccess { nextYearId ->
                    ReminderScheduler.cancelReminder(appContext, reminder.id)
                    if (!nextYearId.isNullOrBlank() && reminder.recurringAnnual) {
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
                        ReminderScheduler.scheduleReminder(
                            appContext,
                            reminder.copy(
                                id = nextYearId,
                                scheduledAtMillis = nextYearMillis,
                                status = ReminderStatus.SCHEDULED.name
                            )
                        )
                    }
                    NotificationHelper.showTaskDoneNotification(
                        context = appContext,
                        reminderId = reminder.id,
                        recipientName = reminder.recipientName
                    )
                    _pendingSendConfirmation.value = null
                    _pendingSendDraft.value = ""
                    _snackbarMessage.value = "Task Done: Message to ${reminder.recipientName} completed"
                }
                .onFailure { err ->
                    _snackbarMessage.value = err.localizedMessage ?: "Failed to mark reminder as sent."
                }
        }
    }

    fun dismissTaskDonePrompt() {
        _pendingSendConfirmation.value = null
        _pendingSendDraft.value = ""
    }

    fun deleteReminder(reminder: Reminder) {
        viewModelScope.launch {
            repository.deleteReminder(currentUserId, reminder.id)
                .onSuccess {
                    ReminderScheduler.cancelReminder(appContext, reminder.id)
                    if (_pendingSendConfirmation.value?.id == reminder.id) {
                        _pendingSendConfirmation.value = null
                    }
                    if (_activeReadyReminderId.value == reminder.id) {
                        _activeReadyReminderId.value = null
                    }
                    _snackbarMessage.value = "Reminder deleted"
                }
                .onFailure { err ->
                    _snackbarMessage.value = err.localizedMessage ?: "Failed to delete reminder."
                }
        }
    }

    fun saveSettings(countryCode: String, morningHour: Int, morningMinute: Int) {
        viewModelScope.launch {
            _isSaving.value = true
            repository.upsertSettings(
                userId = currentUserId,
                defaultCountryCode = countryCode,
                morningHour = morningHour.toLong(),
                morningMinute = morningMinute.toLong()
            ).onSuccess {
                _isSaving.value = false
                _snackbarMessage.value = "Settings saved"
            }.onFailure { err ->
                _isSaving.value = false
                _snackbarMessage.value = err.localizedMessage ?: "Failed to save settings."
            }
        }
    }
}
