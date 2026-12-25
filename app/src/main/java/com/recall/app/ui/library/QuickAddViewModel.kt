package com.recall.app.ui.library

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.recall.app.data.InvalidReason
import com.recall.app.data.QuickAddResult
import com.recall.app.data.Repository
import com.recall.app.data.SystemEntity
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** [added] counts the readings saved since the dialog was opened. */
data class QuickAddState(val added: Int = 0, val error: InvalidReason? = null)

class QuickAddViewModel(private val repository: Repository) : ViewModel() {

    private val mutableState = MutableStateFlow(QuickAddState())
    val state: StateFlow<QuickAddState> = mutableState.asStateFlow()

    val systems: StateFlow<List<SystemEntity>> = repository.observeSystems()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    fun reset() {
        mutableState.value = QuickAddState()
    }

    fun add(lines: List<String>, systemId: String?) {
        if (lines.all { it.isBlank() }) return
        viewModelScope.launch {
            when (val result = repository.createQuickTopics(lines, systemId)) {
                is QuickAddResult.Added ->
                    mutableState.update { QuickAddState(added = it.added + result.ids.size) }
                is QuickAddResult.Invalid ->
                    mutableState.update { it.copy(error = result.reason) }
            }
        }
    }

    companion object {
        fun factory(repository: Repository): ViewModelProvider.Factory = viewModelFactory {
            initializer { QuickAddViewModel(repository) }
        }
    }
}
