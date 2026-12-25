package com.recall.app.data

import com.recall.app.scheduler.Ladder
import com.recall.app.scheduler.ReviewAction
import com.recall.app.scheduler.Scheduler
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import java.time.temporal.TemporalAdjusters
import kotlin.math.roundToInt

/** Pure query helpers for the Stats screen. No database access. */
object StatsCalculator {
    private const val HEATMAP_DAYS = 84
    private const val FORECAST_DAYS = 7
    private const val TREND_WEEKS = 8
    private const val COVERAGE_DAYS = 30
    private const val NO_SYSTEM = "Untagged"

    private class Review(val row: ReviewEntity, val date: LocalDate)

    fun compute(
        range: StatsRange,
        today: LocalDate,
        zone: ZoneId,
        systems: List<SystemEntity>,
        topics: List<TopicEntity>,
        reviews: List<ReviewEntity>,
        dailyStats: List<DailyStatEntity>
    ): StatsData {
        val monday = today.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
        val start = when (range) {
            StatsRange.TODAY -> today
            StatsRange.WEEK -> monday
            StatsRange.MONTH -> today.withDayOfMonth(1)
        }
        val dated = reviews.map {
            Review(it, Scheduler.localDate(Instant.ofEpochMilli(it.doneAt), zone))
        }
        val done = dated.filter { it.row.action == ReviewAction.DONE }
        val doneInRange = done.filter { it.date in start..today }
        val doneByDate = done.groupingBy { it.date }.eachCount()

        // Unscheduled topics and containers are in no current figure and no denominator.
        // Their past reviews, if any, still count as work that was done.
        val containers = topics.mapNotNullTo(HashSet()) { it.parentId }
        val scheduled = topics.filter { !it.isDraft && it.id !in containers }
        val active = scheduled.mapNotNull { it.toSchedItem() }.filter(Scheduler::isSchedulable)
        val due = active.filter { !it.nextDue.isAfter(today) }

        // Daily snapshots: an item carried over counts once for each day it was planned.
        val days = dailyStats.filter { LocalDate.parse(it.date) in start..today }

        val late = doneInRange.mapNotNull {
            ChronoUnit.DAYS.between(LocalDate.parse(it.row.dueDate), it.date).takeIf { d -> d > 0 }
        }

        val systemNames = systems.associate { it.id to it.name }
        val systemByTopic = topics.associate { it.id to it.systemId }
        val doneBySystem = doneInRange.groupingBy { systemByTopic[it.row.topicId] }.eachCount()
        val dueBySystem = due.groupingBy { systemByTopic[it.id] }.eachCount()
        val perSystem = (systems.sortedBy { it.sortOrder }.map { it.id } + null).mapNotNull { id ->
            val finished = doneBySystem[id] ?: 0
            val total = finished + (dueBySystem[id] ?: 0)
            if (total == 0) null
            else SystemCompletion(systemNames[id] ?: NO_SYSTEM, finished, total)
        }

        val coverageStart = today.minusDays(COVERAGE_DAYS - 1L)
        val covered = done.filter { it.date in coverageStart..today }
            .mapTo(HashSet()) { it.row.topicId }

        return StatsData(
            planned = days.sumOf { it.planned },
            done = days.sumOf { it.done },
            onTimePercent = percent(doneInRange.size - late.size, doneInRange.size),
            avgLatenessDays = if (late.isEmpty()) null else late.average(),
            overdueNow = due.count { it.nextDue < today },
            newStarted = scheduled.count { topic ->
                topic.activatedOn?.let { LocalDate.parse(it) in start..today } == true
            },
            stageCounts = (Ladder.MIN_RUNG..Ladder.MAX_RUNG).map { rung ->
                active.count { it.rung == rung }
            },
            perSystem = perSystem,
            heatmap = (HEATMAP_DAYS - 1 downTo 0).map { back ->
                val date = today.minusDays(back.toLong())
                DayValue(date, doneByDate[date] ?: 0)
            },
            forecast = (0 until FORECAST_DAYS).map { offset ->
                val date = today.plusDays(offset.toLong())
                // Today's bar carries the overdue items. Later reviews are not simulated.
                val rows = if (offset == 0) due else active.filter { it.nextDue == date }
                ForecastDay(date, rows.size)
            },
            coverage30dPercent = percent(active.count { it.id in covered }, active.size),
            trend = (TREND_WEEKS - 1 downTo 0).map { back ->
                val weekStart = monday.minusWeeks(back.toLong())
                val weekEnd = weekStart.plusDays(6)
                WeekValue(weekStart, done.count { it.date in weekStart..weekEnd })
            },
            resetRatePercent = (Ladder.MIN_RUNG..Ladder.MAX_RUNG).map { rung ->
                val fromStage = reviews.filter { it.fromRung == rung }
                percent(fromStage.count { it.action == ReviewAction.RESET }, fromStage.size)
            }
        )
    }

    /** Null when there is nothing to divide by. */
    fun percent(part: Int, whole: Int): Int? =
        if (whole == 0) null else (part * 100.0 / whole).roundToInt()
}
