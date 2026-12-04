package com.example.util

import android.net.Uri

object PhoneUtils {

    /**
     * Strips '+', spaces, dashes, parentheses, and non-digit characters.
     * If a 10-digit number is entered, prepends [defaultCountryCode] (defaults to "91").
     * If an 11-digit number starting with '0' is entered, strips the leading '0' and prepends [defaultCountryCode].
     */
    fun normalizeWhatsAppPhone(rawInput: String, defaultCountryCode: String = "91"): String {
        val cleanCountry = defaultCountryCode.filter { it.isDigit() }.ifEmpty { "91" }
        val digitsOnly = rawInput.filter { it.isDigit() }
        if (digitsOnly.isEmpty()) return ""

        return when {
            digitsOnly.length == 10 -> "$cleanCountry$digitsOnly"
            digitsOnly.length == 11 && digitsOnly.startsWith("0") ->
                "$cleanCountry${digitsOnly.drop(1)}"
            else -> digitsOnly
        }
    }

    fun isValidOptionalPhone(digitsOnly: String): Boolean {
        if (digitsOnly.isEmpty()) return true
        return digitsOnly.length in 7..15 && digitsOnly.all { it.isDigit() }
    }

    fun isValidRequiredPhone(digitsOnly: String): Boolean {
        return digitsOnly.length in 7..15 && digitsOnly.all { it.isDigit() }
    }

    fun formatForDisplay(digitsOnly: String): String {
        if (digitsOnly.isBlank()) return "No phone number"
        return if (digitsOnly.startsWith("91") && digitsOnly.length == 12) {
            "+91 ${digitsOnly.substring(2, 7)} ${digitsOnly.substring(7)}"
        } else {
            "+$digitsOnly"
        }
    }

    fun buildWhatsAppUri(digitsOnlyPhone: String, message: String): Uri {
        val normalizedDigits = digitsOnlyPhone.filter { it.isDigit() }
        val encodedMessage = Uri.encode(message)
        return Uri.parse("https://wa.me/$normalizedDigits?text=$encodedMessage")
    }
}
