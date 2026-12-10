package com.khanqah.admin.ui.common

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.util.TimeZone

class RecordingDateTest {
    @Test
    fun `displays as day, short month, year`() {
        assertEquals("10 Dec 2026", LocalDate.of(2026, 12, 10).display())
        assertEquals("1 Jan 2025", LocalDate.of(2025, 1, 1).display())
    }

    // The picker speaks UTC milliseconds. Whatever time zone the phone is in, the day the
    // admin tapped must come back as the same day.
    @Test
    fun `picker conversion round-trips in every time zone`() {
        val original = TimeZone.getDefault()
        try {
            for (id in listOf("Asia/Kolkata", "Pacific/Auckland", "America/Los_Angeles", "UTC", "Pacific/Kiritimati")) {
                TimeZone.setDefault(TimeZone.getTimeZone(id))
                val day = LocalDate.of(2026, 3, 1)
                assertEquals(id, day, dateFromPickerMillis(day.toPickerMillis()))
            }
        } finally {
            TimeZone.setDefault(original)
        }
    }

    @Test
    fun `reads the date the server sends`() {
        assertEquals(LocalDate.of(2026, 12, 10), parseRecordedOn("2026-12-10"))
        assertEquals(LocalDate.of(2026, 12, 10), parseRecordedOn("2026-12-10T00:00:00Z"))
        assertNull(parseRecordedOn(null))
        assertNull(parseRecordedOn(""))
        assertNull(parseRecordedOn("not a date"))
    }

    @Test
    fun `cannot pick a day after today`() {
        val today = LocalDate.of(2026, 12, 10)
        val rule = UpToToday(today)
        assertTrue(rule.isSelectableDate(today.toPickerMillis()))
        assertTrue(rule.isSelectableDate(today.minusYears(8).toPickerMillis()))
        assertFalse(rule.isSelectableDate(today.plusDays(1).toPickerMillis()))
        assertTrue(rule.isSelectableYear(2026))
        assertFalse(rule.isSelectableYear(2027))
    }
}
