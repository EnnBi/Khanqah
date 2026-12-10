package com.ennbi.khanqah.ui.utils

import com.ennbi.khanqah.data.db.entities.ContentEntity
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

// The day a recording was made (recorded_on on the server), shown on cards and the player and
// used for Newest / Oldest. It is a plain calendar date, so no time zone conversion happens.

private val DISPLAY = DateTimeFormatter.ofPattern("d MMM yyyy", Locale.ENGLISH)

/** The calendar day at the start of a server date ("2026-12-10") or timestamp, or null. */
fun dayOf(value: String?): LocalDate? =
    value?.trim()?.take(10)?.let { try { LocalDate.parse(it) } catch (_: Exception) { null } }

/** "10 Dec 2026", or "" when there is no date. */
fun formatDay(day: LocalDate?): String = day?.format(DISPLAY).orEmpty()

/**
 * When the recording was made. Rows cached before the server sent the date fall back to the day
 * they were uploaded, which is also what the server uses for recordings that were never dated.
 */
fun ContentEntity.recordedDay(): LocalDate? = dayOf(recordedOn) ?: dayOf(createdAt)
