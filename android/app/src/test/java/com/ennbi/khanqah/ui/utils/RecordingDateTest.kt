package com.ennbi.khanqah.ui.utils

import com.ennbi.khanqah.data.db.entities.ContentEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDate

class RecordingDateTest {
    private fun item(recordedOn: String?, createdAt: String = "") = ContentEntity(
        id = "1", titleEn = "T", titleUr = "", mediaUrl = "", thumbnailUrl = null, type = "bayan",
        categoryId = "c", isVideo = false, duration = null, createdAt = createdAt, recordedOn = recordedOn,
    )

    @Test fun readsPlainDatesAndTimestamps() {
        assertEquals(LocalDate.of(2026, 12, 10), dayOf("2026-12-10"))
        assertEquals(LocalDate.of(2026, 5, 23), dayOf("2026-05-23 23:18:22.534163+00"))
        assertEquals(LocalDate.of(2026, 5, 23), dayOf("2026-05-23T23:18:22Z"))
    }

    @Test fun ignoresAnythingElse() {
        assertNull(dayOf(null))
        assertNull(dayOf(""))
        assertNull(dayOf("yesterday"))
    }

    @Test fun formatsForDisplay() {
        assertEquals("10 Dec 2026", formatDay(LocalDate.of(2026, 12, 10)))
        assertEquals("1 Jan 2025", formatDay(LocalDate.of(2025, 1, 1)))
        assertEquals("", formatDay(null))
    }

    @Test fun recordingDateWinsOverUploadDate() {
        assertEquals(LocalDate.of(2019, 3, 7), item("2019-03-07", "2026-12-10 08:00:00+00").recordedDay())
    }

    @Test fun cachedRowsWithoutADateFallBackToTheUploadDay() {
        assertEquals(LocalDate.of(2026, 12, 10), item(null, "2026-12-10 08:00:00+00").recordedDay())
        assertEquals(LocalDate.of(2026, 12, 10), item("", "2026-12-10 08:00:00+00").recordedDay())
    }
}
