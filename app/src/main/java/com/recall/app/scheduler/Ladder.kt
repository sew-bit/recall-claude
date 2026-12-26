package com.recall.app.scheduler

import java.time.LocalDate

/** Sole authority for scheduling intervals. `rung` 1..6 is displayed as R1-R6. */
object Ladder {
    val intervals: List<Int> = listOf(1, 4, 9, 18, 35, 70)
    const val MIN_RUNG = 1
    const val MAX_RUNG = 6

    /** How many stages a lapse costs. */
    const val LAPSE_DROP = 2

    fun intervalFor(rung: Int): Int {
        require(rung in MIN_RUNG..MAX_RUNG) { "rung must be in $MIN_RUNG..$MAX_RUNG, was $rung" }
        return intervals[rung - 1]
    }

    fun nextDue(rung: Int, today: LocalDate): LocalDate =
        today.plusDays(intervalFor(rung).toLong())

    fun advance(rung: Int): Int = minOf(rung + 1, MAX_RUNG)

    fun lapse(rung: Int): Int = maxOf(rung - LAPSE_DROP, MIN_RUNG)
}
