package com.ennbi.khanqah.ui.library

import com.ennbi.khanqah.data.db.entities.ContentEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ContentSortTest {
    private fun item(id: String, recordedOn: String?, createdAt: String = "2026-12-01 10:00:00+00", category: String = "c1") =
        ContentEntity(
            id = id, titleEn = "T$id", titleUr = "", mediaUrl = "", thumbnailUrl = null, type = "bayan",
            categoryId = category, isVideo = false, duration = null, createdAt = createdAt, recordedOn = recordedOn,
        )

    // Newest first, as the cache and the server return them. Upload order is the reverse of
    // recording order for "old" (an old recording uploaded last), which is the case this feature is for.
    private val cache = listOf(
        item("old", "2019-03-07", createdAt = "2026-12-09 09:00:00+00"),
        item("mid", "2025-06-01", createdAt = "2026-12-02 09:00:00+00"),
        item("new", "2026-11-20", createdAt = "2026-12-01 09:00:00+00"),
    ).sortedByDescending { it.recordedOn }

    @Test fun newestKeepsTheOrderItWasGiven() =
        assertEquals(listOf("new", "mid", "old"), cache.applyFilter(ContentFilter()).map { it.id })

    @Test fun oldestOrdersByRecordingDateNotUploadDate() =
        assertEquals(listOf("old", "mid", "new"), cache.applyFilter(ContentFilter(sort = ContentSort.OLDEST)).map { it.id })

    @Test fun sameDayFallsBackToUploadTime() {
        val twoOnOneDay = listOf(
            item("later", "2026-01-01", createdAt = "2026-12-05 12:00:00+00"),
            item("earlier", "2026-01-01", createdAt = "2026-12-05 08:00:00+00"),
        )
        assertEquals(listOf("earlier", "later"), twoOnOneDay.applyFilter(ContentFilter(sort = ContentSort.OLDEST)).map { it.id })
    }

    @Test fun undatedRowsSortByTheirUploadDay() {
        val mixed = listOf(item("dated", "2026-12-01"), item("undated", null, createdAt = "2026-10-01 10:00:00+00"))
        assertEquals(listOf("undated", "dated"), mixed.applyFilter(ContentFilter(sort = ContentSort.OLDEST)).map { it.id })
    }

    @Test fun oldestStillAppliesTheOtherFilters() {
        val items = listOf(item("a", "2020-01-01", category = "c1"), item("b", "2019-01-01", category = "c2"), item("c", "2018-01-01", category = "c1"))
        assertEquals(listOf("c", "a"), items.applyFilter(ContentFilter(categoryId = "c1", sort = ContentSort.OLDEST)).map { it.id })
    }

    @Test fun oldestAloneCountsAsAnActiveFilter() {
        assertFalse(ContentFilter().isActive)
        assertTrue(ContentFilter(sort = ContentSort.OLDEST).isActive) // so the server supplies the far end of the library
        assertEquals(0, ContentFilter().facetCount)
        assertEquals(1, ContentFilter(sort = ContentSort.OLDEST).facetCount) // the dot on the filter icon
        assertEquals(2, ContentFilter(categoryId = "c1", sort = ContentSort.OLDEST).facetCount)
    }
}
