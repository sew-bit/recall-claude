package com.recall.app.ui.today

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.recall.app.data.ActionResult
import com.recall.app.data.LastReading
import com.recall.app.data.Repository
import com.recall.app.data.TodaySnapshot
import com.recall.app.data.UndoToken
import com.recall.app.scheduler.ReviewAction
import com.recall.app.scheduler.Scheduler
import com.recall.app.scheduler.Snooze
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
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class TodayRow(
    val id: String,
    val title: String,
    val systemName: String?,
    val rung: Int,
    val dueDate: LocalDate,
    val daysOverdue: Long,
    val lastReviewed: LocalDate?,
    val lapses: Int,
    val parentTitle: String? = null,
    val quick: Boolean = false
)

data class TodayUiState(
    val loading: Boolean = true,
    val overdue: Int = 0,
    val dueNow: Int = 0,
    val remaining: Int = 0,
    val rows: List<TodayRow> = emptyList(),
    /** How many rows match the chip, before the daily cap. */
    val matching: Int = 0,
    /** One chip per system with something due; a null id is Untagged. */
    val systems: List<Pair<String?, String>> = emptyList(),
    /** The selected chip: null is All, [UNTAGGED_CHIP] is Untagged. */
    val filter: String? = null,
    val expanded: Boolean = false,
    val hasTopics: Boolean = false, // activated topics
    val hasDrafts: Boolean = false,
    val nextDue: LocalDate? = null,
    /** Today's latest reading action, while it can still be taken back. */
    val lastReading: LastReading? = null
)

const val UNTAGGED_CHIP = "untagged"

data class PendingUndo(val token: UndoToken, val title: String? = null)

class TodayViewModel(private val repository: Repository) : ViewModel() {

    private val date = MutableStateFlow(LocalDate.now())
    private val expanded = MutableStateFlow(false)

    private val filter = MutableStateFlow<String?>(null)

    /** All due calculations run on Dispatchers.Default (see flowOn). */
    val uiState: StateFlow<TodayUiState> =
        combine(
            date,
            repository.observeToday(),
            combine(expanded, filter) { open, chip -> open to chip },
            repository.observeLastReading()
        ) { day, snapshot, (open, chip), last ->
            val zone = ZoneId.systemDefault()
            assemble(day, snapshot, open, chip).copy(
                lastReading = last?.takeIf {
                    Scheduler.localDate(Instant.ofEpochMilli(it.actedAt), zone) == day
                }
            )
        }
            .flowOn(Dispatchers.Default)
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), TodayUiState())

    private val _busy = MutableStateFlow(false)
    val busy: StateFlow<Boolean> = _busy.asStateFlow()

    private val _pendingUndo = MutableStateFlow<PendingUndo?>(null)
    val pendingUndo: StateFlow<PendingUndo?> = _pendingUndo.asStateFlow()

    private var undoTimer: Job? = null

    /** Set by the screen from the accessibility timeout setting. */
    var undoWindowMs: Long = 5000L

    fun refreshDay() {
        viewModelScope.launch {
            val today = LocalDate.now()
            repository.openDay(today)
            date.value = today
        }
    }

    fun pass(row: TodayRow) = perform(row) { repository.markDone(row.id) }

    fun lapse(row: TodayRow) = perform(row) { repository.reset(row.id) }

    fun hold(row: TodayRow) = perform(row) { repository.hold(row.id) }

    fun setFilter(chip: String?) {
        filter.value = chip
    }

    fun snooze(row: TodayRow, by: Snooze) = perform(row) { repository.snooze(row.id, by) }

    fun archive(row: TodayRow) = perform(row) { repository.archive(row.id) }

    fun undo() {
        val token = _pendingUndo.value?.token ?: return
        undoTimer?.cancel()
        _pendingUndo.value = null
        viewModelScope.launch { repository.undo(token) }
    }

    /** The lasting Undo, for after the snackbar has gone. */
    fun undoLastReading() {
        val last = uiState.value.lastReading ?: return
        undoTimer?.cancel()
        _pendingUndo.value = null
        viewModelScope.launch { repository.undoLastReading(last.topicId) }
    }

    fun toggleExpanded() = expanded.update { !it }

    /** One action at a time. A late second tap is also rejected by the repository (not due). */
    private fun perform(row: TodayRow, action: suspend () -> ActionResult) {
        if (!_busy.compareAndSet(expect = false, update = true)) return
        viewModelScope.launch {
            try {
                val result = action()
                if (result is ActionResult.Success) {
                    undoTimer?.cancel()
                    _pendingUndo.value = PendingUndo(result.undo, row.title)
                    undoTimer = viewModelScope.launch {
                        delay(undoWindowMs)
                        _pendingUndo.value = null
                    }
                }
            } finally {
                _busy.value = false
            }
        }
    }

    private fun assemble(
        today: LocalDate,
        snapshot: TodaySnapshot,
        open: Boolean,
        chip: String?
    ): TodayUiState {
        val byId = snapshot.topics.associateBy { it.id }
        val systemNames = snapshot.systems.associate { it.id to it.name }
        val items = snapshot.topics.mapNotNull { it.toSchedItem() }
        val pending = Scheduler.ledger(items, today)
        val history = snapshot.reviews.groupBy { it.topicId }
        val zone = ZoneId.systemDefault()

        fun chipOf(id: String) = byId.getValue(id).systemId ?: UNTAGGED_CHIP
        val present = pending.mapTo(HashSet()) { chipOf(it.id) }
        val chips: List<Pair<String?, String>> =
            snapshot.systems.sortedBy { it.sortOrder }.filter { it.id in present }
                .map { it.id to it.name } +
                if (UNTAGGED_CHIP in present) listOf(UNTAGGED_CHIP to "Untagged") else emptyList()
        // A chip with nothing left falls back to All.
        val selected = chip?.takeIf { it in present }
        val matching = pending.filter { selected == null || chipOf(it.id) == selected }

        val rows = Scheduler.cap(matching, open).visible.map { item ->
            val topic = byId.getValue(item.id)
            val reviews = history[item.id].orEmpty()
            TodayRow(
                id = topic.id,
                title = topic.title,
                systemName = topic.systemId?.let(systemNames::get),
                rung = topic.rung,
                dueDate = item.nextDue,
                daysOverdue = ChronoUnit.DAYS.between(item.lateSince, today),
                lastReviewed = reviews.maxOfOrNull { it.doneAt }
                    ?.let { Scheduler.localDate(Instant.ofEpochMilli(it), zone) },
                lapses = reviews.count { it.action == ReviewAction.RESET },
                parentTitle = topic.parentId?.let(snapshot.parentTitles::get),
                quick = topic.isQuick
            )
        }

        return TodayUiState(
            loading = false,
            overdue = pending.count { it.lateSince < today },
            dueNow = pending.count { it.lateSince >= today },
            remaining = pending.size,
            rows = rows,
            matching = matching.size,
            systems = chips,
            filter = selected,
            expanded = open,
            hasTopics = snapshot.topics.any { it.archivedAt == null },
            hasDrafts = snapshot.hasDrafts,
            nextDue = items
                .filter { it.nextDue > today && Scheduler.isSchedulable(it) }
                .minOfOrNull { it.nextDue }
        )
    }

    companion object {
        fun factory(repository: Repository): ViewModelProvider.Factory = viewModelFactory {
            initializer { TodayViewModel(repository) }
        }
    }
}
