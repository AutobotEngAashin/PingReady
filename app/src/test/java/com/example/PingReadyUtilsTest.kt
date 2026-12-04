package com.example

import com.example.model.Contact
import com.example.model.RelationshipRole
import com.example.model.Reminder
import com.example.model.TargetType
import com.example.util.DateTimeUtils
import com.example.util.PhoneUtils
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PingReadyUtilsTest {

    @Test
    fun normalizeWhatsAppPhone_stripsFormattingAndPrependsDefaultCountryCode() {
        assertEquals("919876543210", PhoneUtils.normalizeWhatsAppPhone("98765 43210", "91"))
        assertEquals("919876543210", PhoneUtils.normalizeWhatsAppPhone("+91-987-654-3210", "91"))
        assertEquals("919876543210", PhoneUtils.normalizeWhatsAppPhone("09876543210", "91"))
        assertEquals("14155551234", PhoneUtils.normalizeWhatsAppPhone("+1 (415) 555-1234", "91"))
        assertEquals("", PhoneUtils.normalizeWhatsAppPhone("   ", "91"))
    }

    @Test
    fun phoneValidation_checksDigitLength() {
        assertTrue(PhoneUtils.isValidOptionalPhone(""))
        assertTrue(PhoneUtils.isValidOptionalPhone("919876543210"))
        assertFalse(PhoneUtils.isValidRequiredPhone(""))
        assertFalse(PhoneUtils.isValidRequiredPhone("12345"))
    }

    @Test
    fun parseIsoToEpochMillis_handlesIsoTimestampsAndDateOnlyFallback() {
        val full = DateTimeUtils.parseIsoToEpochMillis("2026-12-15T09:00:00", defaultHour = 9, defaultMinute = 0)
        val dateOnly = DateTimeUtils.parseIsoToEpochMillis("2026-12-15", defaultHour = 9, defaultMinute = 0)
        assertEquals(full, dateOnly)
    }

    @Test
    fun targetTypeAndGroupRole_resolveGracefullyForLegacyAndGroupItems() {
        assertEquals(TargetType.INDIVIDUAL, TargetType.fromRaw(null))
        assertEquals(TargetType.INDIVIDUAL, TargetType.fromRaw(""))
        assertEquals(TargetType.GROUP, TargetType.fromRaw("GROUP"))
        assertEquals(TargetType.GROUP, TargetType.fromRaw("WhatsApp Group"))
        assertEquals(RelationshipRole.WHATSAPP_GROUP, RelationshipRole.fromLabel("WhatsApp Group"))

        val legacyContact = Contact(fullName = "Dr. Verma", targetType = "")
        val groupReminder = Reminder(recipientName = "Research Lab", targetType = "GROUP")
        assertEquals(TargetType.INDIVIDUAL, legacyContact.resolvedTargetType())
        assertEquals(TargetType.GROUP, groupReminder.resolvedTargetType())
    }
}
