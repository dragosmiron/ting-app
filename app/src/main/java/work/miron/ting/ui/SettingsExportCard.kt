package work.miron.ting.ui

import android.net.Uri
import androidx.activity.compose.ManagedActivityResultLauncher
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import work.miron.ting.config.FirebaseConfig
import work.miron.ting.config.QuietHoursConfig
import work.miron.ting.config.RetentionPreferences
import work.miron.ting.config.SettingsBackup
import work.miron.ting.config.SettingsBackupManager
import work.miron.ting.config.TingPreferences
import work.miron.ting.data.AlertEntity
import work.miron.ting.data.AlertExporter
import work.miron.ting.data.MutedSourceEntity
import java.io.ByteArrayOutputStream

@Composable
internal fun SettingsExportCard(
    currentConfig: FirebaseConfig?,
    subscribedTopics: List<String>,
    privacy: SettingsPrivacyState,
    retentionPreferences: RetentionPreferences,
    quietHoursConfig: QuietHoursConfig,
    mutedSources: List<MutedSourceEntity>,
    onLoadAllAlerts: suspend () -> List<AlertEntity>,
    onRestoreSettingsBackup: suspend (SettingsBackup) -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var includeFirebaseInBackup by remember { mutableStateOf(false) }
    var exportBackupStatus by remember { mutableStateOf<String?>(null) }
    var exportBackupError by remember { mutableStateOf<String?>(null) }

    val onSuccess: (String) -> Unit = { msg ->
        exportBackupError = null
        exportBackupStatus = msg
    }
    val onError: (String) -> Unit = { msg ->
        exportBackupStatus = null
        exportBackupError = msg
    }

    val exportJsonLauncher =
        rememberCreateDocumentLauncher(
            "application/json",
            "Failed to export alerts as JSON.",
            onSuccess,
            onError,
        ) { uri ->
            val alerts = onLoadAllAlerts()
            writeTextToUri(context, uri, AlertExporter.toJson(alerts))
            "Exported ${pluralizeAlerts(alerts.size)} as JSON."
        }

    val exportCsvLauncher =
        rememberCreateDocumentLauncher("text/csv", "Failed to export alerts as CSV.", onSuccess, onError) { uri ->
            val alerts = onLoadAllAlerts()
            writeTextToUri(context, uri, AlertExporter.toCsv(alerts))
            "Exported ${pluralizeAlerts(alerts.size)} as CSV."
        }

    val exportBackupLauncher =
        rememberCreateDocumentLauncher(
            "application/json",
            "Failed to export settings backup.",
            onSuccess,
            onError,
        ) { uri ->
            val backup =
                SettingsBackup(
                    preferences =
                        TingPreferences(
                            subscribedTopics = subscribedTopics,
                            redactLockScreen = privacy.redactLockScreen,
                            insistentUrgent = privacy.insistentUrgent,
                            urgentBypassesDnd = privacy.urgentBypassesDnd,
                        ),
                    retention = retentionPreferences,
                    quietHours = quietHoursConfig,
                    mutedSources = mutedSources,
                    firebaseConfig = currentConfig,
                )
            val content =
                SettingsBackupManager.toJson(
                    backup = backup,
                    includeFirebaseConfig = includeFirebaseInBackup,
                )
            writeTextToUri(context, uri, content)
            if (includeFirebaseInBackup && currentConfig != null) {
                "Settings backup exported (including Firebase Config)."
            } else {
                "Settings backup exported (Firebase Config excluded)."
            }
        }

    val restoreBackupLauncher =
        rememberRestoreBackupLauncher(
            onRestoreSettingsBackup = onRestoreSettingsBackup,
            onRestored = { backup ->
                exportBackupError = null
                exportBackupStatus =
                    if (backup.firebaseConfig != null) {
                        "Settings and Firebase Config restored from backup."
                    } else {
                        "Settings restored from backup."
                    }
            },
            onError = { msg ->
                exportBackupStatus = null
                exportBackupError = msg
            },
        )

    Card(
        modifier =
            Modifier
                .fillMaxWidth()
                .testTag("settings_export_backup_section"),
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = "Export & backup",
                style = MaterialTheme.typography.titleMedium,
            )
            Text(
                text = "Export alert history or back up and restore app settings.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            exportBackupError?.let { err ->
                Card(
                    colors =
                        CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.errorContainer,
                        ),
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .testTag("settings_export_backup_error"),
                ) {
                    Text(
                        text = err,
                        color = MaterialTheme.colorScheme.onErrorContainer,
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(10.dp),
                    )
                }
            }

            exportBackupStatus?.let { msg ->
                Text(
                    text = msg,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.testTag("settings_export_backup_status"),
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedButton(
                    onClick = { exportJsonLauncher.launch("ting-alerts.json") },
                    modifier =
                        Modifier
                            .weight(1f)
                            .testTag("settings_export_alerts_json_button"),
                ) {
                    Text("Export JSON")
                }
                OutlinedButton(
                    onClick = { exportCsvLauncher.launch("ting-alerts.csv") },
                    modifier =
                        Modifier
                            .weight(1f)
                            .testTag("settings_export_alerts_csv_button"),
                ) {
                    Text("Export CSV")
                }
            }

            HorizontalDivider()

            SettingsSwitchRow(
                title = "Include Firebase Config (sensitive)",
                description = "Excludes Firebase Config by default.",
                checked = includeFirebaseInBackup,
                onCheckedChange = { includeFirebaseInBackup = it },
                testTag = "settings_backup_include_firebase_switch",
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedButton(
                    onClick = { exportBackupLauncher.launch("ting-settings-backup.json") },
                    modifier =
                        Modifier
                            .weight(1f)
                            .testTag("settings_export_backup_button"),
                ) {
                    Text("Back up settings")
                }
                OutlinedButton(
                    onClick = { restoreBackupLauncher.launch(arrayOf("application/json", "*/*")) },
                    modifier =
                        Modifier
                            .weight(1f)
                            .testTag("settings_restore_backup_button"),
                ) {
                    Text("Restore settings")
                }
            }
        }
    }
}

@Composable
internal fun rememberRestoreBackupLauncher(
    onRestoreSettingsBackup: suspend (SettingsBackup) -> Unit,
    onRestored: (SettingsBackup) -> Unit,
    onError: (String) -> Unit,
    onStart: () -> Unit = {},
): ManagedActivityResultLauncher<Array<String>, Uri?> {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    return rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        onStart()
        scope.launch {
            val rawResult =
                withContext(Dispatchers.IO) {
                    readTextWithLimit(context, uri, MAX_BACKUP_BYTES)
                }
            val rawJson =
                rawResult.getOrElse { err ->
                    onError(err.message ?: "Unable to read the selected backup file.")
                    return@launch
                }

            val parsedResult = withContext(Dispatchers.IO) { SettingsBackupManager.parse(rawJson) }
            parsedResult
                .onSuccess { backup ->
                    runCatching { onRestoreSettingsBackup(backup) }
                        .onSuccess { onRestored(backup) }
                        .onFailure { err ->
                            if (err is CancellationException) throw err
                            onError(err.message ?: "Failed to restore settings backup.")
                        }
                }.onFailure { err ->
                    onError(err.message ?: "Invalid settings backup file.")
                }
        }
    }
}

@Composable
private fun rememberCreateDocumentLauncher(
    mimeType: String,
    fallbackError: String,
    onSuccessMessage: (String) -> Unit,
    onErrorMessage: (String) -> Unit,
    writeAction: suspend (Uri) -> String,
): ManagedActivityResultLauncher<String, Uri?> {
    val scope = rememberCoroutineScope()
    return rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument(mimeType),
    ) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            runCatching { writeAction(uri) }
                .onSuccess(onSuccessMessage)
                .onFailure { err -> onErrorMessage(err.message ?: fallbackError) }
        }
    }
}

private const val READ_BUFFER_BYTES = 8192
private const val BYTES_PER_KB = 1024
private const val BYTES_PER_MB = BYTES_PER_KB * BYTES_PER_KB
internal const val MAX_BACKUP_BYTES = BYTES_PER_MB

internal fun readTextWithLimit(
    context: android.content.Context,
    uri: Uri,
    maxBytes: Int,
): Result<String> =
    runCatching {
        val stream =
            context.contentResolver.openInputStream(uri)
                ?: error("Unable to read the selected backup file.")
        stream.use { input ->
            val out = ByteArrayOutputStream()
            val buf = ByteArray(READ_BUFFER_BYTES)
            var total = 0
            while (true) {
                val read = input.read(buf)
                if (read <= 0) break
                total += read
                require(total <= maxBytes) {
                    "Backup file exceeds the ${maxBytes / BYTES_PER_MB} MB limit."
                }
                out.write(buf, 0, read)
            }
            out.toString(Charsets.UTF_8.name())
        }
    }

private suspend fun writeTextToUri(
    context: android.content.Context,
    uri: Uri,
    content: String,
) = withContext(Dispatchers.IO) {
    val stream =
        context.contentResolver.openOutputStream(uri)
            ?: error("Unable to open destination file for writing.")
    stream.bufferedWriter().use { writer ->
        writer.write(content)
    }
}
