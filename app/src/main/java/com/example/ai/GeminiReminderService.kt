package com.example.ai

import android.util.Log
import com.example.model.Contact
import com.example.model.MessageTone
import com.example.model.ParsedReminderDraft
import com.example.model.RelationshipRole
import com.example.model.ReminderCategory
import com.example.model.TargetType
import com.example.util.DateTimeUtils
import com.google.firebase.Firebase
import com.google.firebase.ai.GenerativeModel
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.QuotaExceededException
import com.google.firebase.ai.type.RequestTimeoutException
import com.google.firebase.ai.type.Schema
import com.google.firebase.ai.type.ServerException
import com.google.firebase.ai.type.ThinkingLevel
import com.google.firebase.ai.type.content
import com.google.firebase.ai.type.generationConfig
import com.google.firebase.ai.type.thinkingConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withTimeout
import org.json.JSONArray
import org.json.JSONObject

private const val TAG = "GeminiReminderService"
private const val PRIMARY_TIMEOUT_MS = 25_000L
private const val FALLBACK_TIMEOUT_MS = 35_000L

private val TRANSIENT_HTTP_STATUS_REGEX = Regex("\\b(?:429|503|504)\\b")
private val NON_TRANSIENT_HTTP_STATUS_REGEX = Regex("\\b(?:400|401|403)\\b")
private val TRANSIENT_SERVER_ERROR_PHRASES = listOf(
    "unavailable",
    "overloaded",
    "high demand",
    "resource exhausted",
    "resource_exhausted",
    "quota",
    "rate limit",
    "too many requests",
    "deadline exceeded"
)

class GeminiReminderService {

    private val parseSchema = Schema.obj(
        properties = mapOf(
            "recipient_name" to Schema.string(description = "Full name, title, or WhatsApp group name of the recipient"),
            "matched_contact_id" to Schema.string(
                description = "Exact ID from the saved contacts list if matched, otherwise empty string",
                nullable = true
            ),
            "target_type" to Schema.enumeration(
                values = listOf("INDIVIDUAL", "GROUP"),
                description = "Whether the recipient is an individual person or a WhatsApp group"
            ),
            "scheduled_at" to Schema.string(
                description = "Local ISO-8601 timestamp yyyy-MM-dd'T'HH:mm:ss representing when to send the reminder"
            ),
            "category" to Schema.enumeration(
                values = listOf("Work Reminder", "Follow-up", "Birthday", "Personal"),
                description = "Reminder category"
            ),
            "relationship_role" to Schema.enumeration(
                values = listOf(
                    "Senior Faculty",
                    "Manager",
                    "Supervisor",
                    "Colleague",
                    "Friend",
                    "Family",
                    "WhatsApp Group"
                ),
                description = "Matched or inferred relationship role"
            ),
            "draft_message" to Schema.string(
                description = "Polished ready-to-send WhatsApp message tailored to the recipient's relationship role or group audience"
            )
        ),
        optionalProperties = listOf("matched_contact_id")
    )

    private fun parseConfig(level: ThinkingLevel) = generationConfig {
        responseMimeType = "application/json"
        responseSchema = parseSchema
        maxOutputTokens = 4096
        thinkingConfig = thinkingConfig {
            thinkingLevel = level
        }
    }

    private fun toneConfig(level: ThinkingLevel) = generationConfig {
        maxOutputTokens = 2048
        thinkingConfig = thinkingConfig {
            thinkingLevel = level
        }
    }

    private val parseSystemInstruction = content {
        text(
            "You are PingReady's scheduling assistant. Parse casual user reminder notes into a structured JSON object " +
                "and write a ready-to-send WhatsApp message tailored to the recipient's relationship role or group audience. " +
                "Group rules: If the user mentions a WhatsApp group, team chat, lab group, family group, or a saved contact with target_type GROUP, " +
                "set target_type to GROUP, relationship_role to 'WhatsApp Group', and write an inclusive message addressed to the group (e.g., 'Hi everyone,' or 'Hey team,'). " +
                "Tone rules: Senior Faculty / Manager / Supervisor -> respectful, polite, concise professional tone; " +
                "Colleague -> clear, warm, collaborative; Friend / Family -> warm, natural, conversational. " +
                "Time rules: If only a date or 'morning' is specified without an exact clock time, use the user's " +
                "configured default morning time. Always output scheduled_at in yyyy-MM-dd'T'HH:mm:ss local time."
        )
    }

    private val primaryParseModel by lazy {
        Firebase.ai.generativeModel(
            modelName = "gemini-4-hydrogen",
            generationConfig = parseConfig(ThinkingLevel.LOW),
            systemInstruction = parseSystemInstruction
        )
    }

    private val fallbackParseModel by lazy {
        Firebase.ai.generativeModel(
            modelName = "gemini-3.5-flash-lite",
            generationConfig = parseConfig(ThinkingLevel.MINIMAL),
            systemInstruction = parseSystemInstruction
        )
    }

    private val primaryToneModel by lazy {
        Firebase.ai.generativeModel(
            modelName = "gemini-4-hydrogen",
            generationConfig = toneConfig(ThinkingLevel.LOW)
        )
    }

    private val fallbackToneModel by lazy {
        Firebase.ai.generativeModel(
            modelName = "gemini-3.5-flash-lite",
            generationConfig = toneConfig(ThinkingLevel.MINIMAL)
        )
    }

    private fun isTransientAiFailure(e: Exception): Boolean {
        if (e is RequestTimeoutException || e is QuotaExceededException) {
            return true
        }
        if (e is ServerException) {
            val message = e.message.orEmpty().lowercase()
            if ("app check" in message || NON_TRANSIENT_HTTP_STATUS_REGEX.containsMatchIn(message)) {
                return false
            }
            return TRANSIENT_HTTP_STATUS_REGEX.containsMatchIn(message) ||
                TRANSIENT_SERVER_ERROR_PHRASES.any { phrase -> phrase in message }
        }
        return false
    }

    private suspend fun <T> runWithFallback(
        primary: GenerativeModel,
        fallback: GenerativeModel,
        block: suspend (GenerativeModel) -> T
    ): T {
        try {
            return withTimeout(PRIMARY_TIMEOUT_MS) { block(primary) }
        } catch (e: TimeoutCancellationException) {
            currentCoroutineContext().ensureActive()
            Log.w(TAG, "Primary model timed out after ${PRIMARY_TIMEOUT_MS}ms; falling back", e)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (!isTransientAiFailure(e)) {
                throw e
            }
            Log.w(TAG, "Primary model hit transient error; falling back", e)
        }
        return withTimeout(FALLBACK_TIMEOUT_MS) { block(fallback) }
    }

    suspend fun parseReminderNote(
        input: String,
        contacts: List<Contact>,
        defaultMorningHour: Int,
        defaultMorningMinute: Int
    ): ParsedReminderDraft {
        val contactsJson = JSONArray().apply {
            contacts.forEach { contact ->
                put(
                    JSONObject().apply {
                        put("contact_id", contact.id)
                        put("full_name", contact.fullName)
                        put("target_type", contact.resolvedTargetType().name)
                        put("relationship_role", contact.relationshipRole)
                        if (contact.hasBirthday()) {
                            put(
                                "birthday",
                                "${contact.birthdayMonth}-${contact.birthdayDay}"
                            )
                        }
                    }
                )
            }
        }.toString()

        val defaultTimeStr = String.format(
            java.util.Locale.US,
            "%02d:%02d:00",
            defaultMorningHour.coerceIn(0, 23),
            defaultMorningMinute.coerceIn(0, 59)
        )

        val prompt = """
            Current local date/time: ${DateTimeUtils.currentIsoLocal()} (${DateTimeUtils.currentDayOfWeek()})
            Default morning reminder time: $defaultTimeStr
            Saved contacts JSON: $contactsJson
            User note: "${input.trim()}"

            Match the recipient against saved contacts when possible (even by partial name or title like "Dr. Verma", "Rahul", or a group name) and set matched_contact_id to that contact's contact_id. If it refers to a WhatsApp group or team chat (or matches a GROUP contact), set target_type to "GROUP" and relationship_role to "WhatsApp Group". If no contact matches, set matched_contact_id to empty string and infer the best relationship_role and target_type.
        """.trimIndent()

        val jsonString = runWithFallback(primaryParseModel, fallbackParseModel) { model ->
            val buffer = StringBuilder()
            model.generateContentStream(prompt).collect { chunk ->
                buffer.append(chunk.text.orEmpty())
            }
            buffer.toString()
        }

        if (jsonString.isBlank()) {
            throw IllegalStateException("AI returned an empty response. Please try again.")
        }

        val obj = JSONObject(jsonString)
        val rawRecipientName = obj.optString("recipient_name").trim().ifEmpty { "Recipient" }
        val rawContactId = obj.optString("matched_contact_id").trim().takeIf {
            it.isNotEmpty() && !it.equals("null", ignoreCase = true)
        }
        val matchedContact = contacts.firstOrNull { it.id == rawContactId }
            ?: contacts.firstOrNull {
                it.fullName.equals(rawRecipientName, ignoreCase = true) ||
                    it.fullName.contains(rawRecipientName, ignoreCase = true) ||
                    rawRecipientName.contains(it.fullName, ignoreCase = true)
            }

        val resolvedRole = matchedContact?.let { RelationshipRole.fromLabel(it.relationshipRole) }
            ?: RelationshipRole.fromLabel(obj.optString("relationship_role"))

        val aiTargetType = TargetType.fromRaw(obj.optString("target_type"))
        val resolvedTargetType = when {
            matchedContact != null -> matchedContact.resolvedTargetType()
            resolvedRole == RelationshipRole.WHATSAPP_GROUP -> TargetType.GROUP
            else -> aiTargetType
        }
        val finalRole = if (resolvedTargetType == TargetType.GROUP) {
            RelationshipRole.WHATSAPP_GROUP
        } else {
            resolvedRole
        }

        val category = ReminderCategory.fromLabel(obj.optString("category"))
        val scheduledAtMillis = DateTimeUtils.parseIsoToEpochMillis(
            isoString = obj.optString("scheduled_at"),
            defaultHour = defaultMorningHour,
            defaultMinute = defaultMorningMinute
        )
        val draftMessage = obj.optString("draft_message").trim().ifEmpty {
            "Hi $rawRecipientName, just reaching out regarding: ${input.trim()}"
        }

        return ParsedReminderDraft(
            recipientName = matchedContact?.fullName ?: rawRecipientName,
            matchedContactId = matchedContact?.id,
            matchedPhone = if (resolvedTargetType == TargetType.GROUP) "" else matchedContact?.phoneNumber.orEmpty(),
            targetType = resolvedTargetType,
            relationshipRole = finalRole,
            scheduledAtMillis = scheduledAtMillis,
            category = category,
            draftMessage = draftMessage,
            originalInput = input.trim(),
            recurringAnnual = category == ReminderCategory.BIRTHDAY && resolvedTargetType == TargetType.INDIVIDUAL
        )
    }

    suspend fun regenerateDraftTone(
        recipientName: String,
        relationshipRole: String,
        category: String,
        currentDraft: String,
        tone: MessageTone
    ): String {
        val toneGuidance = when (tone) {
            MessageTone.FORMAL -> "Polished, respectful, and formal—ideal for senior faculty, managers, or formal outreach."
            MessageTone.FRIENDLY -> "Warm, upbeat, and personal—natural for colleagues, friends, or family."
            MessageTone.BRIEF -> "Ultra-concise, clear, and direct in 1-2 short sentences while staying polite."
        }

        val prompt = """
            Rewrite this WhatsApp message for $recipientName (Relationship Role: $relationshipRole, Category: $category).
            Target Tone: ${tone.label} ($toneGuidance)
            Original Message: "$currentDraft"

            Return ONLY the rewritten WhatsApp message text with no quotes, labels, or explanation.
        """.trimIndent()

        val result = runWithFallback(primaryToneModel, fallbackToneModel) { model ->
            val buffer = StringBuilder()
            model.generateContentStream(prompt).collect { chunk ->
                buffer.append(chunk.text.orEmpty())
            }
            buffer.toString().trim()
        }

        if (result.isBlank()) {
            throw IllegalStateException("AI returned an empty draft. Please try again.")
        }
        return result.removeSurrounding("\"")
    }
}
