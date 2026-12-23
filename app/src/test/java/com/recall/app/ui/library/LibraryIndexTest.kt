package com.recall.app.ui.library

import com.recall.app.data.SystemEntity
import com.recall.app.data.TopicEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LibraryIndexTest {

    private val systems = listOf(
        SystemEntity("renal", "Renal", 2),
        SystemEntity("cardio", "Cardiology", 1)
    )

    private fun topic(
        title: String,
        systemId: String? = "cardio",
        draft: Boolean = false,
        archivedAt: Long? = null
    ) = TopicEntity(
        id = title, title = title, systemId = systemId, note = null, rung = 2,
        nextDue = if (draft) null else "2026-12-27",
        activatedOn = if (draft) null else "2026-12-23",
        archivedAt = archivedAt, createdAt = 0L
    )

    private val topics = listOf(
        topic("stemi"),
        topic("AKI", "renal", draft = true),
        topic("Afib"),
        topic("Sepsis", systemId = null),
        topic("Old murmur", archivedAt = 5L),
        topic("Older gout", systemId = null, draft = true, archivedAt = 1L)
    )

    private fun titles(groups: List<LibraryGroup>) =
        groups.map { it.name to it.rows.map(LibraryRow::title) }

    @Test
    fun allGroupsUnarchivedTopicsBySystemOrderWithUntaggedLast() {
        assertEquals(
            listOf(
                "Cardiology" to listOf("Afib", "stemi"),
                "Renal" to listOf("AKI"),
                "Untagged" to listOf("Sepsis")
            ),
            titles(LibraryIndex.groups(LibraryFilter.All, systems, topics))
        )
    }

    @Test
    fun draftsFilterShowsUnarchivedDraftsOnly() {
        assertEquals(
            listOf("Renal" to listOf("AKI")),
            titles(LibraryIndex.groups(LibraryFilter.Drafts, systems, topics))
        )
    }

    @Test
    fun systemFilterShowsThatSystemOnly() {
        assertEquals(
            listOf("Cardiology" to listOf("Afib", "stemi")),
            titles(LibraryIndex.groups(LibraryFilter.BySystem("cardio"), systems, topics))
        )
    }

    @Test
    fun searchCoversArchivedAndDraftsAndIgnoresCase() {
        assertEquals(
            listOf("Old murmur", "Older gout"),
            LibraryIndex.search(" OLD ", systems, topics).map { it.title }
        )
        assertTrue(LibraryIndex.search("  ", systems, topics).isEmpty())
    }

    @Test
    fun archivedIsNewestFirst() {
        assertEquals(
            listOf("Old murmur", "Older gout"),
            LibraryIndex.archived(systems, topics).map { it.title }
        )
    }

    @Test
    fun filterSurvivesItsKeyAndADeletedSystemFallsBackToAll() {
        listOf(LibraryFilter.All, LibraryFilter.Drafts, LibraryFilter.BySystem("x")).forEach {
            assertEquals(it, LibraryFilter.fromKey(it.key))
        }
        assertEquals(LibraryFilter.All, LibraryIndex.resolve(LibraryFilter.BySystem("x"), systems))
    }
}
