package com.timewatch.shared

import com.timewatch.shared.time.Seasons
import kotlinx.datetime.DayOfWeek
import kotlinx.datetime.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class SeasonsTest {
    @Test
    fun christmasStartsOnTheFirstSundayOfAdvent() {
        assertEquals(LocalDate(2026, 11, 29), Seasons.christmasStart(2026))
        assertEquals(LocalDate(2025, 11, 30), Seasons.christmasStart(2025))
        assertEquals(LocalDate(2024, 12, 1), Seasons.christmasStart(2024))
        assertEquals(LocalDate(2023, 12, 3), Seasons.christmasStart(2023)) // Christmas on a Monday
        assertEquals(LocalDate(2022, 11, 27), Seasons.christmasStart(2022)) // Christmas on a Sunday
        (2000..2100).forEach { y ->
            val s = Seasons.christmasStart(y)
            assertEquals(DayOfWeek.SUNDAY, s.dayOfWeek)
            assertTrue(s >= LocalDate(y, 11, 27) && s <= LocalDate(y, 12, 3), "$y: $s")
        }
    }

    @Test
    fun seasonRunsToTheEndOfTheYear() {
        assertFalse(Seasons.isChristmas(LocalDate(2026, 11, 28)))
        assertTrue(Seasons.isChristmas(LocalDate(2026, 11, 29)))
        assertTrue(Seasons.isChristmas(LocalDate(2026, 12, 31)))
        assertFalse(Seasons.isChristmas(LocalDate(2027, 1, 1)))
        assertFalse(Seasons.isChristmas(LocalDate(2026, 7, 4)))
    }
}
