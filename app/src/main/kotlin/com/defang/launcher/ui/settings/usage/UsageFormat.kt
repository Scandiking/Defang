package com.defang.launcher.ui.settings.usage

import android.text.format.DateFormat
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.defang.launcher.R
import java.text.NumberFormat
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

/** "2 hours and 5 minutes" / "45 minutes". */
@Composable
internal fun formatMinutes(minutes: Long): String =
    if (minutes >= 60) {
        stringResource(R.string.usage_hours_minutes, minutes / 60, minutes % 60)
    } else {
        stringResource(R.string.usage_minutes, minutes)
    }

/** Short Y-axis label: "0", "30 m" below an hour, otherwise "1.5 h" / "1,5 t". */
@Composable
internal fun formatAxisMinutes(minutes: Long, locale: Locale): String =
    if (minutes == 0L) {
        "0"
    } else if (minutes < 60) {
        stringResource(R.string.usage_axis_minutes, minutes.toString())
    } else {
        stringResource(R.string.usage_axis_hours, formatAxisHours(minutes, locale))
    }

/** Hours with at most one decimal, in the locale's number format. */
internal fun formatAxisHours(minutes: Long, locale: Locale): String =
    NumberFormat.getNumberInstance(locale).apply {
        minimumFractionDigits = 0
        maximumFractionDigits = 1
    }.format(minutes / 60.0)

private val AXIS_STEPS = longArrayOf(15, 30, 60, 120, 240, 480, 720)

/**
 * Smallest "nice" step (minutes) so that [steps] steps reach [maxMinutes].
 * Past 12 h per step it keeps doubling, so long monthly totals still fit.
 */
internal fun niceAxisStep(maxMinutes: Long, steps: Int): Long {
    val needed = (maxMinutes + steps - 1) / steps
    AXIS_STEPS.firstOrNull { it >= needed }?.let { return it }
    var step = AXIS_STEPS.last()
    while (step < needed) step *= 2
    return step
}

/** [date] with the fields of [skeleton] in the order and style of [locale]. */
internal fun formatDate(date: LocalDate, skeleton: String, locale: Locale): String =
    DateTimeFormatter.ofPattern(DateFormat.getBestDateTimePattern(locale, skeleton), locale).format(date)

/** "23 Dec – 29 Dec 2026"; both years only when they differ. */
internal fun formatDateRange(first: LocalDate, last: LocalDate, locale: Locale): String {
    val firstSkeleton = if (first.year == last.year) "dMMM" else "dMMMyyyy"
    return "${formatDate(first, firstSkeleton, locale)} – ${formatDate(last, "dMMMyyyy", locale)}"
}

/** Short label under a bar: weekday, first day of the week, or month. */
internal fun axisDateLabel(start: LocalDate, bucket: Bucket, locale: Locale): String =
    formatDate(
        start,
        when (bucket) {
            Bucket.DAY -> "EEE"
            Bucket.WEEK -> "Md"
            Bucket.MONTH -> "MMM"
        },
        locale,
    )

/** Full name of a tapped bar's period, ending at [lastDay] at the latest. */
internal fun bucketDateLabel(start: LocalDate, bucket: Bucket, lastDay: LocalDate, locale: Locale): String =
    when (bucket) {
        Bucket.DAY -> formatDate(start, "EEEEdMMM", locale)
        Bucket.WEEK -> formatDateRange(start, minOf(start.plusDays(6), lastDay), locale)
        Bucket.MONTH -> formatDate(start, "MMMMyyyy", locale)
    }
