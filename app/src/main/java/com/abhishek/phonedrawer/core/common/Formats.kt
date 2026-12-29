package com.abhishek.phonedrawer.core.common

import android.content.Context
import android.text.format.DateFormat
import android.text.format.DateUtils
import com.abhishek.phonedrawer.R
import com.abhishek.phonedrawer.core.datastore.SizeUnits
import java.text.NumberFormat
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.Date
import java.util.Locale

object Formats {
    /** Mirrors the user's setting; plain field because sizes are formatted while drawing lists. */
    @Volatile var units: SizeUnits = SizeUnits.DECIMAL

    private val decimalUnits = intArrayOf(R.string.unit_b, R.string.unit_kb, R.string.unit_mb, R.string.unit_gb, R.string.unit_tb)
    private val binaryUnits = intArrayOf(R.string.unit_b, R.string.unit_kib, R.string.unit_mib, R.string.unit_gib, R.string.unit_tib)

    fun size(context: Context, bytes: Long): String {
        val (value, unit) = scale(bytes, if (units == SizeUnits.BINARY) 1024.0 else 1000.0)
        val format = NumberFormat.getNumberInstance(locale(context)).apply {
            maximumFractionDigits = if (unit == 0) 0 else if (value < 10) 2 else if (value < 100) 1 else 0
        }
        val names = if (units == SizeUnits.BINARY) binaryUnits else decimalUnits
        return context.getString(names[unit], format.format(value))
    }

    internal fun scale(bytes: Long, base: Double): Pair<Double, Int> {
        var value = bytes.coerceAtLeast(0).toDouble()
        var unit = 0
        while (value >= base && unit < 4) {
            value /= base
            unit++
        }
        return value to unit
    }

    fun exactBytes(context: Context, bytes: Long): String =
        context.getString(R.string.exact_bytes, NumberFormat.getIntegerInstance(locale(context)).format(bytes))

    fun number(context: Context, value: Number): String = NumberFormat.getInstance(locale(context)).format(value)

    fun percent(context: Context, fraction: Float): String =
        NumberFormat.getPercentInstance(locale(context)).format(fraction.coerceIn(0f, 1f).toDouble())

    fun dateTime(context: Context, millis: Long): String =
        if (millis <= 0) context.getString(R.string.unknown) else
            DateUtils.formatDateTime(context, millis, DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_SHOW_TIME or DateUtils.FORMAT_SHOW_YEAR or DateUtils.FORMAT_ABBREV_MONTH)

    /** Compact form for list rows: time for today, otherwise a short date. */
    fun shortDate(context: Context, millis: Long): String {
        if (millis <= 0) return ""
        if (DateUtils.isToday(millis)) return DateFormat.getTimeFormat(context).format(Date(millis))
        return DateUtils.formatDateTime(context, millis, DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_ABBREV_MONTH)
    }

    fun duration(millis: Long): String {
        val total = (millis / 1000).coerceAtLeast(0)
        val h = total / 3600
        val m = total % 3600 / 60
        val s = total % 60
        return if (h > 0) "%d:%02d:%02d".format(Locale.ROOT, h, m, s) else "%d:%02d".format(Locale.ROOT, m, s)
    }

    private fun locale(context: Context): Locale = context.resources.configuration.locales[0]
}

enum class DateGroup { TODAY, YESTERDAY, LAST_7_DAYS, EARLIER }

fun dateGroupOf(millis: Long, today: LocalDate = LocalDate.now(), zone: ZoneId = ZoneId.systemDefault()): DateGroup {
    val day = Instant.ofEpochMilli(millis).atZone(zone).toLocalDate()
    return when {
        !day.isBefore(today) -> DateGroup.TODAY
        day == today.minusDays(1) -> DateGroup.YESTERDAY
        day.isAfter(today.minusDays(8)) -> DateGroup.LAST_7_DAYS
        else -> DateGroup.EARLIER
    }
}
