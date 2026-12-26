package com.recall.app.ui.components

import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarDefaults
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.recall.app.data.ReadingAction
import com.recall.app.data.UndoToken
import com.recall.app.ui.theme.RecallColors
import com.recall.app.ui.theme.sheetBorder

/** Visible while token is non-null. The ViewModel owns the timeout. */
@Composable
fun UndoSnackbar(
    token: UndoToken?,
    onUndo: () -> Unit,
    modifier: Modifier = Modifier,
    title: String? = null
) {
    val hostState = remember { SnackbarHostState() }
    val currentOnUndo by rememberUpdatedState(onUndo)

    LaunchedEffect(token) {
        if (token == null) return@LaunchedEffect
        val message = if (title == null) {
            when (token) {
                is UndoToken.Done -> "Marked done"
                is UndoToken.Held -> "Held"
                is UndoToken.Reset -> "Lapsed"
                is UndoToken.Snoozed -> "Snoozed"
                is UndoToken.Archived -> "Archived"
            }
        } else {
            val verb = when (token) {
                is UndoToken.Done -> "Passed"
                is UndoToken.Held -> "Held"
                is UndoToken.Reset -> "Lapsed"
                is UndoToken.Snoozed -> "Snoozed"
                is UndoToken.Archived -> "Archived"
            }
            "$verb: $title"
        }
        val result = hostState.showSnackbar(
            message = message,
            actionLabel = "Undo",
            duration = SnackbarDuration.Indefinite
        )
        if (result == SnackbarResult.ActionPerformed) currentOnUndo()
    }

    SnackbarHost(hostState, modifier) { data ->
        Snackbar(
            modifier = Modifier
                .padding(12.dp)
                .sheetBorder(SnackbarDefaults.shape),
            action = {
                data.visuals.actionLabel?.let { label ->
                    TextButton(onClick = { data.performAction() }) {
                        Text(label.uppercase(), color = RecallColors.Progress)
                    }
                }
            }
        ) { Text(data.visuals.message) }
    }
}

/** The wording of the lasting Undo button. */
fun undoLabel(action: ReadingAction): String = when (action) {
    ReadingAction.PASS -> "Pass"
    ReadingAction.HOLD -> "Hold"
    ReadingAction.LAPSE -> "Lapse"
    ReadingAction.SNOOZE -> "Snooze"
}
