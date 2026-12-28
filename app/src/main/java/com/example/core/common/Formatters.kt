package com.example.core.common

import java.text.NumberFormat
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import kotlin.math.abs
import kotlin.math.roundToLong

object MoneyFormatter {
    fun formatCents(cents: Long, currencyCode: String = "USD"): String {
        val formatter = NumberFormat.getCurrencyInstance(Locale.US)
        return try {
            formatter.currency = java.util.Currency.getInstance(currencyCode)
            formatter.format(cents / 100.0)
        } catch (_: Exception) {
            val sign = if (cents < 0) "-" else ""
            val absCents = abs(cents)
            "$sign$${absCents / 100}.${(absCents % 100).toString().padStart(2, '0')}"
        }
    }

    fun formatCentsForInput(cents: Long?): String {
        if (cents == null) return ""
        val absCents = abs(cents)
        val sign = if (cents < 0) "-" else ""
        return "$sign${absCents / 100}.${(absCents % 100).toString().padStart(2, '0')}"
    }

    fun parseDollarsToCents(input: String): Long? {
        val cleaned = input.trim()
            .replace("$", "")
            .replace(",", "")
            .replace("USD", "", ignoreCase = true)
            .trim()
        if (cleaned.isEmpty()) return null
        val parsed = cleaned.toDoubleOrNull() ?: return null
        return (parsed * 100.0).roundToLong()
    }
}

object DateFormatter {
    private const val MILLIS_PER_DAY = 86_400_000L

    fun todayEpochDay(): Long {
        val cal = Calendar.getInstance()
        return calendarToEpochDay(
            cal.get(Calendar.YEAR),
            cal.get(Calendar.MONTH) + 1,
            cal.get(Calendar.DAY_OF_MONTH)
        )
    }

    fun calendarToEpochDay(year: Int, month1Based: Int, dayOfMonth: Int): Long {
        val utcCal = Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply {
            clear()
            set(year, month1Based - 1, dayOfMonth, 0, 0, 0)
            set(Calendar.MILLISECOND, 0)
        }
        return utcCal.timeInMillis / MILLIS_PER_DAY
    }

    fun epochDayToYearMonth(epochDay: Long): Pair<Int, Int> {
        val utcCal = Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply {
            timeInMillis = epochDay * MILLIS_PER_DAY
        }
        return utcCal.get(Calendar.YEAR) to (utcCal.get(Calendar.MONTH) + 1)
    }

    fun formatEpochDay(epochDay: Long?, pattern: String = "MM/dd/yyyy"): String {
        if (epochDay == null) return "Date missing"
        val sdf = SimpleDateFormat(pattern, Locale.US).apply {
            timeZone = TimeZone.getTimeZone("UTC")
        }
        return sdf.format(Date(epochDay * MILLIS_PER_DAY))
    }

    fun formatIsoDate(epochDay: Long): String = formatEpochDay(epochDay, "yyyy-MM-dd")

    fun parseUserDateToEpochDay(input: String): Long? {
        val trimmed = input.trim()
        if (trimmed.isEmpty()) return null
        val patterns = listOf("MM/dd/yyyy", "M/d/yyyy", "MM/dd/yy", "M/d/yy", "yyyy-MM-dd", "MM-dd-yyyy")
        for (pattern in patterns) {
            try {
                val sdf = SimpleDateFormat(pattern, Locale.US).apply {
                    timeZone = TimeZone.getTimeZone("UTC")
                    isLenient = false
                }
                val date = sdf.parse(trimmed) ?: continue
                val cal = Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply { time = date }
                val year = cal.get(Calendar.YEAR)
                if (year in 2000..2099) {
                    return date.time / MILLIS_PER_DAY
                }
            } catch (_: Exception) {
                // try next pattern
            }
        }
        return null
    }

    fun formatMonthYear(year: Int, month1Based: Int): String {
        val cal = Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply {
            clear()
            set(year, month1Based - 1, 1)
        }
        val sdf = SimpleDateFormat("MMMM yyyy", Locale.US).apply {
            timeZone = TimeZone.getTimeZone("UTC")
        }
        return sdf.format(cal.time)
    }

    fun monthBoundsEpochDays(year: Int, month1Based: Int): Pair<Long, Long> {
        val start = calendarToEpochDay(year, month1Based, 1)
        val cal = Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply {
            clear()
            set(year, month1Based - 1, 1)
        }
        val maxDay = cal.getActualMaximum(Calendar.DAY_OF_MONTH)
        val end = calendarToEpochDay(year, month1Based, maxDay)
        return start to end
    }

    fun previousMonth(year: Int, month1Based: Int): Pair<Int, Int> {
        return if (month1Based == 1) (year - 1) to 12 else year to (month1Based - 1)
    }

    fun formatTimestamp(millis: Long): String {
        val sdf = SimpleDateFormat("MM/dd/yyyy h:mm a", Locale.US)
        return sdf.format(Date(millis))
    }

    fun currentYearMonthKey(): String {
        val cal = Calendar.getInstance()
        val year = cal.get(Calendar.YEAR)
        val month = cal.get(Calendar.MONTH) + 1
        return "$year-${month.toString().padStart(2, '0')}"
    }
}
