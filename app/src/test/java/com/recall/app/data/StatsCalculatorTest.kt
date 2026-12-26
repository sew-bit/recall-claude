package com.recall.app.data

import com.recall.app.scheduler.ReviewAction
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

private val TODAY: LocalDate = LocalDate.of(2026, 3, 18) // a Wednesday
private val MONDAY: LocalDate = TODAY.minusDays(2)
private val UTC: ZoneId = ZoneOffset.UTC

private fun topic(
    id: String,
    rung: Int = 1,
    nextDue: LocalDate = TODAY.plusDays(30),
    systemId: String? = "cardio",
    archived: Boolean = false,
    activatedOn: LocalDate = TODAY.minusDays(100)
) = TopicEntity(
    id = id, title = id, systemId = systemId, note = null,
    rung = rung, nextDue = nextDue.toString(), activatedOn = activatedOn.toString(),
    archivedAt = if (archived) 1L else null, createdAt = 0L
)

private fun draft(id: String, systemId: String? = "cardio") = TopicEntity(
    id = id, title = id, systemId = systemId, note = null, rung = 1,
    nextDue = null, activatedOn = null, archivedAt = null, createdAt = 0L
)

private var reviewIds = 0

private fun review(
    topicId: String,
    on: LocalDate,
    action: ReviewAction = ReviewAction.DONE,
    fromRung: Int = 1,
    due: LocalDate = on,
    at: LocalDateTime = on.atTime(12, 0)
) = ReviewEntity(
    id = "r${reviewIds++}", topicId = topicId, action = action, fromRung = fromRung,
    dueDate = due.toString(), doneAt = at.toInstant(ZoneOffset.UTC).toEpochMilli()
)

private fun day(date: LocalDate, planned: Int, done: Int = 0) =
    DailyStatEntity(date.toString(), planned, done, overdueEnd = 0, newStarted = 0)

private fun stats(
    range: StatsRange = StatsRange.WEEK,
    topics: List<TopicEntity> = emptyList(),
    reviews: List<ReviewEntity> = emptyList(),
    days: List<DailyStatEntity> = emptyList(),
    systems: List<SystemEntity> = listOf(SystemEntity("cardio", "Cardiology", 1)),
    zone: ZoneId = UTC
) = StatsCalculator.compute(range, TODAY, zone, systems, topics, reviews, days)

class StatsCalculatorTest {

    @Test
    fun emptyDataGivesZeroesAndNoPercentages() {
        val data = stats()
        assertEquals(0, data.planned)
        assertEquals(0, data.done)
        assertNull(data.onTimePercent)
        assertNull(data.avgLatenessDays)
        assertEquals(0, data.overdueNow)
        assertEquals(0, data.newStarted)
        assertEquals(List(6) { 0 }, data.stageCounts)
        assertEquals(emptyList<SystemCompletion>(), data.perSystem)
        assertNull(data.coverage30dPercent)
        assertEquals(List(6) { null }, data.resetRatePercent)
        assertEquals(84, data.heatmap.size)
        assertEquals(TODAY.minusDays(83), data.heatmap.first().date)
        assertEquals(TODAY, data.heatmap.last().date)
        assertEquals(7, data.forecast.size)
        assertEquals(8, data.trend.size)
        assertEquals(MONDAY, data.trend.last().weekStart)
    }

    @Test
    fun plannedCountsEachOwedReviewOnce() {
        val reviews = listOf(
            review("a", LocalDate.of(2026, 2, 28)),               // last month
            review("a", LocalDate.of(2026, 3, 1)),
            review("a", MONDAY.minusDays(1)),                     // previous Sunday
            review("a", MONDAY, action = ReviewAction.HOLD),
            review("a", TODAY),
            review("b", TODAY, action = ReviewAction.RESET),
            review("a", TODAY.plusDays(1))                        // never counted
        )
        // Overdue for a week, so it sits in seven daily rows but is one review owed.
        val topics = listOf(topic("a"), topic("b"), topic("c", nextDue = TODAY.minusDays(7)))
        val days = (0L..7L).map { day(TODAY.minusDays(it), planned = 1) }
        val today = stats(StatsRange.TODAY, topics, reviews, days = days)
        val week = stats(StatsRange.WEEK, topics, reviews, days = days)
        val month = stats(StatsRange.MONTH, topics, reviews, days = days)
        assertEquals(3 to 1, today.planned to today.done)
        assertEquals(4 to 2, week.planned to week.done)
        assertEquals(6 to 4, month.planned to month.done)
    }

    @Test
    fun reviewDatesFollowTheLocalZone() {
        // 22:30 UTC on the 17th is already the 18th in Nairobi.
        val late = listOf(review("a", TODAY.minusDays(1), at = TODAY.minusDays(1).atTime(22, 30)))
        val topics = listOf(topic("a"))
        val utc = stats(StatsRange.TODAY, topics, late)
        val nairobi = stats(StatsRange.TODAY, topics, late, zone = ZoneId.of("Africa/Nairobi"))
        assertEquals(0, utc.heatmap.last().done)
        assertEquals(1, nairobi.heatmap.last().done)
    }

    @Test
    fun onTimeAndLatenessUseDoneRowsInRangeOnly() {
        val reviews = listOf(
            review("a", TODAY, due = TODAY),
            review("b", TODAY, due = TODAY.minusDays(2)),
            review("c", MONDAY, due = MONDAY.minusDays(4)),
            review("d", TODAY, ReviewAction.RESET, due = TODAY.minusDays(9)),
            review("e", MONDAY.minusDays(1), due = MONDAY.minusDays(9)) // before this week
        )
        val data = stats(reviews = reviews)
        assertEquals(33, data.onTimePercent)
        assertEquals(3.0, data.avgLatenessDays!!, 0.0001)
    }

    @Test
    fun newStartedCountsActivationDatesInRange() {
        val topics = listOf(
            topic("monday", activatedOn = MONDAY),
            topic("today", activatedOn = TODAY),
            topic("lastWeek", activatedOn = MONDAY.minusDays(1)),
            topic("archivedToday", activatedOn = TODAY, archived = true),
            draft("unstarted")
        )
        assertEquals(3, stats(StatsRange.WEEK, topics).newStarted)
        assertEquals(2, stats(StatsRange.TODAY, topics).newStarted)
    }

    @Test
    fun draftsAreInNoFigureOrDenominator() {
        val data = stats(
            topics = listOf(topic("live", nextDue = TODAY), draft("d1"), draft("d2", null)),
            reviews = listOf(review("live", TODAY))
        )
        assertEquals(listOf(1, 0, 0, 0, 0, 0), data.stageCounts)
        assertEquals(0, data.overdueNow)
        assertEquals(1, data.forecast.sumOf { it.total })
        assertEquals(100, data.coverage30dPercent)
        assertEquals(listOf(SystemCompletion("Cardiology", 1, 2)), data.perSystem)
    }

    @Test
    fun archivedTopicsAreLeftOut() {
        val overdue = TODAY.minusDays(1)
        val topics = listOf(
            topic("late", rung = 3, nextDue = overdue),
            topic("now", rung = 5, nextDue = TODAY, systemId = null),
            topic("gone", rung = 1, nextDue = overdue, archived = true)
        )
        val data = stats(topics = topics)
        assertEquals(listOf(0, 0, 1, 0, 1, 0), data.stageCounts)
        assertEquals(1, data.overdueNow)
        assertEquals(2, data.forecast.first().total)
    }

    @Test
    fun perSystemCountsDoneInRangePlusStillDue() {
        val topics = listOf(
            topic("passed"),
            topic("waiting", nextDue = TODAY),
            topic("loose", nextDue = TODAY, systemId = null)
        )
        val data = stats(topics = topics, reviews = listOf(review("passed", TODAY)))
        assertEquals(
            listOf(SystemCompletion("Cardiology", 1, 2), SystemCompletion("Untagged", 0, 1)),
            data.perSystem
        )
    }

    @Test
    fun coverageWindowIsThirtyDaysIncludingToday() {
        val topics = listOf(topic("inside"), topic("outside"))
        val reviews = listOf(
            review("inside", TODAY.minusDays(29)),
            review("outside", TODAY.minusDays(30))
        )
        assertEquals(50, stats(topics = topics, reviews = reviews).coverage30dPercent)
    }

    @Test
    fun resetRateIsPerRungOverAllTime() {
        val longAgo = TODAY.minusDays(200)
        val reviews = listOf(
            review("a", longAgo, ReviewAction.RESET, fromRung = 2),
            review("a", longAgo, fromRung = 2),
            review("b", TODAY, fromRung = 2),
            review("c", TODAY, fromRung = 2),
            review("d", TODAY, fromRung = 4)
        )
        assertEquals(
            listOf(null, 25, null, 0, null, null),
            stats(reviews = reviews).resetRatePercent
        )
    }

    @Test
    fun percentRoundsAndRefusesToDivideByZero() {
        assertEquals(67, StatsCalculator.percent(2, 3))
        assertNull(StatsCalculator.percent(0, 0))
    }
}
