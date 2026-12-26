package com.recall.app.scheduler

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.experimental.runners.Enclosed
import org.junit.runner.RunWith
import org.junit.runners.Parameterized

private val TODAY: LocalDate = LocalDate.of(2026, 1, 10)

private fun item(
    id: String,
    rung: Int = 1,
    nextDue: LocalDate = TODAY,
    archived: Boolean = false,
    createdAt: Long = 0L
) = SchedItem(id, rung, nextDue, archived, createdAt)

private fun ids(rows: List<SchedItem>) = rows.map { it.id }

@RunWith(Enclosed::class)
class SchedulerTest {

    /** (a) Full progression. */
    @RunWith(Parameterized::class)
    class Progression(
        private val from: Int,
        private val to: Int,
        private val days: Long
    ) {
        companion object {
            @JvmStatic
            @Parameterized.Parameters(name = "S{0} DONE -> S{1}, +{2}d")
            fun cases(): List<Array<Any>> = listOf(
                arrayOf<Any>(1, 2, 4L),
                arrayOf<Any>(2, 3, 9L),
                arrayOf<Any>(3, 4, 18L),
                arrayOf<Any>(4, 5, 35L),
                arrayOf<Any>(5, 6, 70L),
                arrayOf<Any>(6, 6, 70L)
            )
        }

        @Test
        fun doneAdvancesAndSchedulesFromToday() {
            // The old due date is deliberately overdue: the new one counts from today.
            val result = Scheduler.done(Schedule(from, TODAY.minusDays(3)), TODAY)
            assertEquals(Schedule(to, TODAY.plusDays(days)), result)
        }
    }

    class LadderRules {
        @Test
        fun intervalsAreFixed() {
            assertEquals(listOf(1, 4, 9, 18, 35, 70), Ladder.intervals)
        }

        @Test
        fun cumulativeReviewDaysMatchSpec() {
            var date = TODAY
            var schedule = Scheduler.create(date)
            val days = mutableListOf<Long>()
            repeat(7) {
                date = schedule.nextDue
                days += date.toEpochDay() - TODAY.toEpochDay()
                schedule = Scheduler.done(schedule, date)
            }
            assertEquals(listOf(1L, 5L, 14L, 32L, 67L, 137L, 207L), days)
        }

        @Test
        fun outOfRangeStageIsRejected() {
            assertThrows(IllegalArgumentException::class.java) { Ladder.intervalFor(0) }
            assertThrows(IllegalArgumentException::class.java) { Ladder.intervalFor(7) }
        }
    }

    /** (b) Create and RESET. */
    class CreateAndReset {
        @Test
        fun createStartsAtStage1DueTomorrow() {
            assertEquals(Schedule(1, TODAY.plusDays(1)), Scheduler.create(TODAY))
        }

        @Test
        fun lapseDropsTwoStagesButNotBelowTheFirst() {
            val expected = mapOf(1 to 1, 2 to 1, 3 to 1, 4 to 2, 5 to 3, 6 to 4)
            expected.forEach { (from, to) ->
                assertEquals(
                    Schedule(to, Ladder.nextDue(to, TODAY)),
                    Scheduler.reset(Schedule(from, TODAY), TODAY)
                )
            }
        }

        @Test
        fun holdKeepsTheStageAndCountsFromToday() {
            assertEquals(
                Schedule(3, TODAY.plusDays(9)),
                Scheduler.hold(Schedule(3, TODAY.minusDays(4)), TODAY)
            )
        }
    }

    /** (c) Snooze. */
    class SnoozeRules {
        @Test
        fun snoozeMovesFromTodayAndKeepsStage() {
            for (rung in Ladder.MIN_RUNG..Ladder.MAX_RUNG) {
                val overdue = Schedule(rung, TODAY.minusDays(10))
                assertEquals(
                    Schedule(rung, TODAY.plusDays(1)),
                    Scheduler.snooze(overdue, Snooze.ONE_DAY, TODAY)
                )
                assertEquals(
                    Schedule(rung, TODAY.plusDays(3)),
                    Scheduler.snooze(overdue, Snooze.THREE_DAYS, TODAY)
                )
            }
        }
    }

    /** (d) Overdue cap of 5. */
    class Caps {
        private val overdue = (1..8).map { item("t$it", nextDue = TODAY.minusDays(9L - it)) }

        @Test
        fun collapsedShowsFiveMostOverdue() {
            val capped = Scheduler.cap(Scheduler.ledger(overdue.reversed(), TODAY), false)
            assertEquals(listOf("t1", "t2", "t3", "t4", "t5"), ids(capped.visible))
            assertEquals(listOf("t6", "t7", "t8"), ids(capped.hidden))
        }

        @Test
        fun expandedShowsAll() {
            val capped = Scheduler.cap(overdue, true)
            assertEquals(overdue, capped.visible)
            assertTrue(capped.hidden.isEmpty())
        }

        @Test
        fun fiveOrFewerHidesNothing() {
            assertTrue(Scheduler.cap(overdue.take(5), false).hidden.isEmpty())
            assertTrue(Scheduler.cap(emptyList<SchedItem>(), false).visible.isEmpty())
        }

        @Test
        fun sameDueDateOrdersByCreation() {
            val rows = listOf(item("late", createdAt = 2), item("early", createdAt = 1))
            assertEquals(listOf("early", "late"), ids(Scheduler.ledger(rows, TODAY)))
        }
    }

    /** (e) Planned includes hidden rows. */
    class Planned {
        @Test
        fun countsEveryDueRowBeyondTheCap() {
            val rows = (1..17).map { item("t$it") } + item("future", nextDue = TODAY.plusDays(1))

            val due = Scheduler.ledger(rows, TODAY)
            assertEquals(17, due.size)
            assertEquals(12, Scheduler.cap(due, false).hidden.size)
            assertEquals(17, Scheduler.planned(rows, TODAY))
        }
    }

    /** (f) Archive hides from due. */
    class Archive {
        @Test
        fun archivedRowsAreExcluded() {
            val rows = listOf(item("gone", archived = true), item("kept"))
            assertFalse(Scheduler.isSchedulable(rows.first()))
            assertTrue(Scheduler.isSchedulable(rows.last()))
            assertEquals(listOf("kept"), ids(Scheduler.ledger(rows, TODAY)))
            assertEquals(1, Scheduler.planned(rows, TODAY))
        }
    }

    /** (i) Day boundary via LocalDate. */
    class DayBoundary {
        private val addis: ZoneId = ZoneId.of("Africa/Addis_Ababa")
        private val beforeMidnight = Instant.parse("2026-01-09T20:59:59Z")
        private val midnight = Instant.parse("2026-01-09T21:00:00Z")

        @Test
        fun localDateFollowsZoneNotUtc() {
            assertEquals(TODAY.minusDays(1), Scheduler.localDate(beforeMidnight, addis))
            assertEquals(TODAY, Scheduler.localDate(midnight, addis))
            assertEquals(TODAY.minusDays(1), Scheduler.localDate(midnight, ZoneOffset.UTC))
        }

        @Test
        fun itemBecomesDueOnItsDateNotBefore() {
            val rows = listOf(item("t"))
            assertEquals(0, Scheduler.planned(rows, TODAY.minusDays(1)))
            assertEquals(1, Scheduler.planned(rows, TODAY))
            assertEquals(1, Scheduler.planned(rows, TODAY.plusDays(1)))
        }

        @Test
        fun intervalsCrossMonthAndLeapDay() {
            assertEquals(LocalDate.of(2028, 2, 29), Ladder.nextDue(1, LocalDate.of(2028, 2, 28)))
            assertEquals(LocalDate.of(2027, 2, 4), Ladder.nextDue(5, LocalDate.of(2026, 12, 31)))
        }
    }
}
