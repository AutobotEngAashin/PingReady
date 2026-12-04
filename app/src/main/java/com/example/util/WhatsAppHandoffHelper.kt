package com.example.util

import android.content.Context
import android.content.Intent
import com.example.model.TargetType

object WhatsAppHandoffHelper {

    fun buildSendIntent(
        context: Context,
        targetType: TargetType,
        recipientPhone: String,
        message: String
    ): Intent? {
        return when (targetType) {
            TargetType.GROUP -> {
                val baseIntent = Intent(Intent.ACTION_SEND).apply {
                    type = "text/plain"
                    putExtra(Intent.EXTRA_TEXT, message)
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                val pm = context.packageManager
                val whatsappPackage = listOf("com.whatsapp", "com.whatsapp.w4b").firstOrNull { pkg ->
                    val probe = Intent(baseIntent).setPackage(pkg)
                    probe.resolveActivity(pm) != null
                }
                if (whatsappPackage != null) {
                    baseIntent.setPackage(whatsappPackage)
                    baseIntent
                } else {
                    Intent.createChooser(baseIntent, "Share to WhatsApp Group").apply {
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    }
                }
            }
            TargetType.INDIVIDUAL -> {
                val digits = recipientPhone.filter { it.isDigit() }
                if (!PhoneUtils.isValidRequiredPhone(digits)) return null
                Intent(Intent.ACTION_VIEW, PhoneUtils.buildWhatsAppUri(digits, message)).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
            }
        }
    }
}
