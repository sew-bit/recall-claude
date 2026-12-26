package com.recall.app.data

import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow

/**
 * In-memory DAOs so the real Repository runs on the JVM. It mimics the foreign keys the
 * tests rely on; the SQL itself is Room's and is not exercised here.
 */
class FakeDatabase {
    val systems = linkedMapOf<String, SystemEntity>()
    val topics = linkedMapOf<String, TopicEntity>()
    val reviews = linkedMapOf<String, ReviewEntity>()
    val days = sortedMapOf<String, DailyStatEntity>()
    val undo = linkedMapOf<String, ReadingUndoEntity>()

    var now: Instant = Instant.parse("2026-12-24T09:00:00Z")
    val today: LocalDate get() = now.atZone(ZoneOffset.UTC).toLocalDate()

    fun passDays(count: Long) {
        now = now.plusSeconds(count * 86_400)
    }

    internal fun repository() = Repository(
        systemDao,
        topicDao,
        reviewDao,
        dailyStatDao,
        readingUndoDao,
        object : Transactor {
            override suspend fun <R> run(block: suspend () -> R): R = block()
        },
        { Clock.fixed(now, ZoneOffset.UTC) }
    )

    suspend fun stats() = repository().observeStats(StatsRange.WEEK).first()

    private fun <T> read(value: () -> T): Flow<T> = flow { emit(value()) }

    private val systemDao = object : SystemDao {
        override fun observeAll() = read { systems.values.sortedBy { it.sortOrder } }
        override suspend fun getAll() = systems.values.toList()
        override suspend fun findByName(name: String) =
            systems.values.firstOrNull { it.name.equals(name, ignoreCase = true) }
        override suspend fun maxSortOrder() = systems.values.maxOfOrNull { it.sortOrder } ?: 0
        override suspend fun insert(system: SystemEntity) {
            systems[system.id] = system
        }
        override suspend fun deleteById(id: String) = if (systems.remove(id) != null) 1 else 0
        override suspend fun deleteAll() = systems.clear()
    }

    private val topicDao = object : TopicDao {
        private fun containers() = topics.values.mapNotNullTo(HashSet()) { it.parentId }

        private fun scheduled() = containers().let { parents ->
            topics.values.filter { !it.isDraft && it.id !in parents }
        }

        private fun change(id: String, edit: (TopicEntity) -> TopicEntity) {
            topics[id]?.let { topics[id] = edit(it) }
        }

        override fun observeAll() = read { topics.values.toList() }
        override suspend fun getAll() = topics.values.toList()
        override fun observeScheduled() = read { scheduled() }
        override suspend fun getScheduled() = scheduled()
        override fun observeDraftCount() = read {
            val parents = containers()
            topics.values.count { it.isDraft && it.archivedAt == null && it.id !in parents }
        }
        override fun observeById(id: String) = read { topics[id] }
        override suspend fun getById(id: String) = topics[id]
        override fun observeParentTitles() = read {
            val parents = topics.values.mapNotNullTo(HashSet()) { it.parentId }
            topics.values.filter { it.id in parents }.map { ParentTitle(it.id, it.title) }
        }
        override suspend fun setChildrenSystem(parentId: String, systemId: String?) {
            topics.values.filter { it.parentId == parentId }
                .forEach { child -> change(child.id) { it.copy(systemId = systemId) } }
        }
        override suspend fun countBySystem(systemId: String): RefCounts {
            val refs = topics.values.filter { it.systemId == systemId }
            return RefCounts(
                refs.count { it.archivedAt == null },
                refs.count { it.archivedAt != null }
            )
        }
        override suspend fun insert(topic: TopicEntity) {
            check(topic.id !in topics) { "duplicate id" }
            check(topic.parentId == null || topic.parentId in topics) { "parent_id foreign key" }
            topics[topic.id] = topic
        }
        override suspend fun update(topic: TopicEntity) = change(topic.id) { topic }
        override suspend fun updateSchedule(
            id: String,
            rung: Int,
            nextDue: String,
            dueAnchor: String?
        ) = change(id) { it.copy(rung = rung, nextDue = nextDue, dueAnchor = dueAnchor) }
        override suspend fun setReading(id: String, startedOn: String?, postponedUntil: String?) =
            change(id) { it.copy(startedOn = startedOn, postponedUntil = postponedUntil) }
        override suspend fun activate(
            id: String,
            activatedOn: String,
            rung: Int,
            nextDue: String
        ): Int {
            val topic = topics[id] ?: return 0
            if (!topic.isDraft || topic.archivedAt != null || id in containers()) return 0
            topics[id] = topic.copy(activatedOn = activatedOn, rung = rung, nextDue = nextDue)
            return 1
        }
        override suspend fun setArchivedAt(id: String, archivedAt: Long?) =
            change(id) { it.copy(archivedAt = archivedAt) }
        override suspend fun deleteById(id: String): Int {
            if (topics.remove(id) == null) return 0
            reviews.values.removeAll { it.topicId == id }
            undo.remove(id)
            topics.values.filter { it.parentId == id }
                .forEach { child -> change(child.id) { it.copy(parentId = null) } }
            return 1
        }
        override suspend fun deleteAll() = topics.clear()
    }

    private val reviewDao = object : ReviewDao {
        override suspend fun insert(review: ReviewEntity) {
            reviews[review.id] = review
        }
        override suspend fun deleteById(id: String) = if (reviews.remove(id) != null) 1 else 0
        override suspend fun getById(id: String) = reviews[id]
        override fun observeForTopic(topicId: String) = read {
            reviews.values.filter { it.topicId == topicId }.sortedByDescending { it.doneAt }
        }
        override suspend fun countDone(from: Long, until: Long) = reviews.values.count {
            it.action.name != "RESET" && it.doneAt >= from && it.doneAt < until
        }
        override fun observeAll() = read { reviews.values.toList() }
        override suspend fun getAll() = reviews.values.toList()
        override suspend fun deleteAll() = reviews.clear()
    }

    private val readingUndoDao = object : ReadingUndoDao {
        override suspend fun get(topicId: String) = undo[topicId]
        override fun observe(topicId: String) = read { undo[topicId] }
        override fun observeLatest() = read { undo.values.maxByOrNull { it.actedAt } }
        override suspend fun put(record: ReadingUndoEntity) {
            undo[record.topicId] = record
        }
        override suspend fun delete(topicId: String) {
            undo.remove(topicId)
        }
        override suspend fun deleteAll() = undo.clear()
    }

    private val dailyStatDao = object : DailyStatDao {
        override suspend fun get(date: String) = days[date]
        override suspend fun latestBefore(date: String) =
            days.values.lastOrNull { it.date < date }
        override fun observeRange(from: String, to: String) =
            read { days.values.filter { it.date in from..to } }
        override suspend fun getAll() = days.values.toList()
        override suspend fun upsert(stat: DailyStatEntity) {
            days[stat.date] = stat
        }
        override suspend fun deleteAll() = days.clear()
    }
}

fun SaveResult.id(): String = (this as SaveResult.Saved).id
