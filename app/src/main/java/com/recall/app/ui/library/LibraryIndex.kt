package com.recall.app.ui.library

import com.recall.app.data.SystemEntity
import com.recall.app.data.TopicEntity

/** Which filter chip is selected. [key] is what survives process death. */
sealed class LibraryFilter(val key: String) {
    data object All : LibraryFilter("all")
    data object Drafts : LibraryFilter("drafts")
    data object Quick : LibraryFilter("quick")
    data class BySystem(val systemId: String) : LibraryFilter(PREFIX + systemId)

    companion object {
        private const val PREFIX = "system:"

        fun fromKey(key: String): LibraryFilter = when {
            key == Drafts.key -> Drafts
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
    /** Above zero, this is a container: it has no dates of its own. */
    val subtopicCount: Int = 0
)

/** [systemId] is null for the Untagged group. */
data class LibraryGroup(val systemId: String?, val name: String, val rows: List<LibraryRow>)

/** Pure grouping, filtering and search for the Library. */
object LibraryIndex {
    const val UNTAGGED = "Untagged"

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
     * left out. All and the system filters include Drafts, marked as such. A subtopic sits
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
                LibraryFilter.Drafts -> topic.isDraft && topic.id !in counts
                LibraryFilter.Quick -> topic.isQuick
                is LibraryFilter.BySystem -> topic.systemId == filter.systemId
            }
        }
        val bySystem = shown.groupBy { it.systemId }
        val ordered = systems.sortedBy { it.sortOrder }.map { it.id to it.name } +
            (null to UNTAGGED)
        val titles = titles(topics)
        return ordered.mapNotNull { (id, name) ->
            bySystem[id]?.let { members ->
                LibraryGroup(id, name, nest(members.map { row(it, systems, titles, counts) }))
            }
        }
    }

    private fun nest(rows: List<LibraryRow>): List<LibraryRow> {
        val listed = rows.mapTo(HashSet()) { it.id }
        val (children, others) = rows.partition { it.parentId in listed }
        val byParent = children.groupBy { it.parentId }
        return others.sortedWith(BY_TITLE).flatMap { top ->
            listOf(top) + byParent[top.id].orEmpty().sortedWith(BY_TITLE)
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
        subtopicCount = counts[topic.id] ?: 0
    )
}
