package com.recall.app.ui.settings

import android.content.ContentResolver
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.recall.app.data.DataTransfer
import com.recall.app.export.ExportImport
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

enum class SettingsMessage { EXPORTED, IMPORTED, MALFORMED_FILE, EXPORT_FAILED, CLEARED }

data class SettingsUiState(
    val notificationsGranted: Boolean = false,
    val busy: Boolean = false,
    val message: SettingsMessage? = null
)

class SettingsViewModel(private val data: DataTransfer) : ViewModel() {

    private val local = MutableStateFlow(SettingsUiState())

    val uiState: StateFlow<SettingsUiState> = local.asStateFlow()

    private val shareState = MutableStateFlow<Intent?>(null)

    /** A share sheet waiting to be opened by the screen. */
    val share: StateFlow<Intent?> = shareState.asStateFlow()

    fun refreshPermission(granted: Boolean) {
        local.update { it.copy(notificationsGranted = granted) }
    }

    fun exportJson(target: Uri, resolver: ContentResolver) =
        launchData(SettingsMessage.EXPORTED, SettingsMessage.EXPORT_FAILED) {
            ExportImport.write(resolver, target, ExportImport.toJson(data.exportSnapshot()))
        }

    fun exportCsv(directory: Uri, resolver: ContentResolver) =
        launchData(SettingsMessage.EXPORTED, SettingsMessage.EXPORT_FAILED) {
            ExportImport.writeCsvToDirectory(resolver, directory, data.exportSnapshot())
        }

    fun shareJson(context: Context) {
        val app = context.applicationContext
        launchData(null, SettingsMessage.EXPORT_FAILED) {
            shareState.value = ExportImport.jsonShareIntent(app, data.exportSnapshot())
        }
    }

    fun shareCsv(context: Context) {
        val app = context.applicationContext
        launchData(null, SettingsMessage.EXPORT_FAILED) {
            shareState.value = ExportImport.csvShareIntent(app, data.exportSnapshot())
        }
    }

    fun consumeShare() {
        shareState.value = null
    }

    /** Call only after the user confirmed the replace. */
    fun importJson(source: Uri, resolver: ContentResolver) =
        launchData(SettingsMessage.IMPORTED, SettingsMessage.MALFORMED_FILE) {
            val snapshot = ExportImport.fromJson(ExportImport.read(resolver, source))
            data.replaceAll(snapshot)
        }

    fun clearAll(typed: String) {
        if (typed != CONFIRM_WORD) return
        launchData(SettingsMessage.CLEARED, SettingsMessage.EXPORT_FAILED) { data.clearAll() }
    }

    fun consumeMessage() {
        local.update { it.copy(message = null) }
    }

    private fun launchData(success: SettingsMessage?, failure: SettingsMessage, block: suspend () -> Unit) {
        if (local.value.busy) return
        local.update { it.copy(busy = true, message = null) }
        viewModelScope.launch {
            val message = try {
                withContext(Dispatchers.IO) { block() }
                success
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w("SettingsViewModel", "Data operation failed", e)
                failure
            }
            local.update { it.copy(busy = false, message = message) }
        }
    }

    companion object {
        const val CONFIRM_WORD = "DELETE"

        fun factory(data: DataTransfer): ViewModelProvider.Factory =
            viewModelFactory { initializer { SettingsViewModel(data) } }
    }
}
