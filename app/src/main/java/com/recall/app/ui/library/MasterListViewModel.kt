package com.recall.app.ui.library

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.recall.app.data.InvalidReason
import com.recall.app.data.MasterImportResult
import com.recall.app.data.Repository
import com.recall.app.data.SaveResult
import com.recall.app.data.SystemEntity
import com.recall.app.ui.Args
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class MasterListState(
    val loading: Boolean = true,
    val systems: List<SystemEntity> = emptyList(),
    /** The selected chip: null is All, [MasterListViewModel.UNTAGGED] is Untagged. */
    val chip: String? = null,
    val query: String = "",
    val groups: List<LibraryGroup> = emptyList(),
    val total: Int = 0,
    /** Titles already in the system that pasted lines would go to. */
    val targetTitles: List<String> = emptyList()
) {
    /** Where pasted lines go. All and Untagged both mean no system. */
    val targetSystemId: String? get() = chip?.takeIf { it != MasterListViewModel.UNTAGGED }
}

/** Every topic, whatever its state, and the place to paste new ones. */
class MasterListViewModel(
    private val repository: Repository,
    private val savedState: SavedStateHandle
) : ViewModel() {

    private val selected = MutableStateFlow(
        savedState.get<String>(KEY_CHIP) ?: savedState.get<String>(Args.SYSTEM_ID)
    )
    private val search = MutableStateFlow("")

    val state: StateFlow<MasterListState> =
        combine(repository.observeLibrary(), selected, search) { snapshot, wanted, query ->
            val chip = wanted?.takeIf { id ->
                id == UNTAGGED || snapshot.systems.any { it.id == id }
            }
            val all = LibraryIndex.master(snapshot.systems, snapshot.topics, query)
            val target = chip?.takeIf { it != UNTAGGED }
            MasterListState(
                loading = false,
                systems = snapshot.systems,
                chip = chip,
                query = query,
                groups = when (chip) {
                    null -> all
                    UNTAGGED -> all.filter { it.systemId == null }
                    else -> all.filter { it.systemId == chip }
                },
                total = snapshot.topics.size,
                targetTitles = snapshot.topics.filter { it.systemId == target }.map { it.title }
            )
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), MasterListState())

    // Compose state rather than a flow, so the cursor stays put while typing.
    private var textState by mutableStateOf(savedState.get<String>(KEY_TEXT).orEmpty())
    var text: String
        get() = textState
        set(value) {
            textState = value
            savedState[KEY_TEXT] = value
            message = null
        }

    /** What the last import did, or why it failed. */
    var message by mutableStateOf<String?>(null)
        private set

    private var importing = false

    fun select(chip: String?) {
        savedState[KEY_CHIP] = chip
        selected.value = chip
        message = null
    }

    fun setQuery(query: String) {
        search.value = query
    }

    fun startReading(topicId: String) {
        viewModelScope.launch { repository.startReading(topicId) }
    }

    fun startDay0(topicId: String) {
        viewModelScope.launch { repository.startDay0(topicId) }
    }

    fun createSystem(name: String) {
        viewModelScope.launch {
            when (val result = repository.createSystem(name)) {
                is SaveResult.Saved -> select(result.id)
                is SaveResult.Invalid -> message =
                    if (result.reason == InvalidReason.DUPLICATE_NAME) {
                        "A system with this name already exists."
                    } else {
                        "Enter a system name."
                    }
            }
        }
    }

    fun import() {
        if (importing || text.isBlank()) return
        importing = true
        viewModelScope.launch {
            try {
                when (val result = repository.importMasterList(state.value.targetSystemId, text)) {
                    is MasterImportResult.Imported -> {
                        text = ""
                        message = "Added ${result.added} · Skipped ${result.skipped}"
                    }
                    is MasterImportResult.Invalid -> message = "Choose a system again."
                }
            } finally {
                importing = false
            }
        }
    }

    companion object {
        const val UNTAGGED = "untagged"
        private const val KEY_CHIP = "masterChip"
        private const val KEY_TEXT = "masterText"

        fun factory(repository: Repository): ViewModelProvider.Factory = viewModelFactory {
            initializer { MasterListViewModel(repository, createSavedStateHandle()) }
        }
    }
}
