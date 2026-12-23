package com.recall.app.data

import androidx.room.withTransaction
import com.recall.app.scheduler.Ladder
import com.recall.app.scheduler.ReviewAction
import com.recall.app.scheduler.Schedule
import com.recall.app.scheduler.Scheduler
import com.recall.app.scheduler.Snooze
import java.time.Clock
import java.time.LocalDate
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOn

data class TopicDraft(val title: String, val systemId: String?)

sealed interface SaveResult {
    data class Saved(val id: String) : SaveResult
    data class Invalid(val reason: InvalidReason) : SaveResult
}

enum class InvalidReason { BLANK_TITLE, BLANK_NAME, DUPLICATE_NAME, UNKNOWN_SYSTEM }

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
    val hasDrafts: Boolean
)

data class LibrarySnapshot(
    val systems: List<SystemEntity>,
    val topics: List<TopicEntity>
)

/** [reviews] is newest first. */
data class TopicDetail(
    val topic: TopicEntity,
    val systemName: String?,
    val reviews: List<ReviewEntity>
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

/** Sole database writer (apart from the creation-time seed in AppDatabase). */
class Repository(
    private val db: AppDatabase,
    private val clock: () -> Clock = { Clock.systemDefaultZone() }
) {
    private val systems = db.systemDao()
    private val topics = db.topicDao()
    private val reviews = db.reviewDao()
    private val dailyStats = db.dailyStatDao()

    // Reads

    fun observeToday(): Flow<TodaySnapshot> =
        combine(
            systems.observeAll(),
            topics.observeScheduled(),
            reviews.observeAll(),
            topics.observeDraftCount()
        ) { allSystems, scheduled, allReviews, drafts ->
            TodaySnapshot(allSystems, scheduled, allReviews, drafts > 0)
        }.distinctUntilChanged()

    fun observeSystems(): Flow<List<SystemEntity>> = systems.observeAll()

    /** Everything, Drafts and archived topics included. */
    fun observeLibrary(): Flow<LibrarySnapshot> =
        combine(systems.observeAll(), topics.observeAll()) { allSystems, allTopics ->
            LibrarySnapshot(allSystems, allTopics)
        }.distinctUntilChanged()

    fun observeDetail(topicId: String): Flow<TopicDetail?> =
        combine(
            systems.observeAll(),
            topics.observeById(topicId),
            reviews.observeForTopic(topicId)
        ) { allSystems, topic, rows ->
            topic?.let {
                TopicDetail(it, allSystems.firstOrNull { s -> s.id == it.systemId }?.name, rows)
            }
        }.distinctUntilChanged()

    /** "Today" is read from the clock on each emission; resubscribe when the date changes. */
    fun observeStats(range: StatsRange): Flow<StatsData> =
        combine(
            systems.observeAll(),
            topics.observeScheduled(),
            reviews.observeAll(),
            dailyStats.observeRange("0000-01-01", "9999-12-31")
        ) { allSystems, allTopics, allReviews, days ->
            val now = clock()
            StatsCalculator.compute(
                range, LocalDate.now(now), now.zone, allSystems, allTopics, allReviews, days
            )
        }.distinctUntilChanged().flowOn(Dispatchers.Default)

    suspend fun getTopic(id: String): TopicEntity? = topics.getById(id)

    // Writes

    suspend fun createSystem(name: String): SaveResult = db.withTransaction {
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

    suspend fun deleteSystem(id: String): DeleteResult = db.withTransaction {
        val refs = topics.countBySystem(id)
        when {
            refs.active + refs.archived > 0 -> DeleteResult.Blocked(refs.active, refs.archived)
            systems.deleteById(id) == 0 -> DeleteResult.NotFound
            else -> DeleteResult.Deleted
        }
    }

    /** Saves a Draft, or with [startDay0] a topic already on R1. */
    suspend fun createTopic(draft: TopicDraft, startDay0: Boolean = false): SaveResult =
        db.withTransaction {
            val today = today()
            ensureDay(today)
            when (val checked = validate(draft)) {
                is Checked.Bad -> SaveResult.Invalid(checked.reason)
                is Checked.Ok -> {
                    val id = newId()
                    topics.insert(
                        TopicEntity(
                            id = id,
                            title = checked.draft.title,
                            systemId = checked.draft.systemId,
                            note = null,
                            rung = Ladder.MIN_RUNG,
                            nextDue = null,
                            activatedOn = null,
                            archivedAt = null,
                            createdAt = clock().millis()
                        )
                    )
                    if (startDay0) activate(id, today)
                    SaveResult.Saved(id)
                }
            }
        }

    /** Throws IllegalStateException if [id] does not exist: SaveResult has no NotFound case. */
    suspend fun updateTopic(id: String, draft: TopicDraft, startDay0: Boolean = false): SaveResult =
        db.withTransaction {
            val today = today()
            ensureDay(today)
            val existing = checkNotNull(topics.getById(id)) { "No topic with id $id" }
            when (val checked = validate(draft)) {
                is Checked.Bad -> SaveResult.Invalid(checked.reason)
                is Checked.Ok -> {
                    topics.update(
                        existing.copy(
                            title = checked.draft.title,
                            systemId = checked.draft.systemId
                        )
                    )
                    if (startDay0) activate(id, today)
                    SaveResult.Saved(id)
                }
            }
        }

    /** Day 0: R1, first due tomorrow. False if the topic is not an unarchived Draft. */
    suspend fun startDay0(id: String): Boolean = db.withTransaction {
        val today = today()
        ensureDay(today)
        activate(id, today)
    }

    suspend fun deleteTopic(id: String): DeleteResult = db.withTransaction {
        val today = today()
        ensureDay(today)
        if (topics.deleteById(id) == 0) {
            DeleteResult.NotFound
        } else {
            reconcile(today)
            DeleteResult.Deleted
        }
    }

    suspend fun markDone(id: String): ActionResult = db.withTransaction {
        val now = clock()
        val today = LocalDate.now(now)
        ensureDay(today)
        val topic = topics.getById(id) ?: return@withTransaction ActionResult.NotFound
        if (!isEligible(topic, today)) return@withTransaction ActionResult.NotEligible

        val before = topic.schedule()
        val after = Scheduler.done(before, today)
        val reviewId = recordReview(topic, ReviewAction.DONE, now.millis())
        save(id, after)
        reconcile(today)
        ActionResult.Success(UndoToken.Done(id, reviewId, before, after))
    }

    /** Only a due topic can lapse, which also rejects a second Lapse. */
    suspend fun reset(id: String): ActionResult = db.withTransaction {
        val now = clock()
        val today = LocalDate.now(now)
        ensureDay(today)
        val topic = topics.getById(id) ?: return@withTransaction ActionResult.NotFound
        if (!isEligible(topic, today)) return@withTransaction ActionResult.NotEligible

        val before = topic.schedule()
        val after = Scheduler.reset(today)
        val reviewId = recordReview(topic, ReviewAction.RESET, now.millis())
        save(id, after)
        reconcile(today)
        ActionResult.Success(UndoToken.Reset(id, reviewId, before, after))
    }

    suspend fun snooze(id: String, by: Snooze): ActionResult = db.withTransaction {
        val today = today()
        ensureDay(today)
        val topic = topics.getById(id) ?: return@withTransaction ActionResult.NotFound
        if (!isEligible(topic, today)) return@withTransaction ActionResult.NotEligible

        val before = topic.schedule()
        val after = Scheduler.snooze(before, by, today)
        save(id, after)
        ActionResult.Success(UndoToken.Snoozed(id, before, after))
    }

    suspend fun archive(id: String): ActionResult = db.withTransaction {
        ensureDay(today())
        val topic = topics.getById(id) ?: return@withTransaction ActionResult.NotFound
        if (topic.archivedAt != null) return@withTransaction ActionResult.NotEligible

        val archivedAt = clock().millis()
        topics.setArchivedAt(id, archivedAt)
        ActionResult.Success(UndoToken.Archived(id, archivedAt))
    }

    suspend fun unarchive(id: String) {
        db.withTransaction {
            ensureDay(today())
            topics.setArchivedAt(id, null)
        }
    }

    /** The 5 s window is owned by the ViewModel; this only rejects stale tokens. */
    suspend fun undo(token: UndoToken): UndoResult = db.withTransaction {
        val today = today()
        ensureDay(today)
        val topic = topics.getById(token.topicId) ?: return@withTransaction UndoResult.STALE
        val result = when (token) {
            is UndoToken.Done ->
                undoReview(topic, token.reviewId, token.before, token.after)
            is UndoToken.Reset ->
                undoReview(topic, token.reviewId, token.before, token.after)
            is UndoToken.Snoozed ->
                if (topic.schedule() != token.after) {
                    UndoResult.STALE
                } else {
                    save(topic.id, token.before)
                    UndoResult.RESTORED
                }
            is UndoToken.Archived ->
                if (topic.archivedAt != token.archivedAt) {
                    UndoResult.STALE
                } else {
                    topics.setArchivedAt(topic.id, null)
                    UndoResult.RESTORED
                }
        }
        if (result == UndoResult.RESTORED) reconcile(today)
        result
    }

    /** Call on every resume. Creates today's daily_stats row and refreshes its counts. */
    suspend fun openDay(today: LocalDate) {
        db.withTransaction {
            ensureDay(today)
            reconcile(today)
        }
    }

    // Helpers. Call only inside a transaction.

    private fun today(): LocalDate = LocalDate.now(clock())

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
                overdueEnd = pending.count { it.nextDue < today },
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

    private fun isEligible(topic: TopicEntity, today: LocalDate): Boolean {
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
                dueDate = checkNotNull(topic.nextDue),
                doneAt = at
            )
        )
        return reviewId
    }

    private suspend fun undoReview(
        topic: TopicEntity,
        reviewId: String,
        before: Schedule,
        after: Schedule
    ): UndoResult {
        if (topic.schedule() != after || !reviews.exists(reviewId)) return UndoResult.STALE
        reviews.deleteById(reviewId)
        save(topic.id, before)
        return UndoResult.RESTORED
    }

    private suspend fun save(id: String, schedule: Schedule) {
        topics.updateSchedule(id, schedule.rung, schedule.nextDue.toString())
    }

    /** Only for activated topics: every caller has checked, or holds a token from one. */
    private fun TopicEntity.schedule() = Schedule(rung, LocalDate.parse(checkNotNull(nextDue)))

    private fun newId(): String = UUID.randomUUID().toString()

    private companion object {
        val LINE_BREAKS = Regex("[\\r\\n]+")
    }
}
