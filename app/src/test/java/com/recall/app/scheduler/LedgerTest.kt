package com.recall.app.scheduler

import java.time.LocalDate
import java.time.LocalDateTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class LedgerTest {

    private val today = LocalDate.of(2026, 12, 23)

    private fun item(id: String, dueOffset: Long, createdAt: Long = 0, rung: Int = 1) =
        SchedItem(id, rung, today.plusDays(dueOffset), false, createdAt)

    @Test
    fun `at one stage the ledger is oldest due first, then creation order`() {
        val items = listOf(
            item("today", 0),
            item("oldest", -3),
            item("lateB", -1, createdAt = 2),
            item("lateA", -1, createdAt = 1),
            item("future", 1)
        )
        assertEquals(
            listOf("oldest", "lateA", "lateB", "today"),
            Scheduler.ledger(items, today).map { it.id }
        )
    }

    @Test
    fun `days late are weighed against the stage interval`() {
        // 3 of 1 day, 10 of 35 days, 4 of 4 days.
        val items = listOf(item("r5", -10, rung = 5), item("r2", -4, rung = 2), item("r1", -3))
        assertEquals(listOf("r1", "r2", "r5"), Scheduler.ledger(items, today).map { it.id })
    }

    @Test
    fun `a snoozed item is still as late as when it first fell due`() {
        val snoozed = SchedItem("snoozed", 1, today, false, 0, lateSince = today.minusDays(5))
        val items = listOf(item("two", -2), snoozed)
        assertEquals(listOf("snoozed", "two"), Scheduler.ledger(items, today).map { it.id })
    }

    @Test
    fun `the started line moves every three hours and wraps around`() {
        val rows = listOf("a", "b", "c")
        val start = LocalDateTime.of(2026, 12, 23, 0, 0)
        val seen = (0L until 8).map { StartedRotation.pick(rows, start.plusHours(it * 3))!! }
        assertEquals(seen.take(3).toSet(), rows.toSet())
        assertEquals(seen.drop(3).take(3), seen.take(3))
        assertEquals(
            StartedRotation.pick(rows, start),
            StartedRotation.pick(rows, start.plusHours(2).plusMinutes(59))
        )
        assertNull(StartedRotation.pick(emptyList<String>(), start))
    }

    @Test
    fun `the next rotation is at the next multiple of three hours`() {
        val hour = 3_600_000L
        assertEquals(3 * hour, StartedRotation.millisToNextSlot(LocalDateTime.of(2026, 1, 1, 0, 0)))
        assertEquals(hour, StartedRotation.millisToNextSlot(LocalDateTime.of(2026, 1, 1, 23, 0)))
    }
}
