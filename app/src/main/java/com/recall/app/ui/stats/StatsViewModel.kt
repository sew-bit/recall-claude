package com.recall.app.ui.stats

import android.content.ContentResolver
import android.net.Uri
import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.recall.app.data.DataTransfer
import com.recall.app.data.Repository
import com.recall.app.data.StatsData
import com.recall.app.data.StatsRange
import com.recall.app.export.ExportImport
import java.time.LocalDate
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class StatsUiState(
    val range: StatsRange = StatsRange.WEEK,
    val data: StatsData? = null,
    val detailsExpanded: Boolean = false
)

@OptIn(ExperimentalCoroutinesApi::class)
class StatsViewModel(
    private val repository: Repository,
    private val transfer: DataTransfer
) : ViewModel() {

    private val range = MutableStateFlow(StatsRange.WEEK)
    private val date = MutableStateFlow(LocalDate.now())
    private val expanded = MutableStateFlow(false)

    private val data = combine(range, date) { selected, day -> selected to day }
        .flatMapLatest { (selected, _) ->
            repository.observeStats(selected).map { selected to it }
        }

    val uiState: StateFlow<StatsUiState> =
        combine(data, expanded) { (selected, stats), open -> StatsUiState(selected, stats, open) }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), StatsUiState())

    private val exportState = MutableStateFlow<String?>(null)
    val exportMessage: StateFlow<String?> = exportState.asStateFlow()

    /** Call on every resume. */
    fun refreshDay() {
        val today = LocalDate.now()
        date.value = today
        viewModelScope.launch { repository.openDay(today) }
    }

    fun setRange(range: StatsRange) {
        this.range.value = range
    }

    fun toggleDetails() {
        expanded.update { !it }
    }

    fun exportCsv(directory: Uri, resolver: ContentResolver) {
        viewModelScope.launch {
            exportState.value = try {
                withContext(Dispatchers.IO) {
                    ExportImport.writeCsvToDirectory(resolver, directory, transfer.exportSnapshot())
                }
                "Export saved."
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w("StatsViewModel", "CSV export failed", e)
                "Export failed. Try again."
            }
        }
    }

    companion object {
        fun factory(repository: Repository, transfer: DataTransfer): ViewModelProvider.Factory =
            viewModelFactory { initializer { StatsViewModel(repository, transfer) } }
    }
}
