package com.timewatch.app.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.datetime.Instant
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toJavaLocalDate
import kotlinx.datetime.toJavaLocalTime
import kotlinx.datetime.toLocalDateTime
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

/** Locale-aware display formatting. Storage and calculations never use these strings. */
object Fmt {
    /** 24-hour clock; set from the 12/24-hour setting. Compose state, so screens update when it changes. */
    var hour24: Boolean by mutableStateOf(false)

    private val time24 = DateTimeFormatter.ofPattern("HH:mm")
    private val time12 = DateTimeFormatter.ofPattern("h:mm a")
    private val dayLong = DateTimeFormatter.ofPattern("EEEE, MMM d")
    private val dayShort = DateTimeFormatter.ofPattern("EEE, MMM d")
    private val dateMedium = DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM)
    private val monthYear = DateTimeFormatter.ofPattern("MMMM yyyy")
    private val monthShort = DateTimeFormatter.ofPattern("MMM")
    private val weekday = DateTimeFormatter.ofPattern("EEE")
    private val monthDay = DateTimeFormatter.ofPattern("M/d")

    fun time(t: LocalTime): String = (if (hour24) time24 else time12).format(t.toJavaLocalTime())
    fun time(i: Instant, tz: TimeZone): String = time(i.toLocalDateTime(tz).time)
    fun dayLong(d: LocalDate): String = dayLong.format(d.toJavaLocalDate())
    fun dayShort(d: LocalDate): String = dayShort.format(d.toJavaLocalDate())
    fun date(d: LocalDate): String = dateMedium.format(d.toJavaLocalDate())
    fun monthYear(d: LocalDate): String = monthYear.format(d.toJavaLocalDate())
    fun monthShort(d: LocalDate): String = monthShort.format(d.toJavaLocalDate())
    fun weekday(d: LocalDate): String = weekday.format(d.toJavaLocalDate())
    fun monthDay(d: LocalDate): String = monthDay.format(d.toJavaLocalDate())
}
