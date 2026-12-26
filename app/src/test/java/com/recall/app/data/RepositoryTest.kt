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
        assertEquals(listOf(0, 0, 0, 0, 0, 0), before.stageCounts)
        assertTrue(repo.observeToday().first().topics.isEmpty())

        assertTrue(repo.startDay0(id))

        val topic = db.topics.getValue(id)
        assertEquals(db.today.toString(), topic.activatedOn)
        assertEquals(db.today.plusDays(1).toString(), topic.nextDue)
        assertEquals(1, topic.rung)
        val after = db.stats()
        assertEquals(1, after.newStarted)
        assertEquals(listOf(1, 0, 0, 0, 0, 0), after.stageCounts)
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
        assertTrue(saved.all { it.isQuick })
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

    // Parents have no date

    @Test
    fun splittingMovesTheStageAndDateToTheParts() = runBlocking {
        val parent = dueTopic("Valves")
        val before = db.topics.getValue(parent)

        val first = draft("Mitral stenosis", parentId = parent)
        val second = draft("Aortic stenosis", parentId = parent)

        for (part in listOf(first, second)) {
            val child = db.topics.getValue(part)
            assertEquals(before.rung, child.rung)
            assertEquals(before.nextDue, child.nextDue)
            assertEquals(before.activatedOn, child.activatedOn)
        }
        assertEquals(setOf(first, second), repo.observeToday().first().topics.map { it.id }.toSet())
        assertEquals(2, db.days.getValue(db.today.toString()).planned)
        assertEquals(listOf(2, 0, 0, 0, 0, 0), db.stats().stageCounts)
        assertFalse("a split topic cannot be started", repo.startDay0(parent))
        assertFalse(repo.startReading(parent))
        assertEquals(ActionResult.NotEligible, repo.markDone(parent))
    }

    @Test
    fun aPartAddedOnALaterDayStartsFresh() = runBlocking {
        val parent = dueTopic("Valves")
        draft("Mitral stenosis", parentId = parent)
        db.passDays(1)
        val later = draft("Tricuspid", parentId = parent)

        assertNull(db.topics.getValue(later).activatedOn)
        assertNull(db.topics.getValue(later).startedOn)
    }

    @Test
    fun splittingAStartedTopicKeepsItsPartsStarted() = runBlocking {
        val parent = draft("Valves")
        assertTrue(repo.startReading(parent))
        val child = draft("Mitral stenosis", parentId = parent)

        assertEquals(db.today.toString(), db.topics.getValue(child).startedOn)
        assertEquals(listOf(child), repo.observeStarted().first().map { it.id })
    }

    @Test
    fun deletingEveryPartBringsTheTopicBackWithItsSchedule() = runBlocking {
        val parent = dueTopic("Valves")
        repo.markDone(parent)
        val before = db.topics.getValue(parent)
        val child = draft("Mitral stenosis", parentId = parent)
        assertEquals("history is kept", 1, db.reviews.size)

        repo.deleteTopic(child)

        assertEquals(before, db.topics.getValue(parent))
        assertEquals(listOf(parent), repo.observeToday().first().topics.map { it.id })
    }

    @Test
    fun undoIsRefusedOnceTheTopicHasSubtopics() = runBlocking {
        val parent = dueTopic("Valves")
        val token = repo.markDone(parent).token()
        draft("Mitral stenosis", parentId = parent)

        assertEquals(UndoResult.STALE, repo.undo(token))
        assertEquals(UndoResult.STALE, repo.undoLastReading(parent))
        assertEquals(1, db.reviews.size)
    }

    // Started

    @Test
    fun masterListImportsWaitAndQuickAddsAreStarted() = runBlocking {
        repo.importMasterList(null, "Asthma")
        repo.createQuickTopics(listOf("ECG leads"))

        assertEquals(listOf("ECG leads"), repo.observeStarted().first().map { it.title })
        assertEquals(2, repo.observeLibrary().first().topics.size)
    }

    @Test
    fun startedTopicsCanBePostponedReturnedAndFinished() = runBlocking {
        val id = draft("Asthma")
        assertTrue(repo.startReading(id))
        assertTrue(db.topics.getValue(id).isStarted)

        repo.postponeReading(id)
        assertEquals(db.today.plusDays(1), repo.observeStarted().first().single().postponedUntil)

        repo.stopReading(id)
        assertTrue(repo.observeStarted().first().isEmpty())

        repo.startReading(id)
        assertTrue(repo.startDay0(id))
        assertFalse(db.topics.getValue(id).isStarted)
        assertTrue(repo.observeStarted().first().isEmpty())
    }

    // Hold, lapse and snooze

    @Test
    fun holdKeepsTheStageCountsAsDoneAndCanBeUndone() = runBlocking {
        val id = dueTopic()
        val before = db.topics.getValue(id)

        val token = repo.hold(id).token()

        assertEquals(1, db.topics.getValue(id).rung)
        assertEquals(db.today.plusDays(1).toString(), db.topics.getValue(id).nextDue)
        assertEquals(1, db.days.getValue(db.today.toString()).done)
        assertEquals(UndoResult.RESTORED, repo.undo(token))
        assertEquals(before, db.topics.getValue(id))
        assertTrue(db.reviews.isEmpty())
    }

    @Test
    fun aSnoozeDoesNotHideHowLateTheReviewWas() = runBlocking {
        val id = dueTopic()
        val firstDue = db.topics.getValue(id).nextDue!!

        repo.snooze(id, Snooze.THREE_DAYS)
        db.passDays(3)
        repo.openDay(db.today)
        repo.snooze(id, Snooze.ONE_DAY)
        assertEquals(firstDue, db.topics.getValue(id).dueAnchor)
        db.passDays(1)
        repo.openDay(db.today)
        val snoozed = db.topics.getValue(id)
        val token = repo.markDone(id).token()

        assertEquals(firstDue, db.reviews.values.single().dueDate)
        assertNull(db.topics.getValue(id).dueAnchor)
        assertEquals(4.0, db.stats().avgLatenessDays!!, 0.0)

        repo.undo(token)
        assertEquals(snoozed, db.topics.getValue(id))
    }

    @Test
    fun undoingASnoozeRemovesItsAnchor() = runBlocking {
        val id = dueTopic()
        val before = db.topics.getValue(id)

        repo.undo(repo.snooze(id, Snooze.ONE_DAY).token())

        assertEquals(before, db.topics.getValue(id))
    }

    // The three kinds

    @Test
    fun quickReadingsStandAloneAndUseTheSameLadder() = runBlocking {
        val quick = (repo.createQuickTopics(listOf("ECG leads")) as QuickAddResult.Added).ids.single()

        assertEquals(
            SaveResult.Invalid(InvalidReason.BAD_PARENT),
            repo.createTopic(TopicDraft("Child", null, quick))
        )
        repo.startDay0(quick)
        db.passDays(1)
        repo.openDay(db.today)
        repo.markDone(quick)
        assertEquals(2, db.topics.getValue(quick).rung)
        assertTrue(db.topics.getValue(quick).isQuick)
    }

    @Test
    fun aParentCannotBeTurnedIntoAQuickReading() = runBlocking {
        val parent = draft("Valves")
        val child = draft("Aortic", parentId = parent)

        repo.updateTopic(parent, TopicDraft("Valves", null, isQuick = true))
        repo.updateTopic(child, TopicDraft("Aortic", null, isQuick = true))

        assertFalse(db.topics.getValue(parent).isQuick)
        assertFalse(db.topics.getValue(child).isQuick)
    }

    // The lasting Undo

    @Test
    fun lastReadingCanBeUndoneLaterWithoutTheSnackbar() = runBlocking {
        val id = dueTopic()
        val before = state()
        repo.markDone(id)
        assertEquals(ReadingAction.PASS, db.repository().observeLastReading().first()?.action)

        assertEquals(UndoResult.RESTORED, db.repository().undoLastReading(id))

        assertEquals(before, state())
        assertNull(repo.observeLastReading(id).first())
        assertEquals(UndoResult.STALE, repo.undoLastReading(id))
    }

    @Test
    fun lastLapseAndSnoozeRestoreExactly() = runBlocking {
        val id = dueTopic()
        val start = state()
        repo.reset(id)
        repo.undoLastReading(id)
        assertEquals(start, state())

        repo.snooze(id, Snooze.ONE_DAY)
        assertEquals(ReadingAction.SNOOZE, repo.observeLastReading(id).first()?.action)
        repo.undoLastReading(id)
        assertEquals(start, state())
        assertTrue(db.undo.isEmpty())
    }

    @Test
    fun undoDaysLaterCorrectsEveryDaySince() = runBlocking {
        val id = dueTopic()
        val due = db.topics.getValue(id).nextDue
        val first = db.today.toString()
        repo.markDone(id)
        db.passDays(1)
        repo.openDay(db.today)
        val second = db.today.toString()
        db.passDays(1)
        repo.openDay(db.today)

        repo.undoLastReading(id)

        assertEquals(due, db.topics.getValue(id).nextDue)
        assertEquals(0, db.days.getValue(first).done)
        assertEquals(1, db.days.getValue(first).overdueEnd)
        assertEquals(1, db.days.getValue(second).planned)
        assertEquals(1, db.days.getValue(second).overdueEnd)
        assertEquals(1, db.days.getValue(db.today.toString()).overdueEnd)
    }

    // Master list

    @Test
    fun masterListAddsUnscheduledTopicsAndSkipsDuplicatesPerSystem() = runBlocking {
        val cardio = repo.createSystem("Cardio").id()
        val renal = repo.createSystem("Renal").id()
        draft("Asthma", systemId = cardio)

        val result = repo.importMasterList(cardio, "asthma\n\n  AF  \nAF\nPericarditis")

        assertEquals(MasterImportResult.Imported(added = 2, skipped = 2), result)
        val added = db.topics.values.filter { it.systemId == cardio }.sortedBy { it.createdAt }
        assertEquals(listOf("Asthma", "AF", "Pericarditis"), added.map { it.title })
        assertTrue(added.all { it.isDraft && !it.isQuick })
        assertEquals(
            "the same title is fine in another system",
            MasterImportResult.Imported(added = 1, skipped = 0),
            repo.importMasterList(renal, "AF")
        )
        assertEquals(0, db.stats().newStarted)
    }

    @Test
    fun aParentsPastReviewsStillCountUnderItsSystem() = runBlocking {
        val cardio = repo.createSystem("Cardio").id()
        val parent = repo.createTopic(TopicDraft("Valves", cardio), startDay0 = true).id()
        db.passDays(1)
        repo.openDay(db.today)
        repo.markDone(parent)

        draft("Aortic", parentId = parent)

        val stats = db.stats()
        assertEquals(listOf("Cardio"), stats.perSystem.map { it.systemName })
        assertEquals(1, stats.perSystem.single().done)
        assertEquals(listOf(0, 1, 0, 0, 0, 0), stats.stageCounts)
    }
}
