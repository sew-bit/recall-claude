package com.recall.app.ui.library

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.recall.app.data.DeleteResult
import com.recall.app.data.InvalidReason
import com.recall.app.data.Repository
import com.recall.app.data.SaveResult
import com.recall.app.data.SystemEntity
import com.recall.app.data.TopicDraft
import com.recall.app.ui.Args
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class LibraryView { ROOT, ARCHIVED }

data class LibraryUiState(
    val view: LibraryView = LibraryView.ROOT,
    val loading: Boolean = true,
    val query: String = "",
    val filter: LibraryFilter = LibraryFilter.All,
    val systems: List<SystemEntity> = emptyList(),
    val groups: List<LibraryGroup> = emptyList(),
    val results: List<LibraryRow> = emptyList(), // search
    val archived: List<LibraryRow> = emptyList()
)

data class TopicFormState(
    val topicId: String? = null,
    val draft: TopicDraft = TopicDraft("", null),
    val systems: List<SystemEntity> = emptyList(),
    /** True while the topic being added or edited has not had its Day 0. */
    val canStart: Boolean = false,
    /** True if it could be started as a reading. */
    val canRead: Boolean = false,
    /** Set when editing a subtopic; its system follows the parent. */
    val parentTitle: String? = null,
    /** Only a topic outside any group can be a Quick reading. */
    val canBeQuick: Boolean = true,
    val loaded: Boolean = false,
    val error: InvalidReason? = null,
    val deleteBlocked: DeleteResult.Blocked? = null,
    val finished: Boolean = false
)

class LibraryViewModel(
    private val repository: Repository,
    private val savedState: SavedStateHandle
) : ViewModel() {

    private val view: LibraryView = savedState.get<String>(Args.VIEW)
        ?.let { name -> LibraryView.values().firstOrNull { it.name == name } }
        ?: LibraryView.ROOT

    val uiState: StateFlow<LibraryUiState> = combine(
        repository.observeLibrary(),
        savedState.getStateFlow(KEY_QUERY, ""),
        savedState.getStateFlow(KEY_FILTER, LibraryFilter.All.key)
    ) { snapshot, query, filterKey ->
        val systems = snapshot.systems
        val filter = LibraryIndex.resolve(LibraryFilter.fromKey(filterKey), systems)
        LibraryUiState(
            view = view,
            loading = false,
            query = query,
            filter = filter,
            systems = systems,
            groups = LibraryIndex.groups(filter, systems, snapshot.topics),
            results = LibraryIndex.search(query, systems, snapshot.topics),
            archived = LibraryIndex.archived(systems, snapshot.topics)
        )
    }
        .flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), LibraryUiState(view = view))

    private val editId: String? = savedState.get<String>(Args.TOPIC_ID)
    private val formState = MutableStateFlow(TopicFormState(topicId = editId))
    val form: StateFlow<TopicFormState> = formState.asStateFlow()

    private var saving = false

    init {
        // Only the Library route carries a view argument; without it this is the Add/Edit route.
        if (!savedState.contains(Args.VIEW)) loadForm()
    }

    fun setQuery(query: String) {
        savedState[KEY_QUERY] = query
    }

    fun setFilter(filter: LibraryFilter) {
        savedState[KEY_FILTER] = filter.key
    }

    fun startReading(topicId: String) {
        viewModelScope.launch { repository.startReading(topicId) }
    }

    /** One tap from a started row. The repository ignores a second tap. */
    fun startDay0(topicId: String) {
        viewModelScope.launch { repository.startDay0(topicId) }
    }

    fun updateDraft(draft: TopicDraft) {
        formState.update { it.copy(draft = draft, error = null) }
    }

    fun createSystemInline(name: String) {
        viewModelScope.launch {
            when (val result = repository.createSystem(name)) {
                is SaveResult.Saved -> updateDraft(formState.value.draft.copy(systemId = result.id))
                is SaveResult.Invalid -> formState.update { it.copy(error = result.reason) }
            }
        }
    }

    fun save(startDay0: Boolean, startReading: Boolean = false) {
        val current = formState.value
        if (!current.loaded || saving || current.finished) return
        saving = true
        viewModelScope.launch {
            val result = if (editId == null) {
                repository.createTopic(current.draft, startDay0, startReading)
            } else {
                repository.updateTopic(editId, current.draft, startDay0)
                    .also { if (startReading) repository.startReading(editId) }
            }
            when (result) {
                is SaveResult.Saved -> formState.update { it.copy(finished = true) }
                is SaveResult.Invalid -> formState.update { it.copy(error = result.reason) }
            }
            saving = false
        }
    }

    fun deleteSystem(systemId: String) {
        viewModelScope.launch {
            val result = repository.deleteSystem(systemId)
            if (result is DeleteResult.Blocked) {
                formState.update { it.copy(deleteBlocked = result) }
            }
        }
    }

    fun clearDeleteBlocked() {
        formState.update { it.copy(deleteBlocked = null) }
    }

    private fun loadForm() {
        viewModelScope.launch {
            val existing = editId?.let { repository.getTopic(it) }
            if (editId != null && existing == null) {
                formState.update { it.copy(finished = true) }
                return@launch
            }
            val parentTitle = existing?.parentId?.let { repository.getTopic(it)?.title }
            val container = editId?.let { repository.hasSubtopics(it) } == true
            val draft = if (existing != null) {
                TopicDraft(existing.title, existing.systemId, existing.parentId, existing.isQuick)
            } else {
                TopicDraft("", savedState.get<String>(Args.SYSTEM_ID))
            }
            formState.update {
                it.copy(
                    draft = draft,
                    parentTitle = parentTitle,
                    canStart = existing == null ||
                        (existing.isDraft && existing.archivedAt == null && !container),
                    canRead = existing == null ||
                        (existing.isDraft && !existing.isStarted &&
                            existing.archivedAt == null && !container),
                    canBeQuick = existing?.parentId == null && !container,
                    loaded = true
                )
            }
            repository.observeSystems().collect { systems ->
                formState.update { it.copy(systems = systems) }
            }
        }
    }

    companion object {
        private const val KEY_QUERY = "query"
        private const val KEY_FILTER = "filter"

        fun factory(repository: Repository): ViewModelProvider.Factory = viewModelFactory {
            initializer { LibraryViewModel(repository, createSavedStateHandle()) }
        }
    }
}
