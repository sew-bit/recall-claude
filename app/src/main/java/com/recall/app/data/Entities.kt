package com.recall.app.data

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import com.recall.app.scheduler.ReviewAction
import com.recall.app.scheduler.SchedItem
import java.time.LocalDate

// Room cannot declare CHECK constraints; Repository enforces them.

@Entity(tableName = "systems", indices = [Index(value = ["name"], unique = true)])
data class SystemEntity(
    @PrimaryKey val id: String,
    val name: String,
    @ColumnInfo(name = "sort_order") val sortOrder: Int
)

/**
 * Three states: not started (only in the Master list), started (being read: [startedOn]), and
 * on the ladder ([activatedOn] and [nextDue], always both or neither).
 */
@Entity(
    tableName = "topics",
    foreignKeys = [
        ForeignKey(
            entity = SystemEntity::class,
            parentColumns = ["id"],
            childColumns = ["system_id"],
            onDelete = ForeignKey.RESTRICT
        ),
        ForeignKey(
            entity = TopicEntity::class,
            parentColumns = ["id"],
            childColumns = ["parent_id"],
            onDelete = ForeignKey.SET_NULL
        )
    ],
    indices = [Index("next_due"), Index("system_id"), Index("parent_id")]
)
data class TopicEntity(
    @PrimaryKey val id: String,
    val title: String,
    @ColumnInfo(name = "system_id") val systemId: String?,
    /** Not shown in the app. Kept so backups made before drafts existed lose nothing. */
    val note: String?,
    @ColumnInfo(defaultValue = "1") val rung: Int,
    @ColumnInfo(name = "next_due") val nextDue: String?,
    @ColumnInfo(name = "activated_on") val activatedOn: String?,
    @ColumnInfo(name = "archived_at") val archivedAt: Long?,
    @ColumnInfo(name = "created_at") val createdAt: Long,
    /** Set for a subtopic. One level only; a subtopic has its own schedule. */
    @ColumnInfo(name = "parent_id") val parentId: String? = null,
    /** A short reading. Never a parent or a subtopic; same ladder as any topic. */
    @ColumnInfo(name = "is_quick", defaultValue = "0") val isQuick: Boolean = false,
    /** The day reading began. Null if it never did. */
    @ColumnInfo(name = "started_on") val startedOn: String? = null,
    /** A postponed started topic stays off the bottom line until this day. */
    @ColumnInfo(name = "postponed_until") val postponedUntil: String? = null,
    /** While snoozed: the date it first fell due, so the delay is still counted. */
    @ColumnInfo(name = "due_anchor") val dueAnchor: String? = null
) {
    /** Not on the ladder yet, whether or not reading has begun. */
    val isDraft: Boolean get() = activatedOn == null

    /** Being read, Day 0 not finished. */
    val isStarted: Boolean get() = activatedOn == null && startedOn != null

    /** Null for a Draft: it has no schedule, so it never reaches the scheduler. */
    fun toSchedItem(): SchedItem? {
        if (isDraft) return null
        val due = nextDue ?: return null
        val date = LocalDate.parse(due)
        return SchedItem(
            id, rung, date, archivedAt != null, createdAt,
            lateSince = dueAnchor?.let(LocalDate::parse) ?: date
        )
    }
}

@Entity(
    tableName = "reviews",
    foreignKeys = [
        ForeignKey(
            entity = TopicEntity::class,
            parentColumns = ["id"],
            childColumns = ["topic_id"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index("topic_id"), Index("done_at")]
)
data class ReviewEntity(
    @PrimaryKey val id: String,
    @ColumnInfo(name = "topic_id") val topicId: String,
    val action: ReviewAction,
    @ColumnInfo(name = "from_rung") val fromRung: Int?,
    @ColumnInfo(name = "due_date") val dueDate: String,
    @ColumnInfo(name = "done_at") val doneAt: Long
)

enum class ReadingAction { PASS, HOLD, LAPSE, SNOOZE }

/** What the latest reading action on a topic changed, so it can be taken back later. */
@Entity(
    tableName = "reading_undo",
    foreignKeys = [
        ForeignKey(
            entity = TopicEntity::class,
            parentColumns = ["id"],
            childColumns = ["topic_id"],
            onDelete = ForeignKey.CASCADE
        )
    ]
)
data class ReadingUndoEntity(
    @PrimaryKey @ColumnInfo(name = "topic_id") val topicId: String,
    val action: ReadingAction,
    /** The history row the action added. Null for Snooze, which adds none. */
    @ColumnInfo(name = "review_id") val reviewId: String?,
    @ColumnInfo(name = "before_rung") val beforeRung: Int,
    @ColumnInfo(name = "before_due") val beforeDue: String,
    @ColumnInfo(name = "after_rung") val afterRung: Int,
    @ColumnInfo(name = "after_due") val afterDue: String,
    @ColumnInfo(name = "acted_at") val actedAt: Long
)

@Entity(tableName = "daily_stats")
data class DailyStatEntity(
    @PrimaryKey val date: String,
    val planned: Int,
    val done: Int,
    @ColumnInfo(name = "overdue_end") val overdueEnd: Int,
    @ColumnInfo(name = "new_started") val newStarted: Int
)

@Entity(tableName = "settings")
data class SettingEntity(
    @PrimaryKey val key: String,
    val value: String
)

data class RefCounts(val active: Int, val archived: Int)

data class ParentTitle(val id: String, val title: String)
