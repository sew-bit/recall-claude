package com.recall.app.scheduler

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.ChronoUnit

/** DONE is Pass, RESET is Lapse, HOLD is a shaky recall that stays on its stage. */
enum class ReviewAction { DONE, RESET, HOLD }
enum class Snooze(val days: Long) { ONE_DAY(1), THREE_DAYS(3) }

data class Schedule(val rung: Int, val nextDue: LocalDate)

/** An activated topic. Drafts have no schedule and are never turned into one of these. */
data class SchedItem(
    val id: String, val rung: Int, val nextDue: LocalDate,
    val archived: Boolean, val createdAt: Long,
    /** The date it first fell due. Earlier than [nextDue] only while snoozed. */
    val lateSince: LocalDate = nextDue
)
data class Capped<T>(val visible: List<T>, val hidden: List<T>)

object Scheduler {
    const val DAILY_CAP = 5

    /** Days late as a share of the stage's interval: 3 days late at R1 beats 3 days at R5. */
    fun urgency(item: SchedItem, today: LocalDate): Double =
        maxOf(ChronoUnit.DAYS.between(item.lateSince, today), 0L).toDouble() /
            Ladder.intervalFor(item.rung)

    private fun mostUrgentFirst(today: LocalDate) =
        compareByDescending<SchedItem> { urgency(it, today) }
            .thenBy { it.lateSince }
            .thenBy { it.createdAt }

    fun create(today: LocalDate): Schedule = atRung(Ladder.MIN_RUNG, today)

    fun done(current: Schedule, today: LocalDate): Schedule =
        atRung(Ladder.advance(current.rung), today)

    fun hold(current: Schedule, today: LocalDate): Schedule = atRung(current.rung, today)

    fun reset(current: Schedule, today: LocalDate): Schedule =
        atRung(Ladder.lapse(current.rung), today)

    fun snooze(current: Schedule, by: Snooze, today: LocalDate): Schedule =
        current.copy(nextDue = today.plusDays(by.days))

    fun isSchedulable(item: SchedItem): Boolean = !item.archived

    /** Every pending item, nextDue <= today, most urgent first. Uncapped. */
    fun ledger(all: List<SchedItem>, today: LocalDate): List<SchedItem> =
        all.filter { !it.nextDue.isAfter(today) && isSchedulable(it) }
            .sortedWith(mostUrgentFirst(today))

    /** ASSUMPTION: a display cap of 5 rows, not a daily completion quota. */
    fun <T> cap(rows: List<T>, expanded: Boolean): Capped<T> =
        if (expanded) Capped(rows, emptyList())
        else Capped(rows.take(DAILY_CAP), rows.drop(DAILY_CAP))

    fun planned(all: List<SchedItem>, today: LocalDate): Int = // includes hidden rows
        ledger(all, today).size

    fun localDate(instant: Instant, zone: ZoneId): LocalDate =
        instant.atZone(zone).toLocalDate()

    private fun atRung(rung: Int, today: LocalDate): Schedule =
        Schedule(rung, Ladder.nextDue(rung, today))
}
