package com.recall.app.data

import com.recall.app.scheduler.Snooze
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RepositoryTest {

    private val db = FakeDatabase()
    private val repo = db.repository()

    private suspend fun draft(title: String, parentId: String? = null, systemId: String? = null) =
        repo.createTopic(TopicDraft(title, systemId, parentId)).id()

    /** A topic on R1 that is due today. */
    private suspend fun dueTopic(title: String = "Heart failure"): String {
        val id = repo.createTopic(TopicDraft(title, null), startDay0 = true).id()
        db.passDays(1)
        repo.openDay(db.today)
        return id
    }

    private fun ActionResult.token() = (this as ActionResult.Success).undo

    private data class State(
        val topics: List<TopicEntity>,
        val reviews: List<ReviewEntity>,
        val days: List<DailyStatEntity>,
        val stats: StatsData
    )

    private suspend fun state() = State(
        db.topics.values.toList(), db.reviews.values.toList(), db.days.values.toList(), db.stats()
    )

    // Draft → Started

    @Test
    fun draftIsOutsideStatsAndTodayUntilStarted() = runBlocking {
        val id = draft("Asthma")

        assertTrue(db.topics.getValue(id).isDraft)
        assertNull(db.topics.getValue(id).nextDue)
        val before = db.stats()
        assertEquals(0, before.newStarted)
        assertEquals(0, before.planned)
        assertEquals(listOf(0, 0, 0, 0, 0), before.stageCounts)
        assertTrue(repo.observeToday().first().topics.isEmpty())

        assertTrue(repo.startDay0(id))

        val topic = db.topics.getValue(id)
        assertEquals(db.today.toString(), topic.activatedOn)
        assertEquals(db.today.plusDays(1).toString(), topic.nextDue)
        assertEquals(1, topic.rung)
        val after = db.stats()
        assertEquals(1, after.newStarted)
        assertEquals(listOf(1, 0, 0, 0, 0), after.stageCounts)
        assertFalse("Day 0 happens once", repo.startDay0(id))
    }

    // Subtopics

    @Test
    fun subtopicIsADraftWithItsOwnScheduleInItsParentsSystem() = runBlocking {
        val cardio = repo.createSystem("Cardio").id()
        val parent = draft("Valves", systemId = cardio)
        val child = draft("Mitral stenosis", parentId = parent)

        assertEquals(parent, db.topics.getValue(child).parentId)
        assertEquals(cardio, db.topics.getValue(child).systemId)
        assertTrue(db.topics.getValue(child).isDraft)

        repo.startDay0(child)
        assertTrue("starting a subtopic leaves its parent alone", db.topics.getValue(parent).isDraft)
        assertEquals("Valves", repo.observeToday().first().parentTitles[parent])
        assertEquals(listOf(child), repo.observeDetail(parent).first()!!.subtopics.map { it.id })
        assertEquals(parent, repo.observeDetail(child).first()!!.parent?.id)
    }

    @Test
    fun subtopicsAreOneLevelAndFollowTheParentsSystem() = runBlocking {
        val renal = repo.createSystem("Renal").id()
        val parent = draft("AKI")
        val child = draft("Prerenal", parentId = parent)

        val grandchild = repo.createTopic(TopicDraft("Too deep", null, child))
        assertEquals(SaveResult.Invalid(InvalidReason.BAD_PARENT), grandchild)

        repo.updateTopic(parent, TopicDraft("AKI", renal))
        assertEquals(renal, db.topics.getValue(child).systemId)

        repo.updateTopic(child, TopicDraft("Prerenal AKI", systemId = null))
        assertEquals(renal, db.topics.getValue(child).systemId)
        assertEquals(parent, db.topics.getValue(child).parentId)
    }

    @Test
    fun deletingAParentKeepsItsSubtopics() = runBlocking {
        val parent = draft("Anaemia")
        val child = draft("Iron deficiency", parentId = parent)

        repo.deleteTopic(parent)

        assertNull(db.topics.getValue(child).parentId)
    }

    // Undo

    @Test
    fun undoPassRestoresScheduleHistoryAndStats() = runBlocking {
        val id = dueTopic()
        val before = state()

        val token = repo.markDone(id).token()
        assertEquals(2, db.topics.getValue(id).rung)
        assertEquals(1, db.reviews.size)

        assertEquals(UndoResult.RESTORED, repo.undo(token))
        assertEquals(before, state())
    }

    @Test
    fun undoLapseRestoresTheRung() = runBlocking {
        val id = dueTopic()
        repo.markDone(id)
        db.passDays(4)
        repo.openDay(db.today)
        val before = state()

        val token = repo.reset(id).token()
        assertEquals(1, db.topics.getValue(id).rung)

        assertEquals(UndoResult.RESTORED, repo.undo(token))
        assertEquals(before, state())
    }

    @Test
    fun undoSnoozeAndSecondUndo() = runBlocking {
        val id = dueTopic()
        val before = state()
        val token = repo.snooze(id, Snooze.THREE_DAYS).token()

        assertEquals(UndoResult.RESTORED, repo.undo(token))
        assertEquals(before, state())

        val passed = repo.markDone(id).token()
        repo.undo(passed)
        assertEquals(UndoResult.STALE, repo.undo(passed))
        assertEquals(before, state())
    }

    @Test
    fun undoAfterMidnightAlsoCorrectsTheClosedDay() = runBlocking {
        val id = dueTopic()
        val reviewedOn = db.today.toString()
        val token = repo.markDone(id).token()
        db.passDays(1)
        repo.openDay(db.today)
        assertEquals(1, db.days.getValue(reviewedOn).done)

        repo.undo(token)

        assertEquals(0, db.days.getValue(reviewedOn).done)
        assertEquals(1, db.days.getValue(reviewedOn).overdueEnd)
        assertEquals(1, db.days.getValue(db.today.toString()).overdueEnd)
        assertEquals(0, db.days.getValue(db.today.toString()).done)
    }

    // Quick Topic

    @Test
    fun quickTopicsAreDraftsInTypedOrderAndOutsideStats() = runBlocking {
        val result = repo.createQuickTopics(listOf("  Gout ", "", "Lupus\nVasculitis"))

        val ids = (result as QuickAddResult.Added).ids
        val saved = ids.map { db.topics.getValue(it) }
        assertEquals(listOf("Gout", "Lupus", "Vasculitis"), saved.map { it.title })
        assertEquals(saved.map { it.createdAt }.sorted(), saved.map { it.createdAt })
        assertTrue(saved.all { it.isDraft && it.nextDue == null && it.systemId == null })
        val stats = db.stats()
        assertEquals(0, stats.newStarted)
        assertEquals(0, stats.planned)
    }

    @Test
    fun quickTopicsAreAllOrNothing() = runBlocking {
        assertEquals(
            QuickAddResult.Invalid(InvalidReason.BLANK_TITLE),
            repo.createQuickTopics(listOf("  ", "\n"))
        )
        assertEquals(
            QuickAddResult.Invalid(InvalidReason.UNKNOWN_SYSTEM),
            repo.createQuickTopics(listOf("Gout"), systemId = "gone")
        )
        assertTrue(db.topics.isEmpty())
    }
}
