package com.timewatch.shared

import com.timewatch.shared.model.formatPhone
import kotlin.test.Test
import kotlin.test.assertEquals

class PhoneTest {
    @Test
    fun formatsTenAndElevenDigits() {
        assertEquals("+1 555-123-4567", formatPhone("(555) 123-4567"))
        assertEquals("+1 555-123-4567", formatPhone("15551234567"))
        assertEquals("+44 207-946-0958", formatPhone("+44 2079460958"))
    }

    @Test
    fun leavesOthersAlone() {
        assertEquals("123-4567", formatPhone(" 123-4567 "))
        assertEquals("555-123-4567 ext 2", formatPhone("555-123-4567 ext 2"))
        assertEquals("", formatPhone(""))
    }
}
