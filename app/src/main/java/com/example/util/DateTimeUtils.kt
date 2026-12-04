package com.example.util

import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

object DateTimeUtils {

    private val dateTimeFormat = SimpleDateFormat("EEE, MMM d • h:mm a", Locale.getDefault())
    private val dateOnlyFormat = SimpleDateFormat("EEE, MMM d, yyyy", Locale.getDefault())
    private val timeOnlyFormat = SimpleDateFormat("h:mm a", Locale.getDefault())
    private val isoLocalFormat = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss", Locale.getDefault())

    fun formatScheduledDateTime(epochMillis: Long): String {
        if (epochMillis <= 0L) return "Not scheduled"
        return dateTimeFormat.format(Date(epochMillis))
    }

    fun formatDateOnly(epochMillis: Long): String {
        if (epochMillis <= 0L) return ""
        return dateOnlyFormat.format(Date(epochMillis))
    }

    fun formatTimeOnly(hour: Int, minute: Int): String {
        val cal = Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, hour.coerceIn(0, 23))
            set(Calendar.MINUTE, minute.coerceIn(0, 59))
        }
        return timeOnlyFormat.format(cal.time)
    }

    fun formatBirthday(month: Int, day: Int, year: Int? = null): String {
        val cal = Calendar.getInstance().apply {
            set(Calendar.MONTH, (month - 1).coerceIn(0, 11))
            set(Calendar.DAY_OF_MONTH, day.coerceIn(1, 31))
            if (year != null) set(Calendar.YEAR, year)
        }
        val pattern = if (year != null) "MMM d, yyyy" else "MMM d"
        return SimpleDateFormat(pattern, Locale.getDefault()).format(cal.time)
    }

    fun currentIsoLocal(): String = isoLocalFormat.format(Date())

    fun currentDayOfWeek(): String =
        SimpleDateFormat("EEEE", Locale.getDefault()).format(Date())

    /**
     * Parses an ISO-8601 local or offset timestamp returned by Gemini into epoch millis.
     * Falls back to tomorrow at [defaultHour]:[defaultMinute] if unparseable.
     */
    fun parseIsoToEpochMillis(
        isoString: String,
        defaultHour: Int = 9,
        defaultMinute: Int = 0
    ): Long {
        val cleaned = isoString.trim()
        val patterns = listOf(
            "yyyy-MM-dd'T'HH:mm:ssXXX",
            "yyyy-MM-dd'T'HH:mm:ss.SSSXXX",
            "yyyy-MM-dd'T'HH:mm:ss'Z'",
            "yyyy-MM-dd'T'HH:mm:ss",
            "yyyy-MM-dd'T'HH:mm",
            "yyyy-MM-dd HH:mm:ss",
            "yyyy-MM-dd HH:mm",
            "yyyy-MM-dd"
        )
        for (pattern in patterns) {
            try {
                val sdf = SimpleDateFormat(pattern, Locale.US)
                sdf.isLenient = false
                val parsed = sdf.parse(cleaned)
                if (parsed != null) {
                    if (pattern == "yyyy-MM-dd") {
                        val cal = Calendar.getInstance().apply {
                            time = parsed
                            set(Calendar.HOUR_OF_DAY, defaultHour)
                            set(Calendar.MINUTE, defaultMinute)
                            set(Calendar.SECOND, 0)
                            set(Calendar.MILLISECOND, 0)
                        }
                        return cal.timeInMillis
                    }
                    return parsed.time
                }
            } catch (_: Exception) {
                // try next pattern
            }
        }
        val cal = Calendar.getInstance().apply {
            add(Calendar.DAY_OF_YEAR, 1)
            set(Calendar.HOUR_OF_DAY, defaultHour)
            set(Calendar.MINUTE, defaultMinute)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        return cal.timeInMillis
    }

    /**
     * Computes the next occurrence of [month] (1..12) and [day] (1..31) at [hour]:[minute].
     * If this year's birthday has already passed (or is earlier today), schedules for next year.
     */
    fun nextBirthdayMillis(
        month: Int,
        day: Int,
        hour: Int = 9,
        minute: Int = 0,
        forceNextYear: Boolean = false
    ): Long {
        val now = Calendar.getInstance()
        val target = Calendar.getInstance().apply {
            set(Calendar.MONTH, (month - 1).coerceIn(0, 11))
            val maxDay = getActualMaximum(Calendar.DAY_OF_MONTH)
            set(Calendar.DAY_OF_MONTH, day.coerceIn(1, maxDay))
            set(Calendar.HOUR_OF_DAY, hour.coerceIn(0, 23))
            set(Calendar.MINUTE, minute.coerceIn(0, 59))
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        if (forceNextYear || target.timeInMillis <= now.timeInMillis) {
            target.add(Calendar.YEAR, 1)
            val maxDayNextYear = target.getActualMaximum(Calendar.DAY_OF_MONTH)
            target.set(Calendar.DAY_OF_MONTH, day.coerceIn(1, maxDayNextYear))
        }
        return target.timeInMillis
    }

    fun formatRelativeLabel(scheduledAtMillis: Long, nowMillis: Long = System.currentTimeMillis()): String {
        val diff = scheduledAtMillis - nowMillis
        val absMinutes = kotlin.math.abs(diff) / 60_000L
        return when {
            diff <= 0L && absMinutes < 2 -> "Due right now"
            diff <= 0L && absMinutes < 60 -> "Due ${absMinutes}m ago"
            diff <= 0L && absMinutes < 1440 -> "Due ${absMinutes / 60}h ago"
            diff <= 0L -> "Overdue by ${absMinutes / 1440}d"
            absMinutes < 60 -> "In ${absMinutes.coerceAtLeast(1)}m"
            absMinutes < 1440 -> "In ${absMinutes / 60}h ${absMinutes % 60}m"
            else -> "In ${absMinutes / 1440}d"
        }
    }
}
