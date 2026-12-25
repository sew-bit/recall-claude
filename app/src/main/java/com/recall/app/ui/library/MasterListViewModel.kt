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
import com.recall.app.data.TopicEntity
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
    val systemId: String? = null, // null is Untagged
    /** Everything already in the system, in the order it was added. */
    val topics: List<TopicEntity> = emptyList()
)

class MasterListViewModel(
    private val repository: Repository,
    private val savedState: SavedStateHandle
) : ViewModel() {

    private val selected = MutableStateFlow(
        savedState.get<String>(KEY_SYSTEM) ?: savedState.get<String>(Args.SYSTEM_ID)
    )

    val state: StateFlow<MasterListState> =
        combine(repository.observeLibrary(), selected) { snapshot, id ->
            val systemId = id?.takeIf { wanted -> snapshot.systems.any { it.id == wanted } }
            MasterListState(
                loading = false,
                systems = snapshot.systems,
                systemId = systemId,
                topics = snapshot.topics.filter { it.systemId == systemId }
                    .sortedBy { it.createdAt }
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

    fun select(systemId: String?) {
        savedState[KEY_SYSTEM] = systemId
        selected.value = systemId
        message = null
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
                when (val result = repository.importMasterList(state.value.systemId, text)) {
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
        private const val KEY_SYSTEM = "masterSystem"
        private const val KEY_TEXT = "masterText"

        fun factory(repository: Repository): ViewModelProvider.Factory = viewModelFactory {
            initializer { MasterListViewModel(repository, createSavedStateHandle()) }
        }
    }
}
