package com.recall.app.ui.library

import com.recall.app.data.SystemEntity
import com.recall.app.data.TopicEntity
import java.time.LocalDate
import java.time.temporal.ChronoUnit

/** Which filter chip is selected. [key] is what survives process death. */
sealed class LibraryFilter(val key: String) {
    data object All : LibraryFilter("all")
    data object Started : LibraryFilter("started")
    /** Not started: no reading yet. */
    data object Drafts : LibraryFilter("drafts")
    data object Quick : LibraryFilter("quick")
    data class BySystem(val systemId: String) : LibraryFilter(PREFIX + systemId)

    companion object {
        private const val PREFIX = "system:"

        fun fromKey(key: String): LibraryFilter = when {
            key == Drafts.key -> Drafts
            key == Started.key -> Started
            key == Quick.key -> Quick
            key.startsWith(PREFIX) -> BySystem(key.removePrefix(PREFIX))
            else -> All
        }
    }
}

data class LibraryRow(
    val id: String,
    val title: String,
    val systemName: String?,
    val rung: Int,
    val draft: Boolean,
    val archived: Boolean,
    val parentId: String? = null,
    /** Named on the row only when the parent is not the row just above. */
    val parentTitle: String? = null,
    /** Listed directly under its parent. */
    val nested: Boolean = false,
    val quick: Boolean = false,
    /** Above zero, this is a split topic: its parts are reviewed, not itself. */
    val subtopicCount: Int = 0,
    val started: Boolean = false,
    val nextDue: LocalDate? = null,
    /** The date it first fell due: earlier than [nextDue] only while snoozed. */
    val lateSince: LocalDate? = null
)

/** [systemId] is null for the Untagged group. */
data class LibraryGroup(val systemId: String?, val name: String, val rows: List<LibraryRow>)

/** Pure grouping, filtering and search for the Library. */
object LibraryIndex {
    const val UNTAGGED = "Untagged"

    /** "Overdue 4d", "Due now" or "In 19d". Null for a topic that is not on the ladder. */
    fun dueText(row: LibraryRow, today: LocalDate): String? {
        val due = row.nextDue ?: return null
        if (due > today) return "In ${ChronoUnit.DAYS.between(today, due)}d"
        val late = ChronoUnit.DAYS.between(row.lateSince ?: due, today)
        return if (late > 0) "Overdue ${late}d" else "Due now"
    }

    private val BY_TITLE = compareBy<LibraryRow, String>(String.CASE_INSENSITIVE_ORDER) { it.title }

    /** A filter for a system that no longer exists falls back to All. */
    fun resolve(filter: LibraryFilter, systems: List<SystemEntity>): LibraryFilter =
        if (filter is LibraryFilter.BySystem && systems.none { it.id == filter.systemId }) {
            LibraryFilter.All
        } else {
            filter
        }

    /**
     * Unarchived topics under their system, in system order, Untagged last. Empty groups are
     * left out. All and the system filters include topics of every state. A subtopic sits
     * under its parent when both are listed; otherwise it stands alone and names its parent.
     */
    fun groups(
        filter: LibraryFilter,
        systems: List<SystemEntity>,
        topics: List<TopicEntity>
    ): List<LibraryGroup> {
        val counts = subtopicCounts(topics)
        val shown = topics.filter { topic ->
            topic.archivedAt == null && when (filter) {
                LibraryFilter.All -> true
                LibraryFilter.Drafts ->
                    topic.isDraft && !topic.isStarted && topic.id !in counts
                LibraryFilter.Started -> topic.isStarted && topic.id !in counts
                LibraryFilter.Quick -> topic.isQuick
                is LibraryFilter.BySystem -> topic.systemId == filter.systemId
            }
        }
        return grouped(shown, systems, topics, BY_TITLE)
    }

    /**
     * The Master list: every topic there is, archived ones too, under its system in the order
     * it was added. [query] narrows by title.
     */
    fun master(
        systems: List<SystemEntity>,
        topics: List<TopicEntity>,
        query: String = ""
    ): List<LibraryGroup> {
        val needle = query.trim()
        val shown = topics.filter { it.title.contains(needle, ignoreCase = true) }
            .sortedBy { it.createdAt }
        return grouped(shown, systems, topics, null)
    }

    /** [order] null keeps the order of [shown]. */
    private fun grouped(
        shown: List<TopicEntity>,
        systems: List<SystemEntity>,
        topics: List<TopicEntity>,
        order: Comparator<LibraryRow>?
    ): List<LibraryGroup> {
        val counts = subtopicCounts(topics)
        val bySystem = shown.groupBy { it.systemId }
        val ordered = systems.sortedBy { it.sortOrder }.map { it.id to it.name } +
            (null to UNTAGGED)
        val titles = titles(topics)
        return ordered.mapNotNull { (id, name) ->
            bySystem[id]?.let { members ->
                LibraryGroup(id, name, nest(members.map { row(it, systems, titles, counts) }, order))
            }
        }
    }

    private fun nest(rows: List<LibraryRow>, order: Comparator<LibraryRow>?): List<LibraryRow> {
        fun sort(list: List<LibraryRow>) = if (order == null) list else list.sortedWith(order)
        val listed = rows.mapTo(HashSet()) { it.id }
        val (children, others) = rows.partition { it.parentId in listed }
        val byParent = children.groupBy { it.parentId }
        return sort(others).flatMap { top ->
            listOf(top) + sort(byParent[top.id].orEmpty())
                .map { it.copy(parentTitle = null, nested = true) }
        }
    }

    /** Title search across everything, archived topics and Drafts included. */
    fun search(
        query: String,
        systems: List<SystemEntity>,
        topics: List<TopicEntity>
    ): List<LibraryRow> {
        val needle = query.trim()
        if (needle.isEmpty()) return emptyList()
        val titles = titles(topics)
        val counts = subtopicCounts(topics)
        return topics.filter { it.title.contains(needle, ignoreCase = true) }
            .map { row(it, systems, titles, counts) }
            .sortedWith(BY_TITLE)
    }

    fun archived(systems: List<SystemEntity>, topics: List<TopicEntity>): List<LibraryRow> {
        val titles = titles(topics)
        val counts = subtopicCounts(topics)
        return topics.filter { it.archivedAt != null }
            .sortedByDescending { it.archivedAt }
            .map { row(it, systems, titles, counts) }
    }

    private fun titles(topics: List<TopicEntity>) = topics.associate { it.id to it.title }

    private fun subtopicCounts(topics: List<TopicEntity>): Map<String, Int> =
        topics.mapNotNull { it.parentId }.groupingBy { it }.eachCount()

    private fun row(
        topic: TopicEntity,
        systems: List<SystemEntity>,
        titles: Map<String, String>,
        counts: Map<String, Int>
    ) = LibraryRow(
        id = topic.id,
        title = topic.title,
        systemName = systems.firstOrNull { it.id == topic.systemId }?.name,
        rung = topic.rung,
        draft = topic.isDraft,
        archived = topic.archivedAt != null,
        parentId = topic.parentId,
        parentTitle = topic.parentId?.let(titles::get),
        quick = topic.isQuick,
        subtopicCount = counts[topic.id] ?: 0,
        started = topic.isStarted,
        nextDue = topic.nextDue?.let(LocalDate::parse),
        lateSince = (topic.dueAnchor ?: topic.nextDue)?.let(LocalDate::parse)
    )
}
