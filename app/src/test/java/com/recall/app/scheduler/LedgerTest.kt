package com.recall.app.scheduler

import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Test

class LedgerTest {

    private val today = LocalDate.of(2026, 12, 23)

    private fun item(id: String, dueOffset: Long, createdAt: Long = 0) =
        SchedItem(id, 1, today.plusDays(dueOffset), false, createdAt)

    @Test
    fun `ledger is oldest due first, then creation order`() {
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
}
