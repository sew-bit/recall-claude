package com.recall.app.ui.library

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.recall.app.data.ActionResult
import com.recall.app.data.LastReading
import com.recall.app.data.Repository
import com.recall.app.data.TopicDetail
import com.recall.app.data.TopicDraft
import com.recall.app.scheduler.ReviewAction
import com.recall.app.scheduler.Scheduler
import com.recall.app.scheduler.Snooze
import com.recall.app.ui.Args
import com.recall.app.ui.today.PendingUndo
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class HistoryRow(val date: LocalDate, val rung: Int?, val action: ReviewAction)

data class SubtopicRow(
    val id: String,
    val title: String,
    val rung: Int,
    val draft: Boolean,
    val archived: Boolean,
    val started: Boolean = false
)

sealed interface DetailUiState {
    data object Loading : DetailUiState
    data object Gone : DetailUiState
    data class Content(
        val id: String,
        val title: String,
        val systemName: String?,
        val rung: Int,
        val draft: Boolean,
        val archived: Boolean,
        val nextDue: LocalDate?, // null for a Draft
        val daysOverdue: Long,
        val lapses: Int,
        val history: List<HistoryRow>,
        val canReview: Boolean,
        val parentId: String? = null, // set when this is a subtopic
        val parentTitle: String? = null,
        val subtopics: List<SubtopicRow> = emptyList(),
        val quick: Boolean = false,
        /** The day reading began, while it is still unfinished. */
        val startedOn: LocalDate? = null,
        /** True if a part added now takes over this topic's stage and dates. */
        val partsInherit: Boolean = false,
        /** Set while the latest Pass, Hold, Lapse or Snooze can still be taken back. */
        val lastReading: LastReading? = null
    ) : DetailUiState
}

class TopicDetailViewModel(
    private val repository: Repository,
    savedState: SavedStateHandle
) : ViewModel() {

    private val topicId: String = savedState.get<String>(Args.TOPIC_ID).orEmpty()
    private val today = MutableStateFlow(LocalDate.now())

    val uiState: StateFlow<DetailUiState> = combine(
        repository.observeDetail(topicId),
        today,
        repository.observeLastReading(topicId)
    ) { detail, date, last ->
        detail?.toContent(date)?.copy(lastReading = last) ?: DetailUiState.Gone
    }
        .flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), DetailUiState.Loading)

    private val busyState = MutableStateFlow(false)
    val busy: StateFlow<Boolean> = busyState.asStateFlow()

    private val undoState = MutableStateFlow<PendingUndo?>(null)
    val pendingUndo: StateFlow<PendingUndo?> = undoState.asStateFlow()
    private var undoTimer: Job? = null

    /** Set by the screen from the accessibility timeout setting. */
    var undoWindowMs: Long = 5_000L

    /** Call on every resume so due status follows the calendar day. */
    fun refreshDay() {
        val date = LocalDate.now()
        today.value = date
        viewModelScope.launch { repository.openDay(date) }
    }

    fun pass(title: String) = act(title) { repository.markDone(topicId) }

    fun lapse(title: String) = act(title) { repository.reset(topicId) }

    fun hold(title: String) = act(title) { repository.hold(topicId) }

    fun startReading() {
        viewModelScope.launch { repository.startReading(topicId) }
    }

    fun stopReading() {
        viewModelScope.launch { repository.stopReading(topicId) }
    }

    fun startSubtopicReading(id: String) {
        viewModelScope.launch { repository.startReading(id) }
    }

    fun snooze(title: String, by: Snooze) = act(title) { repository.snooze(topicId, by) }

    fun archive(title: String) = act(title) { repository.archive(topicId) }

    fun startDay0() {
        clearUndo()
        viewModelScope.launch { repository.startDay0(topicId) }
    }

    /** Adds a Draft under this topic. */
    fun addSubtopic(title: String) {
        if (title.isBlank()) return
        viewModelScope.launch {
            repository.createTopic(TopicDraft(title, systemId = null, parentId = topicId))
        }
    }

    fun startSubtopic(id: String) {
        viewModelScope.launch { repository.startDay0(id) }
    }

    fun unarchive() {
        clearUndo()
        viewModelScope.launch { repository.unarchive(topicId) }
    }

    fun delete() {
        clearUndo()
        viewModelScope.launch { repository.deleteTopic(topicId) }
    }

    fun undo() {
        val pending = undoState.value ?: return
        clearUndo()
        viewModelScope.launch { repository.undo(pending.token) }
    }

    /** The lasting Undo, for after the snackbar has gone. */
    fun undoLastReading() {
        clearUndo()
        viewModelScope.launch { repository.undoLastReading(topicId) }
    }

    /** One action at a time, as on Today. */
    private fun act(title: String, action: suspend () -> ActionResult) {
        if (!busyState.compareAndSet(expect = false, update = true)) return
        viewModelScope.launch {
            try {
                val result = action()
                if (result is ActionResult.Success) {
                    undoTimer?.cancel()
                    undoState.value = PendingUndo(result.undo, title)
                    undoTimer = viewModelScope.launch {
                        delay(undoWindowMs)
                        undoState.value = null
                    }
                }
            } finally {
                busyState.value = false
            }
        }
    }

    private fun clearUndo() {
        undoTimer?.cancel()
        undoState.value = null
    }

    private fun TopicDetail.toContent(date: LocalDate): DetailUiState.Content {
        val zone = ZoneId.systemDefault()
        // A split topic keeps its dates for its parts, but shows and reviews none itself.
        val split = subtopics.isNotEmpty()
        val item = if (split) null else topic.toSchedItem()
        val firstPart = subtopics.minOfOrNull { it.createdAt }
        return DetailUiState.Content(
            id = topic.id,
            title = topic.title,
            systemName = systemName,
            rung = topic.rung,
            draft = topic.isDraft,
            archived = topic.archivedAt != null,
            nextDue = item?.nextDue,
            daysOverdue = item?.let { ChronoUnit.DAYS.between(it.lateSince, date) } ?: 0,
            startedOn = if (!split && topic.isStarted) {
                topic.startedOn?.let(LocalDate::parse)
            } else {
                null
            },
            partsInherit = (topic.activatedOn != null || topic.startedOn != null) &&
                (firstPart == null || Scheduler.localDate(Instant.ofEpochMilli(firstPart), zone) == date),
            lapses = reviews.count { it.action == ReviewAction.RESET },
            history = reviews.map {
                HistoryRow(
                    date = Instant.ofEpochMilli(it.doneAt).atZone(zone).toLocalDate(),
                    rung = it.fromRung,
                    action = it.action
                )
            },
            canReview = item != null && Scheduler.isSchedulable(item) && !item.nextDue.isAfter(date),
            parentId = parent?.id,
            parentTitle = parent?.title,
            subtopics = subtopics.map {
                SubtopicRow(
                    it.id, it.title, it.rung, it.isDraft, it.archivedAt != null, it.isStarted
                )
            },
            quick = topic.isQuick
        )
    }

    companion object {
        fun factory(repository: Repository): ViewModelProvider.Factory = viewModelFactory {
            initializer { TopicDetailViewModel(repository, createSavedStateHandle()) }
        }
    }
}
