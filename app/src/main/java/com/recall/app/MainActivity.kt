package com.recall.app

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import com.recall.app.data.AppDatabase
import com.recall.app.data.DataTransfer
import com.recall.app.data.Repository
import com.recall.app.ui.RecallNavHost
import com.recall.app.ui.settings.NotificationOnboarding
import com.recall.app.ui.theme.RecallTheme
import com.recall.app.work.DigestWorker
import com.recall.app.work.ExportReminderWorker
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {

    private var openExportRequested by mutableStateOf(false)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // Ignore the extra on rotation and on relaunch from Recents.
        openExportRequested = savedInstanceState == null && wantsExport(intent)

        // AppDatabase is a process-wide singleton, so recreation reuses the same database.
        val database = AppDatabase.getInstance(applicationContext)
        val repository = Repository(database)
        val data = DataTransfer(database)

        // KEEP policy: a pending run is left as it is.
        DigestWorker.schedule(applicationContext)
        ExportReminderWorker.schedule(applicationContext)

        setContent {
            RecallTheme {
                // Saved across rotation, so the NavHost is composed on the first frame
                // of a recreation and keeps its back stack.
                var onboarded by rememberSaveable { mutableStateOf<Boolean?>(null) }
                val scope = rememberCoroutineScope()
                LaunchedEffect(Unit) {
                    if (onboarded == null) onboarded = data.isOnboardingDone()
                }

                Surface(Modifier.fillMaxSize()) {
                    when (onboarded) {
                        true -> RecallNavHost(
                            repository = repository,
                            openExportRequested = openExportRequested,
                            onOpenExportConsumed = { openExportRequested = false }
                        )
                        false -> NotificationOnboarding(
                            onContinue = {
                                onboarded = true
                                scope.launch { data.setOnboardingDone() }
                            }
                        )
                        null -> Unit
                    }
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        if (wantsExport(intent)) openExportRequested = true
    }

    private fun wantsExport(intent: Intent): Boolean =
        intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY == 0 &&
            intent.getBooleanExtra(EXTRA_OPEN_EXPORT, false)

    companion object {
        const val EXTRA_OPEN_EXPORT = "open_export"
    }
}
