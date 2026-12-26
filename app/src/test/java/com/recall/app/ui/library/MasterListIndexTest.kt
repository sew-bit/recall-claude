package com.recall.app.ui.library

import com.recall.app.data.StartedTopic
import com.recall.app.data.TopicEntity
import com.recall.app.ui.started.startedLine
import java.time.LocalDate
import java.time.LocalDateTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class MasterListIndexTest {

    private val today = LocalDate.of(2026, 12, 26)

    private fun topic(id: String, createdAt: Long, parentId: String? = null) = TopicEntity(
        id = id, title = id, systemId = null, note = null, rung = 1,
        nextDue = null, activatedOn = null, archivedAt = null,
        createdAt = createdAt, parentId = parentId
    )

    @Test
    fun masterListHoldsEveryTopicInTheOrderItWasAdded() {
        val topics = listOf(
            topic("Zeta", 1),
            topic("Alpha", 2).copy(isQuick = true, startedOn = "2026-12-20"),
            topic("Gone", 3).copy(archivedAt = 5),
            topic("Part", 4, parentId = "Zeta")
        )
        val rows = LibraryIndex.master(emptyList(), topics).single().rows

        assertEquals(listOf("Zeta", "Part", "Alpha", "Gone"), rows.map { it.id })
        assertEquals(listOf(false, false, true, false), rows.map { it.started })
    }

    @Test
    fun startedAndNotStartedFiltersDoNotOverlap() {
        val topics = listOf(topic("new", 1), topic("reading", 2).copy(startedOn = "2026-12-20"))
        fun ids(filter: LibraryFilter) =
            LibraryIndex.groups(filter, emptyList(), topics).flatMap { it.rows }.map { it.id }

        assertEquals(listOf("reading"), ids(LibraryFilter.Started))
        assertEquals(listOf("new"), ids(LibraryFilter.Drafts))
        assertEquals(LibraryFilter.Started, LibraryFilter.fromKey(LibraryFilter.Started.key))
    }

    @Test
    fun dueTextCountsFromTheFirstDueDate() {
        val scheduled = topic("t", 1).copy(activatedOn = "2026-12-01", nextDue = "2026-12-26")
        fun text(t: TopicEntity) =
            LibraryIndex.dueText(LibraryIndex.master(emptyList(), listOf(t)).single().rows.single(), today)

        assertEquals("Due now", text(scheduled))
        assertEquals("Overdue 4d", text(scheduled.copy(dueAnchor = "2026-12-22")))
        assertEquals("In 3d", text(scheduled.copy(nextDue = "2026-12-29")))
        assertNull(text(topic("n", 1)))
    }

    @Test
    fun startedLineSkipsPostponedTopicsUntilTheirDay() {
        fun started(id: String, postponedUntil: LocalDate? = null) =
            StartedTopic(id, id, null, today.minusDays(3), postponedUntil)
        val morning = LocalDateTime.of(2026, 12, 26, 9, 0)

        val one = startedLine(listOf(started("a", today.plusDays(1)), started("b")), morning)
        assertEquals("b", one.current?.id)
        assertEquals(2, one.total)
        assertEquals(3L, one.daysOpen)

        val none = startedLine(listOf(started("a", today.plusDays(1))), morning)
        assertNull(none.current)
        assertEquals(1, none.total)

        val next = startedLine(listOf(started("a", today.plusDays(1))), morning.plusDays(1))
        assertEquals("a", next.current?.id)
    }
}
