package com.recall.app.scheduler

import java.time.LocalDate

/** Sole authority for scheduling intervals. `rung` 1..5 is displayed as Stage 1..5 (S1-S5). */
object Ladder {
    val intervals: List<Int> = listOf(1, 4, 9, 18, 35)
    const val MIN_RUNG = 1
    const val MAX_RUNG = 5

    fun intervalFor(rung: Int): Int {
        require(rung in MIN_RUNG..MAX_RUNG) { "rung must be in $MIN_RUNG..$MAX_RUNG, was $rung" }
        return intervals[rung - 1]
    }

    fun nextDue(rung: Int, today: LocalDate): LocalDate =
        today.plusDays(intervalFor(rung).toLong())

    fun advance(rung: Int): Int = minOf(rung + 1, MAX_RUNG)
}
