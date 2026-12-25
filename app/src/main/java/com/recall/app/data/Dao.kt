package com.recall.app.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Update
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

// Never insert topics with OnConflictStrategy.REPLACE: it deletes the old row first.

@Dao
interface SystemDao {
    @Query("SELECT * FROM systems ORDER BY sort_order")
    fun observeAll(): Flow<List<SystemEntity>>

    @Query("SELECT * FROM systems")
    suspend fun getAll(): List<SystemEntity>

    @Query("SELECT * FROM systems WHERE name = :name COLLATE NOCASE LIMIT 1")
    suspend fun findByName(name: String): SystemEntity?

    @Query("SELECT COALESCE(MAX(sort_order), 0) FROM systems")
    suspend fun maxSortOrder(): Int

    @Insert
    suspend fun insert(system: SystemEntity)

    @Query("DELETE FROM systems WHERE id = :id")
    suspend fun deleteById(id: String): Int

    @Query("DELETE FROM systems")
    suspend fun deleteAll()
}

// A Draft (activated_on IS NULL) is library-only. Due, stats and digest code reads the
// *Scheduled queries, so a Draft is never even loaded there.

@Dao
interface TopicDao {
    @Query("SELECT * FROM topics")
    fun observeAll(): Flow<List<TopicEntity>>

    @Query("SELECT * FROM topics")
    suspend fun getAll(): List<TopicEntity>

    @Query("SELECT * FROM topics WHERE activated_on IS NOT NULL")
    fun observeScheduled(): Flow<List<TopicEntity>>

    @Query("SELECT * FROM topics WHERE activated_on IS NOT NULL")
    suspend fun getScheduled(): List<TopicEntity>

    @Query("SELECT COUNT(*) FROM topics WHERE activated_on IS NULL AND archived_at IS NULL")
    fun observeDraftCount(): Flow<Int>

    @Query("SELECT * FROM topics WHERE id = :id")
    fun observeById(id: String): Flow<TopicEntity?>

    @Query("SELECT * FROM topics WHERE id = :id")
    suspend fun getById(id: String): TopicEntity?

    /** Titles only, so a Draft parent can be named without loading Drafts into Today. */
    @Query(
        """SELECT id, title FROM topics
        WHERE id IN (SELECT parent_id FROM topics WHERE parent_id IS NOT NULL)"""
    )
    fun observeParentTitles(): Flow<List<ParentTitle>>

    /** A subtopic always sits in its parent's system. */
    @Query("UPDATE topics SET system_id = :systemId WHERE parent_id = :parentId")
    suspend fun setChildrenSystem(parentId: String, systemId: String?)

    @Query(
        """SELECT COUNT(CASE WHEN archived_at IS NULL THEN 1 END) AS active,
        COUNT(archived_at) AS archived FROM topics WHERE system_id = :systemId"""
    )
    suspend fun countBySystem(systemId: String): RefCounts

    @Insert
    suspend fun insert(topic: TopicEntity)

    @Update
    suspend fun update(topic: TopicEntity)

    @Query("UPDATE topics SET rung = :rung, next_due = :nextDue WHERE id = :id")
    suspend fun updateSchedule(id: String, rung: Int, nextDue: String)

    /** Start Day 0. Does nothing to a topic that is already activated or is archived. */
    @Query(
        """UPDATE topics SET activated_on = :activatedOn, rung = :rung, next_due = :nextDue
        WHERE id = :id AND activated_on IS NULL AND archived_at IS NULL"""
    )
    suspend fun activate(id: String, activatedOn: String, rung: Int, nextDue: String): Int

    @Query("UPDATE topics SET archived_at = :archivedAt WHERE id = :id")
    suspend fun setArchivedAt(id: String, archivedAt: Long?)

    @Query("DELETE FROM topics WHERE id = :id")
    suspend fun deleteById(id: String): Int

    @Query("DELETE FROM topics")
    suspend fun deleteAll()
}

@Dao
interface ReviewDao {
    @Insert
    suspend fun insert(review: ReviewEntity)

    @Query("DELETE FROM reviews WHERE id = :id")
    suspend fun deleteById(id: String): Int

    @Query("SELECT * FROM reviews WHERE id = :id")
    suspend fun getById(id: String): ReviewEntity?

    @Query("SELECT * FROM reviews WHERE topic_id = :topicId ORDER BY done_at DESC")
    fun observeForTopic(topicId: String): Flow<List<ReviewEntity>>

    @Query("SELECT COUNT(*) FROM reviews WHERE action = 'DONE' AND done_at >= :from AND done_at < :until")
    suspend fun countDone(from: Long, until: Long): Int

    @Query("SELECT * FROM reviews")
    fun observeAll(): Flow<List<ReviewEntity>>

    @Query("SELECT * FROM reviews")
    suspend fun getAll(): List<ReviewEntity>

    @Query("DELETE FROM reviews")
    suspend fun deleteAll()
}

@Dao
interface DailyStatDao {
    @Query("SELECT * FROM daily_stats WHERE date = :date")
    suspend fun get(date: String): DailyStatEntity?

    @Query("SELECT * FROM daily_stats WHERE date < :date ORDER BY date DESC LIMIT 1")
    suspend fun latestBefore(date: String): DailyStatEntity?

    @Query("SELECT * FROM daily_stats WHERE date BETWEEN :from AND :to ORDER BY date")
    fun observeRange(from: String, to: String): Flow<List<DailyStatEntity>>

    @Query("SELECT * FROM daily_stats")
    suspend fun getAll(): List<DailyStatEntity>

    @Upsert
    suspend fun upsert(stat: DailyStatEntity)

    @Query("DELETE FROM daily_stats")
    suspend fun deleteAll()
}

@Dao
interface SettingDao {
    @Query("SELECT value FROM settings WHERE `key` = :key")
    fun observe(key: String): Flow<String?>

    @Query("SELECT value FROM settings WHERE `key` = :key")
    suspend fun get(key: String): String?

    @Query("SELECT * FROM settings")
    suspend fun getAll(): List<SettingEntity>

    @Upsert
    suspend fun put(setting: SettingEntity)

    @Query("DELETE FROM settings")
    suspend fun deleteAll()
}
