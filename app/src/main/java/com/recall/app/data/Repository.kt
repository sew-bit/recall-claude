package com.recall.app.data

import androidx.room.withTransaction
import com.recall.app.scheduler.Ladder
import com.recall.app.scheduler.ReviewAction
import com.recall.app.scheduler.Schedule
import com.recall.app.scheduler.Scheduler
import com.recall.app.scheduler.Snooze
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOn

/** [parentId] is only read when the topic is created; it cannot be changed afterwards. */
data class TopicDraft(
    val title: String,
    val systemId: String?,
    val parentId: String? = null,
    val isQuick: Boolean = false
)

sealed interface SaveResult {
    data class Saved(val id: String) : SaveResult
    data class Invalid(val reason: InvalidReason) : SaveResult
}

enum class InvalidReason { BLANK_TITLE, BLANK_NAME, DUPLICATE_NAME, UNKNOWN_SYSTEM, BAD_PARENT }

sealed interface MasterImportResult {
    data class Imported(val added: Int, val skipped: Int) : MasterImportResult
    data class Invalid(val reason: InvalidReason) : MasterImportResult
}

/** The newest reading action that can still be taken back. */
data class LastReading(
    val topicId: String,
    val title: String,
    val action: ReadingAction,
    val actedAt: Long
)

sealed interface QuickAddResult {
    data class Added(val ids: List<String>) : QuickAddResult
    data class Invalid(val reason: InvalidReason) : QuickAddResult
}

sealed interface DeleteResult {
    data object Deleted : DeleteResult
    data class Blocked(val activeRefs: Int, val archivedRefs: Int) : DeleteResult
    data object NotFound : DeleteResult
}

sealed interface UndoToken {
    val topicId: String

    data class Done(
        override val topicId: String,
        val reviewId: String,
        val before: Schedule,
        val after: Schedule
    ) : UndoToken

    data class Reset(
        override val topicId: String,
        val reviewId: String,
        val before: Schedule,
        val after: Schedule
    ) : UndoToken

    data class Held(
        override val topicId: String,
        val reviewId: String,
        val before: Schedule,
        val after: Schedule
    ) : UndoToken

    data class Snoozed(
        override val topicId: String,
        val before: Schedule,
        val after: Schedule
    ) : UndoToken

    data class Archived(override val topicId: String, val archivedAt: Long) : UndoToken
}

sealed interface ActionResult {
    data class Success(val undo: UndoToken) : ActionResult
    data object NotEligible : ActionResult
    data object NotFound : ActionResult
}

enum class UndoResult { RESTORED, STALE }

/** [topics] holds activated topics only; Drafts are reported as a yes/no. */
data class TodaySnapshot(
    val systems: List<SystemEntity>,
    val topics: List<TopicEntity>,
    val reviews: List<ReviewEntity>,
    val hasDrafts: Boolean,
    /** Parent id to title, for the subtopics among [topics]. */
    val parentTitles: Map<String, String> = emptyMap()
)

data class LibrarySnapshot(
    val systems: List<SystemEntity>,
    val topics: List<TopicEntity>
)

/** [reviews] is newest first. */
data class TopicDetail(
    val topic: TopicEntity,
    val systemName: String?,
    val reviews: List<ReviewEntity>,
    /** Set when [topic] is a subtopic. */
    val parent: TopicEntity? = null,
    /** Oldest first. Empty when [topic] is itself a subtopic. */
    val subtopics: List<TopicEntity> = emptyList()
)

/** A topic being read, for the bottom line. */
data class StartedTopic(
    val id: String,
    val title: String,
    val systemName: String?,
    val startedOn: LocalDate,
    val postponedUntil: LocalDate?,
    val parentTitle: String? = null
)

data class DigestCounts(val dueToday: Int, val overdue: Int)

data class ExportSnapshot(
    val systems: List<SystemEntity>,
    val topics: List<TopicEntity>,
    val reviews: List<ReviewEntity>,
    val dailyStats: List<DailyStatEntity>,
    val settings: List<SettingEntity>
)

enum class StatsRange { TODAY, WEEK, MONTH }

data class DayValue(val date: LocalDate, val done: Int)

data class WeekValue(val weekStart: LocalDate, val done: Int)

data class SystemCompletion(val systemName: String, val done: Int, val planned: Int)

data class ForecastDay(val date: LocalDate, val total: Int)

data class StatsData(
    val planned: Int,
    val done: Int,
    val onTimePercent: Int?,
    val avgLatenessDays: Double?,
    val overdueNow: Int,
    val newStarted: Int,
    val stageCounts: List<Int>,
    val perSystem: List<SystemCompletion>,
    val heatmap: List<DayValue>,
    val forecast: List<ForecastDay>,
    val coverage30dPercent: Int?,
    val trend: List<WeekValue>,
    val resetRatePercent: List<Int?>
)

/** Runs a block atomically: a Room transaction in the app, a stand-in in unit tests. */
internal interface Transactor {
    suspend fun <R> run(block: suspend () -> R): R
}

/** Sole database writer (apart from the creation-time seed in AppDatabase). */
class Repository internal constructor(
    private val systems: SystemDao,
    private val topics: TopicDao,
    private val reviews: ReviewDao,
    private val dailyStats: DailyStatDao,
    private val readingUndo: ReadingUndoDao,
    private val transactor: Transactor,
    private val clock: () -> Clock
) {
    constructor(db: AppDatabase, clock: () -> Clock = { Clock.systemDefaultZone() }) : this(
        db.systemDao(),
        db.topicDao(),
        db.reviewDao(),
        db.dailyStatDao(),
        db.readingUndoDao(),
        object : Transactor {
            override suspend fun <R> run(block: suspend () -> R): R = db.withTransaction(block)
        },
        clock
    )

    // Reads

    fun observeToday(): Flow<TodaySnapshot> =
        combine(
            systems.observeAll(),
            topics.observeScheduled(),
            reviews.observeAll(),
            topics.observeDraftCount(),
            topics.observeParentTitles()
        ) { allSystems, scheduled, allReviews, drafts, parents ->
            TodaySnapshot(
                allSystems, scheduled, allReviews, drafts > 0,
                parents.associate { it.id to it.title }
            )
        }.distinctUntilChanged()

    fun observeSystems(): Flow<List<SystemEntity>> = systems.observeAll()

    /** Every topic being read, postponed ones included, longest-running first. */
    fun observeStarted(): Flow<List<StartedTopic>> =
        combine(systems.observeAll(), topics.observeAll()) { allSystems, allTopics ->
            val names = allSystems.associate { it.id to it.name }
            val titles = allTopics.associate { it.id to it.title }
            val containers = allTopics.mapNotNullTo(HashSet()) { it.parentId }
            allTopics
                .filter { it.isStarted && it.archivedAt == null && it.id !in containers }
                .sortedWith(
                    compareBy<TopicEntity> { it.startedOn }.thenBy { it.createdAt }.thenBy { it.id }
                )
                .map {
                    StartedTopic(
                        id = it.id,
                        title = it.title,
                        systemName = names[it.systemId],
                        startedOn = LocalDate.parse(checkNotNull(it.startedOn)),
                        postponedUntil = it.postponedUntil?.let(LocalDate::parse),
                        parentTitle = titles[it.parentId]
                    )
                }
        }.distinctUntilChanged()

    /** Everything, Drafts and archived topics included. */
    fun observeLibrary(): Flow<LibrarySnapshot> =
        combine(systems.observeAll(), topics.observeAll()) { allSystems, allTopics ->
            LibrarySnapshot(allSystems, allTopics)
        }.distinctUntilChanged()

    fun observeDetail(topicId: String): Flow<TopicDetail?> =
        combine(
            systems.observeAll(),
            topics.observeAll(),
            reviews.observeForTopic(topicId)
        ) { allSystems, allTopics, rows ->
            allTopics.firstOrNull { it.id == topicId }?.let { topic ->
                TopicDetail(
                    topic = topic,
                    systemName = allSystems.firstOrNull { it.id == topic.systemId }?.name,
                    reviews = rows,
                    parent = topic.parentId?.let { id -> allTopics.firstOrNull { it.id == id } },
                    subtopics = allTopics.filter { it.parentId == topicId }
                        .sortedBy { it.createdAt }
                )
            }
        }.distinctUntilChanged()

    /** "Today" is read from the clock on each emission; resubscribe when the date changes. */
    fun observeStats(range: StatsRange): Flow<StatsData> =
        combine(
            systems.observeAll(),
            topics.observeAll(),
            reviews.observeAll(),
            dailyStats.observeRange("0000-01-01", "9999-12-31")
        ) { allSystems, allTopics, allReviews, days ->
            val now = clock()
            StatsCalculator.compute(
                range, LocalDate.now(now), now.zone, allSystems, allTopics, allReviews, days
            )
        }.distinctUntilChanged().flowOn(Dispatchers.Default)

    suspend fun getTopic(id: String): TopicEntity? = topics.getById(id)

    suspend fun hasSubtopics(id: String): Boolean = topics.getAll().any { it.parentId == id }

    /** The newest action across all topics, if it can still be undone. */
    fun observeLastReading(): Flow<LastReading?> =
        combine(readingUndo.observeLatest(), topics.observeScheduled()) { record, scheduled ->
            lastReading(record, scheduled.firstOrNull { it.id == record?.topicId })
        }.distinctUntilChanged()

    /** The newest action on one topic, if it can still be undone. */
    fun observeLastReading(topicId: String): Flow<LastReading?> =
        combine(readingUndo.observe(topicId), topics.observeScheduled()) { record, scheduled ->
            lastReading(record, scheduled.firstOrNull { it.id == topicId })
        }.distinctUntilChanged()

    private fun lastReading(record: ReadingUndoEntity?, topic: TopicEntity?): LastReading? {
        if (record == null || topic == null || topic.archivedAt != null) return null
        if (topic.schedule() != record.after()) return null
        return LastReading(topic.id, topic.title, record.action, record.actedAt)
    }

    // Writes

    suspend fun createSystem(name: String): SaveResult = transaction {
        val clean = name.trim()
        when {
            clean.isEmpty() -> SaveResult.Invalid(InvalidReason.BLANK_NAME)
            systems.findByName(clean) != null -> SaveResult.Invalid(InvalidReason.DUPLICATE_NAME)
            else -> {
                val id = newId()
                systems.insert(SystemEntity(id, clean, systems.maxSortOrder() + 1))
                SaveResult.Saved(id)
            }
        }
    }

    suspend fun deleteSystem(id: String): DeleteResult = transaction {
        val refs = topics.countBySystem(id)
        when {
            refs.active + refs.archived > 0 -> DeleteResult.Blocked(refs.active, refs.archived)
            systems.deleteById(id) == 0 -> DeleteResult.NotFound
            else -> DeleteResult.Deleted
        }
    }

    /**
     * Saves a topic to the Master list; with [startReading] it is also started, and with
     * [startDay0] it goes straight to R1. With a [TopicDraft.parentId] it is a subtopic: the
     * parent must be an unarchived top-level topic, its system wins, and the parts made on the
     * day of the split keep the parent's stage and dates.
     */
    suspend fun createTopic(
        draft: TopicDraft,
        startDay0: Boolean = false,
        startReading: Boolean = false
    ): SaveResult =
        transaction {
            val today = today()
            ensureDay(today)
            var requested = draft
            if (draft.parentId != null) {
                val parent = topics.getById(draft.parentId)
                if (parent == null || parent.parentId != null || parent.archivedAt != null ||
                    parent.isQuick
                ) {
                    return@transaction SaveResult.Invalid(InvalidReason.BAD_PARENT)
                }
                requested = draft.copy(systemId = parent.systemId, isQuick = false)
            }
            when (val checked = validate(requested)) {
                is Checked.Bad -> SaveResult.Invalid(checked.reason)
                is Checked.Ok -> {
                    val id = insertDraft(checked.draft, clock().millis())
                    checked.draft.parentId?.let { parentId ->
                        makeContainer(parentId, today)
                        inherit(id, parentId, today)
                    }
                    if (startReading) markStarted(id, today)
                    if (startDay0) activate(id, today)
                    SaveResult.Saved(id)
                }
            }
        }

    /**
     * Quick add: one started Quick reading per non-blank line, all or nothing.
     * The lines keep their typed order through createdAt.
     */
    suspend fun createQuickTopics(entries: List<String>, systemId: String? = null): QuickAddResult =
        transaction {
            ensureDay(today())
            val titles = entries.flatMap { it.split(LINE_BREAKS) }
                .map { it.trim() }
                .filter { it.isNotEmpty() }
            if (titles.isEmpty()) {
                return@transaction QuickAddResult.Invalid(InvalidReason.BLANK_TITLE)
            }
            if (systemId != null && systems.getAll().none { it.id == systemId }) {
                return@transaction QuickAddResult.Invalid(InvalidReason.UNKNOWN_SYSTEM)
            }
            val now = clock().millis()
            val today = today()
            QuickAddResult.Added(
                titles.mapIndexed { index, title ->
                    insertDraft(TopicDraft(title, systemId, isQuick = true), now + index)
                        .also { markStarted(it, today) }
                }
            )
        }

    /**
     * Master List: adds each new line as an unscheduled topic. Lines already in the system
     * (any kind, archived too) are skipped. Worked out again here, inside the transaction.
     */
    suspend fun importMasterList(systemId: String?, text: String): MasterImportResult =
        transaction {
            ensureDay(today())
            if (systemId != null && systems.getAll().none { it.id == systemId }) {
                return@transaction MasterImportResult.Invalid(InvalidReason.UNKNOWN_SYSTEM)
            }
            val existing = topics.getAll().filter { it.systemId == systemId }.map { it.title }
            val plan = MasterList.plan(text, existing)
            val now = clock().millis()
            plan.added.forEachIndexed { index, title ->
                insertDraft(TopicDraft(title, systemId), now + index)
            }
            MasterImportResult.Imported(plan.added.size, plan.skipped.size)
        }

    /** Throws IllegalStateException if [id] does not exist: SaveResult has no NotFound case. */
    suspend fun updateTopic(id: String, draft: TopicDraft, startDay0: Boolean = false): SaveResult =
        transaction {
            val today = today()
            ensureDay(today)
            val existing = checkNotNull(topics.getById(id)) { "No topic with id $id" }
            var requested =
                if (existing.parentId != null) draft.copy(systemId = existing.systemId) else draft
            if (existing.parentId != null || hasSubtopics(id)) {
                requested = requested.copy(isQuick = false)
            }
            when (val checked = validate(requested)) {
                is Checked.Bad -> SaveResult.Invalid(checked.reason)
                is Checked.Ok -> {
                    topics.update(
                        existing.copy(
                            title = checked.draft.title,
                            systemId = checked.draft.systemId,
                            isQuick = checked.draft.isQuick
                        )
                    )
                    topics.setChildrenSystem(id, checked.draft.systemId)
                    if (startDay0) activate(id, today)
                    SaveResult.Saved(id)
                }
            }
        }

    /** Day 0: R1, first due tomorrow. False if the topic is not an unarchived Draft. */
    suspend fun startDay0(id: String): Boolean = transaction {
        val today = today()
        ensureDay(today)
        activate(id, today)
    }

    /** Begins reading. False unless the topic is unarchived, off the ladder and not split. */
    suspend fun startReading(id: String): Boolean = transaction {
        val today = today()
        ensureDay(today)
        markStarted(id, today)
    }

    /** Sends a started topic back to the Master list, untouched. */
    suspend fun stopReading(id: String) {
        transaction {
            if (topics.getById(id)?.isStarted == true) topics.setReading(id, null, null)
        }
    }

    /** Takes a started topic off the bottom line until tomorrow. */
    suspend fun postponeReading(id: String) {
        transaction {
            val topic = topics.getById(id)
            if (topic?.isStarted == true) {
                topics.setReading(id, topic.startedOn, today().plusDays(1).toString())
            }
        }
    }

    suspend fun deleteTopic(id: String): DeleteResult = transaction {
        val today = today()
        ensureDay(today)
        if (topics.deleteById(id) == 0) {
            DeleteResult.NotFound
        } else {
            reconcile(today)
            DeleteResult.Deleted
        }
    }

    suspend fun markDone(id: String): ActionResult =
        review(id, ReviewAction.DONE, ReadingAction.PASS) { before, today ->
            Scheduler.done(before, today)
        }

    /** A shaky recall: the same stage again. */
    suspend fun hold(id: String): ActionResult =
        review(id, ReviewAction.HOLD, ReadingAction.HOLD) { before, today ->
            Scheduler.hold(before, today)
        }

    /** Only a due topic can lapse, which also rejects a second Lapse. */
    suspend fun reset(id: String): ActionResult =
        review(id, ReviewAction.RESET, ReadingAction.LAPSE) { before, today ->
            Scheduler.reset(before, today)
        }

    private suspend fun review(
        id: String,
        action: ReviewAction,
        reading: ReadingAction,
        next: (Schedule, LocalDate) -> Schedule
    ): ActionResult = transaction {
        val now = clock()
        val today = LocalDate.now(now)
        ensureDay(today)
        val topic = topics.getById(id) ?: return@transaction ActionResult.NotFound
        if (!isEligible(topic, today)) return@transaction ActionResult.NotEligible

        val before = topic.schedule()
        val after = next(before, today)
        val reviewId = recordReview(topic, action, now.millis())
        save(id, after)
        remember(id, reading, reviewId, before, after, now.millis())
        reconcile(today)
        ActionResult.Success(
            when (reading) {
                ReadingAction.PASS -> UndoToken.Done(id, reviewId, before, after)
                ReadingAction.HOLD -> UndoToken.Held(id, reviewId, before, after)
                else -> UndoToken.Reset(id, reviewId, before, after)
            }
        )
    }

    suspend fun snooze(id: String, by: Snooze): ActionResult = transaction {
        val today = today()
        ensureDay(today)
        val topic = topics.getById(id) ?: return@transaction ActionResult.NotFound
        if (!isEligible(topic, today)) return@transaction ActionResult.NotEligible

        val before = topic.schedule()
        val after = Scheduler.snooze(before, by, today)
        save(id, after, topic.dueAnchor ?: before.nextDue.toString())
        remember(id, ReadingAction.SNOOZE, null, before, after, clock().millis())
        ActionResult.Success(UndoToken.Snoozed(id, before, after))
    }

    suspend fun archive(id: String): ActionResult = transaction {
        ensureDay(today())
        val topic = topics.getById(id) ?: return@transaction ActionResult.NotFound
        if (topic.archivedAt != null) return@transaction ActionResult.NotEligible

        val archivedAt = clock().millis()
        topics.setArchivedAt(id, archivedAt)
        ActionResult.Success(UndoToken.Archived(id, archivedAt))
    }

    suspend fun unarchive(id: String) {
        transaction {
            ensureDay(today())
            topics.setArchivedAt(id, null)
        }
    }

    /** The snackbar's Undo. The ViewModel owns its window; this rejects stale tokens. */
    suspend fun undo(token: UndoToken): UndoResult = transaction { apply(token) }

    /** The lasting Undo: takes back the latest Pass, Hold, Lapse or Snooze for the topic. */
    suspend fun undoLastReading(topicId: String): UndoResult = transaction {
        val record = readingUndo.get(topicId) ?: return@transaction UndoResult.STALE
        val before = record.before()
        val after = record.after()
        apply(
            when (record.action) {
                ReadingAction.PASS ->
                    UndoToken.Done(topicId, checkNotNull(record.reviewId), before, after)
                ReadingAction.HOLD ->
                    UndoToken.Held(topicId, checkNotNull(record.reviewId), before, after)
                ReadingAction.LAPSE ->
                    UndoToken.Reset(topicId, checkNotNull(record.reviewId), before, after)
                ReadingAction.SNOOZE -> UndoToken.Snoozed(topicId, before, after)
            }
        )
    }

    private suspend fun apply(token: UndoToken): UndoResult {
        val today = today()
        ensureDay(today)
        val topic = topics.getById(token.topicId) ?: return UndoResult.STALE
        val result = when (token) {
            is UndoToken.Done ->
                undoReview(topic, token.reviewId, token.before, token.after, today)
            is UndoToken.Held ->
                undoReview(topic, token.reviewId, token.before, token.after, today)
            is UndoToken.Reset ->
                undoReview(topic, token.reviewId, token.before, token.after, today)
            is UndoToken.Snoozed -> undoSnooze(topic, token.before, token.after, today)
            is UndoToken.Archived ->
                if (topic.archivedAt != token.archivedAt) {
                    UndoResult.STALE
                } else {
                    topics.setArchivedAt(topic.id, null)
                    UndoResult.RESTORED
                }
        }
        if (result == UndoResult.RESTORED) reconcile(today)
        return result
    }

    /** Call on every resume. Creates today's daily_stats row and refreshes its counts. */
    suspend fun openDay(today: LocalDate) {
        transaction {
            ensureDay(today)
            reconcile(today)
        }
    }

    private suspend fun <R> transaction(block: suspend () -> R): R = transactor.run(block)

    // Helpers. Call only inside a transaction.

    /** The one place a topic row is created: always a Draft. */
    private suspend fun insertDraft(draft: TopicDraft, createdAt: Long): String {
        val id = newId()
        topics.insert(
            TopicEntity(
                id = id,
                title = draft.title,
                systemId = draft.systemId,
                note = null,
                rung = Ladder.MIN_RUNG,
                nextDue = null,
                activatedOn = null,
                archivedAt = null,
                createdAt = createdAt,
                parentId = draft.parentId,
                isQuick = draft.isQuick
            )
        )
        return id
    }

    private fun today(): LocalDate = LocalDate.now(clock())

    private suspend fun markStarted(id: String, today: LocalDate): Boolean {
        val topic = topics.getById(id) ?: return false
        if (!topic.isDraft || topic.archivedAt != null || hasSubtopics(id)) return false
        topics.setReading(id, topic.startedOn ?: today.toString(), null)
        return true
    }

    /**
     * A part made on the day its topic was split takes over that topic's stage and dates, so
     * splitting loses nothing. Parts added on a later day are new material.
     */
    private suspend fun inherit(childId: String, parentId: String, today: LocalDate) {
        val parent = topics.getById(parentId) ?: return
        val zone = clock().zone
        val firstPart = topics.getAll().filter { it.parentId == parentId }
            .minOfOrNull { it.createdAt } ?: return
        if (Scheduler.localDate(Instant.ofEpochMilli(firstPart), zone) != today) return
        val child = topics.getById(childId) ?: return
        topics.update(
            child.copy(
                rung = parent.rung,
                nextDue = parent.nextDue,
                activatedOn = parent.activatedOn,
                dueAnchor = parent.dueAnchor,
                startedOn = parent.startedOn
            )
        )
        reconcile(today)
    }

    private suspend fun activate(id: String, today: LocalDate): Boolean {
        val first = Scheduler.create(today)
        val changed = topics.activate(id, today.toString(), first.rung, first.nextDue.toString())
        if (changed == 0) return false
        reconcile(today)
        return true
    }

    private suspend fun scheduledItems() = topics.getScheduled().mapNotNull { it.toSchedItem() }

    /** On a new day, closes the previous row and creates today's, before anything changes. */
    private suspend fun ensureDay(today: LocalDate) {
        if (dailyStats.get(today.toString()) != null) return
        val items = scheduledItems()

        dailyStats.latestBefore(today.toString())?.let { previous ->
            val leftOver = Scheduler.planned(items, LocalDate.parse(previous.date))
            dailyStats.upsert(previous.copy(overdueEnd = leftOver))
        }

        val pending = Scheduler.ledger(items, today)
        val done = doneCount(today)
        dailyStats.upsert(
            DailyStatEntity(
                date = today.toString(),
                planned = done + pending.size,
                done = done,
                overdueEnd = pending.count { it.lateSince < today },
                newStarted = newStartedCount(today)
            )
        )
    }

    /** Recomputes today's row from the database, so undo cannot leave counts behind. */
    private suspend fun reconcile(today: LocalDate) {
        val row = dailyStats.get(today.toString()) ?: return
        val done = doneCount(today)
        val due = Scheduler.planned(scheduledItems(), today)
        dailyStats.upsert(
            row.copy(
                done = done,
                newStarted = newStartedCount(today),
                planned = maxOf(row.planned, done + due)
            )
        )
    }

    private suspend fun doneCount(date: LocalDate): Int {
        val zone = clock().zone
        return reviews.countDone(
            date.atStartOfDay(zone).toInstant().toEpochMilli(),
            date.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
        )
    }

    /** Topics activated on [date]. */
    private suspend fun newStartedCount(date: LocalDate): Int =
        topics.getScheduled().count { it.activatedOn == date.toString() }

    private sealed interface Checked {
        data class Ok(val draft: TopicDraft) : Checked
        data class Bad(val reason: InvalidReason) : Checked
    }

    /** The system is optional; one that is named must exist. */
    private suspend fun validate(draft: TopicDraft): Checked {
        val title = draft.title.replace(LINE_BREAKS, " ").trim()
        if (title.isEmpty()) return Checked.Bad(InvalidReason.BLANK_TITLE)
        if (draft.systemId != null && systems.getAll().none { it.id == draft.systemId }) {
            return Checked.Bad(InvalidReason.UNKNOWN_SYSTEM)
        }
        return Checked.Ok(draft.copy(title = title))
    }

    private suspend fun isEligible(topic: TopicEntity, today: LocalDate): Boolean {
        // A split topic keeps its dates but is never reviewed itself.
        if (hasSubtopics(topic.id)) return false
        val item = topic.toSchedItem() ?: return false
        return Scheduler.isSchedulable(item) && !item.nextDue.isAfter(today)
    }

    private suspend fun recordReview(topic: TopicEntity, action: ReviewAction, at: Long): String {
        val reviewId = newId()
        reviews.insert(
            ReviewEntity(
                id = reviewId,
                topicId = topic.id,
                action = action,
                fromRung = topic.rung,
                dueDate = topic.dueAnchor ?: checkNotNull(topic.nextDue),
                doneAt = at
            )
        )
        return reviewId
    }

    private suspend fun undoReview(
        topic: TopicEntity,
        reviewId: String,
        before: Schedule,
        after: Schedule,
        today: LocalDate
    ): UndoResult {
        if (topic.nextDue == null || hasSubtopics(topic.id) || topic.schedule() != after) {
            return UndoResult.STALE
        }
        val review = reviews.getById(reviewId) ?: return UndoResult.STALE
        reviews.deleteById(reviewId)
        restore(topic, before, after, review.dueDate, review.doneAt, today)
        return UndoResult.RESTORED
    }

    private suspend fun undoSnooze(
        topic: TopicEntity,
        before: Schedule,
        after: Schedule,
        today: LocalDate
    ): UndoResult {
        if (topic.nextDue == null || hasSubtopics(topic.id) || topic.schedule() != after) {
            return UndoResult.STALE
        }
        val actedAt = readingUndo.get(topic.id)?.actedAt ?: clock().millis()
        restore(topic, before, after, topic.dueAnchor, actedAt, today)
        return UndoResult.RESTORED
    }

    private suspend fun restore(
        topic: TopicEntity,
        before: Schedule,
        after: Schedule,
        anchor: String?,
        actedAt: Long,
        today: LocalDate
    ) {
        // An anchor equal to the restored date says nothing, so it is dropped.
        save(topic.id, before, anchor?.takeIf { it != before.nextDue.toString() })
        readingUndo.delete(topic.id)
        val actedOn = Scheduler.localDate(Instant.ofEpochMilli(actedAt), clock().zone)
        if (actedOn < today) {
            reopen(actedOn, today, before, after, stillActive = topic.archivedAt == null)
        }
    }

    /**
     * Undo on a later day: every day since was closed, or opened, with the topic counted as
     * handled. Each of those rows is corrected, and today's overdue carry-over too.
     */
    private suspend fun reopen(
        actedOn: LocalDate,
        today: LocalDate,
        before: Schedule,
        after: Schedule,
        stillActive: Boolean
    ) {
        dailyStats.getAll()
            .filter { it.date >= actedOn.toString() && it.date < today.toString() }
            .forEach { row ->
                val date = LocalDate.parse(row.date)
                val missed = stillActive && before.nextDue <= date && after.nextDue > date
                val back = if (missed) 1 else 0
                dailyStats.upsert(
                    row.copy(
                        // The day of the action already had it in planned.
                        planned = row.planned + if (date > actedOn) back else 0,
                        done = doneCount(date),
                        overdueEnd = row.overdueEnd + back
                    )
                )
            }
        dailyStats.get(today.toString())?.let { row ->
            val overdue = scheduledItems().count { Scheduler.isSchedulable(it) && it.lateSince < today }
            dailyStats.upsert(row.copy(overdueEnd = overdue))
        }
    }

    private suspend fun remember(
        topicId: String,
        action: ReadingAction,
        reviewId: String?,
        before: Schedule,
        after: Schedule,
        at: Long
    ) {
        readingUndo.put(
            ReadingUndoEntity(
                topicId = topicId,
                action = action,
                reviewId = reviewId,
                beforeRung = before.rung,
                beforeDue = before.nextDue.toString(),
                afterRung = after.rung,
                afterDue = after.nextDue.toString(),
                actedAt = at
            )
        )
    }

    private fun ReadingUndoEntity.before() = Schedule(beforeRung, LocalDate.parse(beforeDue))

    private fun ReadingUndoEntity.after() = Schedule(afterRung, LocalDate.parse(afterDue))

    /**
     * Called when [id] gains a subtopic. It keeps its dates, for its parts to inherit and to
     * come back to if they are all deleted, but today's figures stop expecting it.
     */
    private suspend fun makeContainer(id: String, today: LocalDate) {
        // Only the first part changes anything.
        if (topics.getAll().count { it.parentId == id } != 1) return
        readingUndo.delete(id)
        val topic = topics.getById(id) ?: return
        val item = topic.toSchedItem() ?: return
        if (topic.archivedAt == null && item.nextDue <= today) {
            dailyStats.get(today.toString())?.let { row ->
                dailyStats.upsert(
                    row.copy(
                        planned = maxOf(row.planned - 1, 0),
                        overdueEnd = maxOf(row.overdueEnd - if (item.lateSince < today) 1 else 0, 0)
                    )
                )
            }
        }
        reconcile(today)
    }

    private suspend fun save(id: String, schedule: Schedule, dueAnchor: String? = null) {
        topics.updateSchedule(id, schedule.rung, schedule.nextDue.toString(), dueAnchor)
    }

    /** Only for activated topics: every caller has checked, or holds a token from one. */
    private fun TopicEntity.schedule() = Schedule(rung, LocalDate.parse(checkNotNull(nextDue)))

    private fun newId(): String = UUID.randomUUID().toString()

    private companion object {
        val LINE_BREAKS = Regex("[\\r\\n]+")
    }
}
