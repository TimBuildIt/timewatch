package com.timewatch.shared.time

import kotlin.time.Duration

private fun Long.pad2(): String = toString().padStart(2, '0')

/** "7:05:09" — hours are not wrapped at 24. Negative durations render as zero. */
fun Duration.formatHms(): String {
    val total = inWholeSeconds.coerceAtLeast(0)
    return "${total / 3600}:${(total % 3600 / 60).pad2()}:${(total % 60).pad2()}"
}

/** "7h 05m" — truncated to whole minutes; always shows hours so it can't be mistaken for decimal hours. */
fun Duration.formatHm(): String {
    val minutes = inWholeMinutes.coerceAtLeast(0)
    return "${minutes / 60}h ${(minutes % 60).pad2()}m"
}

/** "7:05" — for spreadsheets (CSV), which read it as a time. */
fun Duration.formatClockHm(): String {
    val minutes = inWholeMinutes.coerceAtLeast(0)
    return "${minutes / 60}:${(minutes % 60).pad2()}"
}

/** "9h", "45m" — rounded to whole hours (whole minutes under an hour), for tight chart labels. */
fun Duration.formatRoundHours(): String {
    val minutes = inWholeMinutes.coerceAtLeast(0)
    return if (minutes < 60) "${minutes}m" else "${(minutes + 30) / 60}h"
}

/** "7.08" — decimal hours rounded to two places, as used on invoices. */
fun Duration.formatDecimalHours(): String {
    val hundredths = (inWholeSeconds.coerceAtLeast(0) * 100 + 1800) / 3600
    return "${hundredths / 100}.${(hundredths % 100).pad2()}"
}

/** "12h 33m", "45m" — truncated to whole minutes. */
fun Duration.formatHoursMinutes(): String {
    val minutes = inWholeMinutes.coerceAtLeast(0)
    return if (minutes < 60) "${minutes}m" else "${minutes / 60}h ${(minutes % 60).pad2()}m"
}
