package com.recall.app.scheduler

import java.time.Duration
import java.time.LocalDateTime

/** Which started topic the bottom line shows: it moves on every 3 hours of local time. */
object StartedRotation {
    const val SLOT_HOURS = 3

    fun slot(now: LocalDateTime): Long =
        now.toLocalDate().toEpochDay() * (24 / SLOT_HOURS) + now.hour / SLOT_HOURS

    fun <T> pick(rows: List<T>, now: LocalDateTime): T? =
        if (rows.isEmpty()) null else rows[Math.floorMod(slot(now), rows.size.toLong()).toInt()]

    /** Milliseconds from [now] to the start of the next slot. Always positive. */
    fun millisToNextSlot(now: LocalDateTime): Long {
        val start = now.toLocalDate().atStartOfDay()
            .plusHours(((now.hour / SLOT_HOURS + 1) * SLOT_HOURS).toLong())
        return Duration.between(now, start).toMillis().coerceAtLeast(1L)
    }
}
