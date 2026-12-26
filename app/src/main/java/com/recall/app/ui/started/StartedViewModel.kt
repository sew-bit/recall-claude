package com.recall.app.ui.started

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.recall.app.data.Repository
import com.recall.app.data.StartedTopic
import com.recall.app.scheduler.StartedRotation
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.temporal.ChronoUnit
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** What the bottom line shows. [current] is null when nothing is started or all are postponed. */
data class StartedLineState(
    val loaded: Boolean = false,
    val current: StartedTopic? = null,
    /** How many topics are started, postponed ones included. */
    val total: Int = 0,
    val daysOpen: Long = 0
)

fun startedLine(started: List<StartedTopic>, now: LocalDateTime): StartedLineState {
    val today: LocalDate = now.toLocalDate()
    val waiting = started.filter { it.postponedUntil == null || it.postponedUntil <= today }
    val current = StartedRotation.pick(waiting, now)
    return StartedLineState(
        loaded = true,
        current = current,
        total = started.size,
        daysOpen = current?.let { ChronoUnit.DAYS.between(it.startedOn, today) } ?: 0
    )
}

class StartedViewModel(private val repository: Repository) : ViewModel() {

    private val now = MutableStateFlow(LocalDateTime.now())

    val state: StateFlow<StartedLineState> =
        combine(repository.observeStarted(), now, ::startedLine)
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), StartedLineState())

    /** Re-reads the clock and returns how long until the line should move on. */
    fun tick(): Long {
        val time = LocalDateTime.now()
        now.value = time
        return StartedRotation.millisToNextSlot(time)
    }

    fun postpone(topicId: String) {
        viewModelScope.launch { repository.postponeReading(topicId) }
    }

    companion object {
        fun factory(repository: Repository): ViewModelProvider.Factory = viewModelFactory {
            initializer { StartedViewModel(repository) }
        }
    }
}
