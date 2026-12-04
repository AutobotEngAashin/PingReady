package com.example.util

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.provider.ContactsContract
import androidx.core.content.ContextCompat

data class DeviceContactEntry(
    val key: String,
    val displayName: String,
    val normalizedPhone: String
)

object DeviceContactsHelper {

    fun hasContactsPermission(context: Context): Boolean {
        return ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.READ_CONTACTS
        ) == PackageManager.PERMISSION_GRANTED
    }

    fun loadDeviceContacts(
        context: Context,
        defaultCountryCode: String
    ): List<DeviceContactEntry> {
        if (!hasContactsPermission(context)) return emptyList()

        val seenPhones = HashSet<String>()
        val results = mutableListOf<DeviceContactEntry>()

        val projection = arrayOf(
            ContactsContract.CommonDataKinds.Phone.CONTACT_ID,
            ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME,
            ContactsContract.CommonDataKinds.Phone.NUMBER
        )

        context.contentResolver.query(
            ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
            projection,
            null,
            null,
            "${ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME} ASC"
        )?.use { cursor ->
            val idIdx = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Phone.CONTACT_ID)
            val nameIdx = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME)
            val numIdx = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Phone.NUMBER)

            while (cursor.moveToNext()) {
                val rawName = if (nameIdx >= 0) cursor.getString(nameIdx).orEmpty().trim() else ""
                val rawNumber = if (numIdx >= 0) cursor.getString(numIdx).orEmpty().trim() else ""
                val normalized = PhoneUtils.normalizeWhatsAppPhone(rawNumber, defaultCountryCode)
                if (rawName.isNotEmpty() && PhoneUtils.isValidRequiredPhone(normalized)) {
                    if (seenPhones.add(normalized)) {
                        val contactId = if (idIdx >= 0) cursor.getString(idIdx).orEmpty() else normalized
                        results.add(
                            DeviceContactEntry(
                                key = "${contactId}_$normalized",
                                displayName = rawName,
                                normalizedPhone = normalized
                            )
                        )
                    }
                }
            }
        }
        return results
    }
}
