package com.timewatch.shared.time

import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.Month
import kotlinx.datetime.isoDayNumber
import kotlinx.datetime.minus

/** Dates for the app's seasonal looks. */
object Seasons {
    /**
     * The 4th Sunday before Christmas (the first Sunday of Advent): Nov 27 – Dec 3.
     * If Christmas is itself a Sunday, the Sundays before it are Dec 18, 11, 4 and Nov 27.
     */
    fun christmasStart(year: Int): LocalDate {
        val christmas = LocalDate(year, Month.DECEMBER, 25)
        // Days back to the last Sunday strictly before Christmas (1..7), then three more weeks.
        val back = christmas.dayOfWeek.isoDayNumber % 7 // Sunday (7) -> 0
        val lastSunday = christmas.minus(if (back == 0) 7 else back, DateTimeUnit.DAY)
        return lastSunday.minus(21, DateTimeUnit.DAY)
    }

    /** From the 4th Sunday before Christmas through Dec 31. */
    fun isChristmas(date: LocalDate): Boolean = date >= christmasStart(date.year)
}
