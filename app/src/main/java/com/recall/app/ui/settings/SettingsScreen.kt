package com.recall.app.ui.settings

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AlertDialogDefaults
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.unit.dp
import androidx.core.app.NotificationManagerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.recall.app.export.ExportImport
import com.recall.app.scheduler.Ladder
import com.recall.app.ui.components.LedgerCard
import com.recall.app.ui.components.LedgerLine
import com.recall.app.ui.components.SectionLabel
import com.recall.app.ui.theme.sheetBorder
import java.time.LocalDate

@Composable
fun SettingsScreen(viewModel: SettingsViewModel, openExport: Boolean, onArchived: () -> Unit) {
    val state by viewModel.uiState.collectAsState()
    val share by viewModel.share.collectAsState()
    val context = LocalContext.current
    val resolver = context.applicationContext.contentResolver

    var showExport by rememberSaveable { mutableStateOf(openExport) }
    var importSource by rememberSaveable { mutableStateOf<Uri?>(null) }
    var clearText by rememberSaveable { mutableStateOf<String?>(null) }

    val saveJson = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument(ExportImport.JSON_MIME)
    ) { uri -> if (uri != null) viewModel.exportJson(uri, resolver) }
    val saveCsv = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocumentTree()
    ) { uri -> if (uri != null) viewModel.exportCsv(uri, resolver) }
    // Some file managers mislabel JSON, so accept any type and validate the content.
    val openBackup = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri -> importSource = uri }

    fun pickJsonTarget() = saveJson.launch("recall-backup-${LocalDate.now()}.json")

    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner, viewModel) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                viewModel.refreshPermission(
                    NotificationManagerCompat.from(context).areNotificationsEnabled()
                )
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    LaunchedEffect(share) {
        share?.let {
            context.startActivity(it)
            viewModel.consumeShare()
        }
    }

    if (showExport) {
        AlertDialog(
            modifier = Modifier.sheetBorder(AlertDialogDefaults.shape),
            onDismissRequest = { showExport = false },
            title = { Text("Export backup") },
            text = { Text("Save or share a JSON copy of all your data.") },
            confirmButton = {
                TextButton(onClick = {
                    showExport = false
                    pickJsonTarget()
                }) { Text("Save") }
            },
            dismissButton = {
                TextButton(onClick = {
                    showExport = false
                    viewModel.shareJson(context)
                }) { Text("Share") }
            }
        )
    }

    importSource?.let { source ->
        AlertDialog(
            modifier = Modifier.sheetBorder(AlertDialogDefaults.shape),
            onDismissRequest = { importSource = null },
            title = { Text("Replace all data?") },
            text = { Text("Everything in Recall is replaced by the chosen backup.") },
            confirmButton = {
                TextButton(onClick = {
                    importSource = null
                    viewModel.importJson(source, resolver)
                }) { Text("Replace") }
            },
            dismissButton = { TextButton(onClick = { importSource = null }) { Text("Cancel") } }
        )
    }

    clearText?.let { typed ->
        AlertDialog(
            modifier = Modifier.sheetBorder(AlertDialogDefaults.shape),
            onDismissRequest = { clearText = null },
            title = { Text("Clear all data?") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("This cannot be undone. Type ${SettingsViewModel.CONFIRM_WORD} to confirm.")
                    OutlinedTextField(
                        value = typed,
                        onValueChange = { clearText = it },
                        singleLine = true
                    )
                }
            },
            confirmButton = {
                TextButton(
                    enabled = typed == SettingsViewModel.CONFIRM_WORD,
                    onClick = {
                        clearText = null
                        viewModel.clearAll(typed)
                    }
                ) { Text("Clear") }
            },
            dismissButton = { TextButton(onClick = { clearText = null }) { Text("Cancel") } }
        )
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .imePadding()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        if (!state.notificationsGranted) {
            DeniedBanner(onOpen = { openNotificationSettings(context) })
        }

        state.message?.let { message ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(messageText(message), modifier = Modifier.weight(1f))
                TextButton(onClick = viewModel::consumeMessage) { Text("OK") }
            }
        }

        val enabled = !state.busy

        Section("Scheduler & ladder") {
            LedgerCard(color = MaterialTheme.colorScheme.background) {
                Ladder.intervals.forEachIndexed { index, days ->
                    if (index > 0) {
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    }
                    val repeats = if (index == Ladder.intervals.lastIndex) ", repeats" else ""
                    LedgerLine("R${index + 1}", "+${days}d$repeats")
                }
            }
        }

        Section("Background workers") {
            LedgerCard(color = MaterialTheme.colorScheme.background) {
                LedgerLine("Daily digest", "about 06:00, silent")
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                LedgerLine("Backup reminder", "Sunday 18:00")
            }
            Text(
                "The backup reminder only appears in a week with at least one Pass.",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            BatteryGuidance()
            Action("Battery settings") { openBatterySettings(context) }
            Action("Notification settings") { openNotificationSettings(context) }
        }

        Section("Data transfer") {
            Action("Export JSON", enabled) { pickJsonTarget() }
            Action("Share JSON", enabled) { viewModel.shareJson(context) }
            Action("Save CSV to a folder", enabled) { saveCsv.launch(null) }
            Action("Share CSV", enabled) { viewModel.shareCsv(context) }
            Action("Import JSON", enabled) { openBackup.launch(arrayOf("*/*")) }
            Action("Archived", enabled) { onArchived() }
        }

        Section("Destructive actions") {
            OutlinedButton(
                onClick = { clearText = "" },
                enabled = enabled,
                shape = MaterialTheme.shapes.small,
                colors = ButtonDefaults.outlinedButtonColors(
                    contentColor = MaterialTheme.colorScheme.error
                ),
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
            ) { Text("Clear all data") }
        }

        Section("About") {
            val version = remember {
                context.packageManager.getPackageInfo(context.packageName, 0).versionName
            }
            Text(
                "Recall $version · offline, on this device only",
                style = MaterialTheme.typography.bodySmall
            )
        }
    }
}

/** First-launch screen; skippable, shown once. */
@Composable
fun NotificationOnboarding(onContinue: () -> Unit) {
    val context = LocalContext.current
    var granted by remember {
        mutableStateOf(NotificationManagerCompat.from(context).areNotificationsEnabled())
    }
    val request = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted = it }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Text("Daily digest", style = MaterialTheme.typography.headlineSmall)
        Text("One silent notification around 06:00 with what is due.")
        if (granted) {
            Text("Notifications: allowed")
        } else {
            Button(
                onClick = { request.launch(Manifest.permission.POST_NOTIFICATIONS) },
                modifier = Modifier.fillMaxWidth()
            ) { Text("Allow notifications") }
        }
        BatteryGuidance()
        Action("Battery settings") { openBatterySettings(context) }
        Button(onClick = onContinue, modifier = Modifier.fillMaxWidth()) {
            Text(if (granted) "Continue" else "Skip")
        }
    }
}

@Composable
private fun BatteryGuidance() {
    Text(
        "ColorOS can delay or stop background work. In the app's settings, open battery " +
            "usage and allow background activity, then allow auto-launch if listed.",
        color = MaterialTheme.colorScheme.onSurfaceVariant
    )
}

@Composable
private fun DeniedBanner(onOpen: () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.errorContainer)
            .padding(12.dp)
    ) {
        Text(
            "Notifications are off. The daily digest will not appear.",
            color = MaterialTheme.colorScheme.onErrorContainer
        )
        TextButton(onClick = onOpen) {
            Text("Turn on", color = MaterialTheme.colorScheme.onErrorContainer)
        }
    }
}

@Composable
private fun Section(title: String, content: @Composable ColumnScope.() -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        SectionLabel(title, Modifier.padding(top = 12.dp))
        content()
    }
}

@Composable
private fun Action(label: String, enabled: Boolean = true, onClick: () -> Unit) {
    OutlinedButton(
        onClick = onClick,
        enabled = enabled,
        shape = MaterialTheme.shapes.small,
        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
    ) {
        Text(label)
    }
}

private fun messageText(message: SettingsMessage): String = when (message) {
    SettingsMessage.EXPORTED -> "Export saved."
    SettingsMessage.IMPORTED -> "Backup imported."
    SettingsMessage.MALFORMED_FILE -> "Import failed. Nothing was changed."
    SettingsMessage.EXPORT_FAILED -> "Operation failed. Try again."
    SettingsMessage.CLEARED -> "All data cleared."
}

private fun openNotificationSettings(context: Context) {
    context.startActivity(
        Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
            .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
    )
}

/** OEM screens are best-effort; none is guaranteed to exist, so fall back to app details. */
private fun openBatterySettings(context: Context) {
    val oemScreens = listOf(
        ComponentName(
            "com.coloros.safecenter",
            "com.coloros.safecenter.permission.startup.StartupAppListActivity"
        ),
        ComponentName(
            "com.oplus.battery",
            "com.oplus.powermanager.fuelgaue.PowerUsageModelActivity"
        )
    )
    for (component in oemScreens) {
        try {
            context.startActivity(Intent().setComponent(component))
            return
        } catch (e: ActivityNotFoundException) {
            // Try the next one.
        } catch (e: SecurityException) {
            // Exists but is not exported on this build.
        }
    }
    context.startActivity(
        Intent(
            Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
            Uri.fromParts("package", context.packageName, null)
        )
    )
}
