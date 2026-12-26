package com.recall.app.data

import androidx.room.withTransaction
import com.recall.app.scheduler.Ladder
import com.recall.app.scheduler.Scheduler
import java.time.Clock
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.temporal.TemporalAdjusters

/**
 * Phase 9-10 data operations. They sit beside Repository, not inside it, because the
 * Phase 3 files are frozen. Method names match the Repository contract in ARCHITECTURE.md.
 */
class DataTransfer(
    private val db: AppDatabase,
    private val clock: () -> Clock = { Clock.systemDefaultZone() }
) {
    private val systems = db.systemDao()
    private val topics = db.topicDao()
    private val reviews = db.reviewDao()
    private val dailyStats = db.dailyStatDao()
    private val settings = db.settingDao()
    private val readingUndo = db.readingUndoDao()

    /** Uncapped counts, computed the same way as the Today header. */
    suspend fun digestCounts(today: LocalDate): DigestCounts {
        val all = Scheduler.ledger(topics.getScheduled().mapNotNull { it.toSchedItem() }, today)
        return DigestCounts(
            dueToday = all.count { it.nextDue == today },
            overdue = all.count { it.lateSince < today }
        )
    }

    /** True if the Monday-to-Sunday week containing [today] has at least one DONE row. */
    suspend fun hasDoneThisWeek(today: LocalDate): Boolean {
        val zone = clock().zone
        val monday = today.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
        val from = monday.atStartOfDay(zone).toInstant().toEpochMilli()
        val until = monday.plusWeeks(1).atStartOfDay(zone).toInstant().toEpochMilli()
        return reviews.countDone(from, until) > 0
    }

    suspend fun isOnboardingDone(): Boolean = settings.get(KEY_ONBOARDING) == "true"

    suspend fun setOnboardingDone() {
        db.withTransaction { settings.put(SettingEntity(KEY_ONBOARDING, "true")) }
    }

    /**
     * Records that the digest ran on [today] and returns how many digest days in a row
     * have had nothing due and nothing overdue. Running twice on a day counts once.
     */
    suspend fun recordDigestDay(today: LocalDate, nothingDue: Boolean): Int = db.withTransaction {
        val stored = settings.get(KEY_ZERO_STREAK)?.split('|')
        val lastDate = stored?.getOrNull(0)
        val previous = stored?.getOrNull(1)?.toIntOrNull() ?: 0
        val streak = when {
            !nothingDue -> 0
            lastDate == today.toString() -> maxOf(previous, 1)
            else -> previous + 1
        }
        settings.put(SettingEntity(KEY_ZERO_STREAK, "$today|$streak"))
        streak
    }

    suspend fun exportSnapshot(): ExportSnapshot = db.withTransaction {
        ExportSnapshot(
            systems = systems.getAll(),
            topics = topics.getAll(),
            reviews = reviews.getAll(),
            dailyStats = dailyStats.getAll(),
            settings = settings.getAll()
        )
    }

    /** Replaces everything in one transaction. [snapshot] must already be validated. */
    suspend fun replaceAll(snapshot: ExportSnapshot) {
        db.withTransaction {
            deleteEverything()
            snapshot.systems.forEach { systems.insert(it) }
            parentsFirst(snapshot.topics).forEach { topics.insert(it) }
            snapshot.reviews.forEach { reviews.insert(it) }
            snapshot.dailyStats.forEach { dailyStats.upsert(it) }
            snapshot.settings.forEach { settings.put(it) }
            seedRequiredSettings()
        }
    }

    suspend fun clearAll() {
        db.withTransaction {
            deleteEverything()
            seedRequiredSettings()
        }
    }

    // Delete order matters: topics before the systems they reference.
    private suspend fun deleteEverything() {
        readingUndo.deleteAll()
        reviews.deleteAll()
        topics.deleteAll()
        systems.deleteAll()
        dailyStats.deleteAll()
        settings.deleteAll()
    }

    // ladder_days is metadata; it always reflects Ladder.kt, never an imported value.
    private suspend fun seedRequiredSettings() {
        settings.put(SettingEntity("schema_version", "5"))
        settings.put(SettingEntity("ladder_days", Ladder.intervals.joinToString(",")))
    }

    private companion object {
        const val KEY_ONBOARDING = "onboarding_done"
        const val KEY_ZERO_STREAK = "digest_zero_streak"
    }
}

/** The parent_id foreign key is checked row by row, so parents must be inserted first. */
internal fun parentsFirst(topics: List<TopicEntity>): List<TopicEntity> =
    topics.sortedBy { it.parentId != null }
