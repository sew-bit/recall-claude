package com.recall.app.ui.library

import com.recall.app.data.SystemEntity
import com.recall.app.data.TopicEntity

/** Which filter chip is selected. [key] is what survives process death. */
sealed class LibraryFilter(val key: String) {
    data object All : LibraryFilter("all")
    data object Drafts : LibraryFilter("drafts")
    data class BySystem(val systemId: String) : LibraryFilter(PREFIX + systemId)

    companion object {
        private const val PREFIX = "system:"

        fun fromKey(key: String): LibraryFilter = when {
            key == Drafts.key -> Drafts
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
    val nextDue: String? = null // null for a Draft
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
     * left out. All and the system filters include Drafts, marked as such.
     */
    fun groups(
        filter: LibraryFilter,
        systems: List<SystemEntity>,
        topics: List<TopicEntity>
    ): List<LibraryGroup> {
        val shown = topics.filter { topic ->
            topic.archivedAt == null && when (filter) {
                LibraryFilter.All -> true
                LibraryFilter.Drafts -> topic.isDraft
                is LibraryFilter.BySystem -> topic.systemId == filter.systemId
            }
        }
        val bySystem = shown.groupBy { it.systemId }
        val ordered = systems.sortedBy { it.sortOrder }.map { it.id to it.name } +
            (null to UNTAGGED)
        return ordered.mapNotNull { (id, name) ->
            bySystem[id]?.let { members ->
                LibraryGroup(id, name, members.map { row(it, systems) }.sortedWith(BY_TITLE))
            }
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
        return topics.filter { it.title.contains(needle, ignoreCase = true) }
            .map { row(it, systems) }
            .sortedWith(BY_TITLE)
    }

    fun archived(systems: List<SystemEntity>, topics: List<TopicEntity>): List<LibraryRow> =
        topics.filter { it.archivedAt != null }
            .sortedByDescending { it.archivedAt }
            .map { row(it, systems) }

    private fun row(topic: TopicEntity, systems: List<SystemEntity>) = LibraryRow(
        id = topic.id,
        title = topic.title,
        systemName = systems.firstOrNull { it.id == topic.systemId }?.name,
        rung = topic.rung,
        draft = topic.isDraft,
        archived = topic.archivedAt != null,
        nextDue = topic.nextDue
    )
}
