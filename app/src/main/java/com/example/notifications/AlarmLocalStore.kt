package com.example.notifications

import android.content.Context
import com.example.model.TargetType
import org.json.JSONObject

data class StoredAlarmPayload(
    val reminderId: String,
    val recipientName: String,
    val recipientPhone: String,
    val targetType: String,
    val relationshipRole: String,
    val category: String,
    val draftMessage: String,
    val scheduledAtMillis: Long,
    val recurringAnnual: Boolean
)

object AlarmLocalStore {
    private const val PREFS_NAME = "pingready_alarms_store"

    fun save(context: Context, payload: StoredAlarmPayload) {
        val json = JSONObject().apply {
            put("reminderId", payload.reminderId)
            put("recipientName", payload.recipientName)
            put("recipientPhone", payload.recipientPhone)
            put("targetType", payload.targetType)
            put("relationshipRole", payload.relationshipRole)
            put("category", payload.category)
            put("draftMessage", payload.draftMessage)
            put("scheduledAtMillis", payload.scheduledAtMillis)
            put("recurringAnnual", payload.recurringAnnual)
        }.toString()

        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(payload.reminderId, json)
            .apply()
    }

    fun remove(context: Context, reminderId: String) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .remove(reminderId)
            .apply()
    }

    fun getAll(context: Context): List<StoredAlarmPayload> {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        return prefs.all.values.mapNotNull { raw ->
            val str = raw as? String ?: return@mapNotNull null
            try {
                val obj = JSONObject(str)
                StoredAlarmPayload(
                    reminderId = obj.getString("reminderId"),
                    recipientName = obj.getString("recipientName"),
                    recipientPhone = obj.optString("recipientPhone", ""),
                    targetType = obj.optString("targetType", TargetType.INDIVIDUAL.name),
                    relationshipRole = obj.optString("relationshipRole", "Friend"),
                    category = obj.optString("category", "Personal"),
                    draftMessage = obj.optString("draftMessage", ""),
                    scheduledAtMillis = obj.getLong("scheduledAtMillis"),
                    recurringAnnual = obj.optBoolean("recurringAnnual", false)
                )
            } catch (_: Exception) {
                null
            }
        }
    }
}
