package work.miron.ting.ui

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.ManagedActivityResultLauncher
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import work.miron.ting.config.FirebaseConfig
import work.miron.ting.config.QuietHoursConfig
import work.miron.ting.config.RetentionPreferences
import work.miron.ting.config.SettingsBackup
import work.miron.ting.config.SettingsBackupManager
import work.miron.ting.config.TingPreferences
import work.miron.ting.config.TopicSubscriptionState
import work.miron.ting.config.isValidFcmTopic
import work.miron.ting.data.AlertEntity
import work.miron.ting.data.AlertExporter
import work.miron.ting.data.MutedSourceEntity
import java.util.Locale

data class SettingsPrivacyState(
    val redactLockScreen: Boolean = false,
    val onToggleRedactLockScreen: (Boolean) -> Unit = {},
    val insistentHighPriority: Boolean = false,
    val onToggleInsistentHighPriority: (Boolean) -> Unit = {},
)

data class SettingsHealthState(
    val hasNotificationPermission: Boolean = true,
    val onRequestNotificationPermission: () -> Unit = {},
    val hasExactAlarmPermission: Boolean = true,
    val onRequestExactAlarmPermission: () -> Unit = {},
    val subscriptionState: TopicSubscriptionState = TopicSubscriptionState.SUBSCRIBED,
    val topicSubscriptionStates: Map<String, TopicSubscriptionState> = emptyMap(),
    val onRetryTopicSubscription: () -> Unit = {},
    val onSendTestNotification: () -> Unit = {},
)

data class SettingsRetentionState(
    val preferences: RetentionPreferences = RetentionPreferences(),
    val onSave: (RetentionPreferences) -> Unit = {},
    val statusMessage: String? = null,
)

data class SettingsQuietHoursState(
    val config: QuietHoursConfig = QuietHoursConfig(),
    val onUpdate: (QuietHoursConfig) -> Unit = {},
    val mutedSources: List<MutedSourceEntity> = emptyList(),
    val onUnmuteSource: (String) -> Unit = {},
)

data class SettingsBackupState(
    val onLoadAllAlerts: suspend () -> List<AlertEntity> = { emptyList() },
    val onRestoreBackup: (SettingsBackup) -> Unit = {},
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    currentConfig: FirebaseConfig?,
    subscribedTopics: List<String> = listOf(TingPreferences.DEFAULT_TOPIC),
    onAddTopic: (String) -> Unit = {},
    onRemoveTopic: (String) -> Unit = {},
    onSwapConfig: (FirebaseConfig) -> Unit,
    onClearInbox: () -> Unit = {},
    privacy: SettingsPrivacyState = SettingsPrivacyState(),
    health: SettingsHealthState = SettingsHealthState(),
    retention: SettingsRetentionState = SettingsRetentionState(),
    quietHours: SettingsQuietHoursState = SettingsQuietHoursState(),
    backup: SettingsBackupState = SettingsBackupState(),
    onBack: () -> Unit,
) {
    val redactLockScreen = privacy.redactLockScreen
    val onToggleRedactLockScreen = privacy.onToggleRedactLockScreen
    val insistentHighPriority = privacy.insistentHighPriority
    val onToggleInsistentHighPriority = privacy.onToggleInsistentHighPriority
    val onSendTestNotification = health.onSendTestNotification
    val hasNotificationPermission = health.hasNotificationPermission
    val onRequestNotificationPermission = health.onRequestNotificationPermission
    val hasExactAlarmPermission = health.hasExactAlarmPermission
    val onRequestExactAlarmPermission = health.onRequestExactAlarmPermission
    val subscriptionState = health.subscriptionState
    val topicSubscriptionStates = health.topicSubscriptionStates
    val onRetryTopicSubscription = health.onRetryTopicSubscription
    val retentionPreferences = retention.preferences
    val onSaveRetentionPreferences = retention.onSave
    val retentionStatusMessage = retention.statusMessage
    val mutedSources = quietHours.mutedSources
    val onUnmuteSource = quietHours.onUnmuteSource
    val quietHoursConfig = quietHours.config
    val onUpdateQuietHours = quietHours.onUpdate
    val onLoadAllAlerts = backup.onLoadAllAlerts
    val onRestoreSettingsBackup = backup.onRestoreBackup

    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }
    val showFeedback: (String) -> Unit = { message ->
        scope.launch {
            snackbarHostState.currentSnackbarData?.dismiss()
            snackbarHostState.showSnackbar(
                message = message,
                duration = SnackbarDuration.Short,
            )
        }
    }
    var statusMessage by remember { mutableStateOf<String?>(null) }
    var showKeepOrClearDialog by remember { mutableStateOf(false) }
    var showClearInboxConfirm by remember { mutableStateOf(false) }
    var retentionEnabled by remember(retentionPreferences) { mutableStateOf(retentionPreferences.enabled) }
    var maxAgeInput by remember(retentionPreferences) {
        mutableStateOf(retentionPreferences.maxAgeDays?.toString().orEmpty())
    }
    var maxCountInput by remember(retentionPreferences) {
        mutableStateOf(retentionPreferences.maxCount?.toString().orEmpty())
    }
    var retentionError by remember { mutableStateOf<String?>(null) }
    var topicInput by remember { mutableStateOf("") }
    var topicError by remember { mutableStateOf<String?>(null) }
    var topicStatusMessage by remember { mutableStateOf<String?>(null) }
    var testNotificationStatus by remember { mutableStateOf<String?>(null) }
    var editingQuietTimeField by remember { mutableStateOf<QuietTimeField?>(null) }
    var includeFirebaseInBackup by remember { mutableStateOf(false) }
    var exportBackupStatus by remember { mutableStateOf<String?>(null) }
    var exportBackupError by remember { mutableStateOf<String?>(null) }

    val exportJsonLauncher =
        rememberCreateDocumentLauncher(
            mimeType = "application/json",
            fallbackError = "Failed to export alerts as JSON.",
            onSuccessMessage = { msg ->
                exportBackupError = null
                exportBackupStatus = msg
            },
            onErrorMessage = { msg ->
                exportBackupStatus = null
                exportBackupError = msg
            },
        ) { uri ->
            val alerts = onLoadAllAlerts()
            writeTextToUri(context, uri, AlertExporter.toJson(alerts))
            "Exported ${alerts.size} alert(s) as JSON."
        }

    val exportCsvLauncher =
        rememberCreateDocumentLauncher(
            mimeType = "text/csv",
            fallbackError = "Failed to export alerts as CSV.",
            onSuccessMessage = { msg ->
                exportBackupError = null
                exportBackupStatus = msg
            },
            onErrorMessage = { msg ->
                exportBackupStatus = null
                exportBackupError = msg
            },
        ) { uri ->
            val alerts = onLoadAllAlerts()
            writeTextToUri(context, uri, AlertExporter.toCsv(alerts))
            "Exported ${alerts.size} alert(s) as CSV."
        }

    val exportBackupLauncher =
        rememberCreateDocumentLauncher(
            mimeType = "application/json",
            fallbackError = "Failed to export settings backup.",
            onSuccessMessage = { msg ->
                exportBackupError = null
                exportBackupStatus = msg
            },
            onErrorMessage = { msg ->
                exportBackupStatus = null
                exportBackupError = msg
            },
        ) { uri ->
            val backup =
                SettingsBackup(
                    preferences =
                        TingPreferences(
                            subscribedTopics = subscribedTopics,
                            redactLockScreen = redactLockScreen,
                            insistentHighPriority = insistentHighPriority,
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
        rememberLauncherForActivityResult(
            contract = ActivityResultContracts.OpenDocument(),
        ) { uri: Uri? ->
            if (uri == null) return@rememberLauncherForActivityResult
            val rawJson =
                runCatching {
                    context.contentResolver
                        .openInputStream(uri)
                        ?.bufferedReader()
                        ?.use { it.readText() }
                }.getOrNull()

            if (rawJson == null) {
                exportBackupStatus = null
                exportBackupError = "Unable to read the selected backup file."
                return@rememberLauncherForActivityResult
            }

            SettingsBackupManager
                .parse(rawJson)
                .onSuccess { backup ->
                    onRestoreSettingsBackup(backup)
                    exportBackupError = null
                    exportBackupStatus =
                        if (backup.firebaseConfig != null) {
                            "Settings and Firebase Config restored from backup."
                        } else {
                            "Settings restored from backup."
                        }
                }.onFailure { err ->
                    exportBackupStatus = null
                    exportBackupError = err.message ?: "Invalid settings backup file."
                }
        }

    editingQuietTimeField?.let { field ->
        val initialMinutes =
            when (field) {
                QuietTimeField.START -> quietHoursConfig.startMinuteOfDay
                QuietTimeField.END -> quietHoursConfig.endMinuteOfDay
            }
        QuietHoursTimeDialog(
            title = if (field == QuietTimeField.START) "Quiet Hours Start (HH:MM)" else "Quiet Hours End (HH:MM)",
            initialMinuteOfDay = initialMinutes,
            onDismiss = { editingQuietTimeField = null },
            onConfirm = { newMinuteOfDay ->
                val updated =
                    when (field) {
                        QuietTimeField.START -> quietHoursConfig.copy(startMinuteOfDay = newMinuteOfDay)
                        QuietTimeField.END -> quietHoursConfig.copy(endMinuteOfDay = newMinuteOfDay)
                    }
                onUpdateQuietHours(updated)
                editingQuietTimeField = null
            },
        )
    }

    if (showKeepOrClearDialog) {
        AlertDialog(
            onDismissRequest = { showKeepOrClearDialog = false },
            title = { Text("Keep existing alerts?") },
            text = {
                Text("Firebase Config updated. Do you want to keep your existing Inbox alerts or clear them?")
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showKeepOrClearDialog = false
                        onClearInbox()
                    },
                    modifier = Modifier.testTag("swap_clear_alerts_button"),
                ) {
                    Text("Clear alerts")
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { showKeepOrClearDialog = false },
                    modifier = Modifier.testTag("swap_keep_alerts_button"),
                ) {
                    Text("Keep alerts")
                }
            },
        )
    }

    if (showClearInboxConfirm) {
        AlertDialog(
            onDismissRequest = { showClearInboxConfirm = false },
            title = { Text("Clear inbox?") },
            text = {
                Text("This will permanently delete all saved alerts and clear tray notifications.")
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showClearInboxConfirm = false
                        onClearInbox()
                        showFeedback("Inbox cleared.")
                    },
                    modifier = Modifier.testTag("settings_confirm_clear_inbox_button"),
                ) {
                    Text("Clear inbox")
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { showClearInboxConfirm = false },
                    modifier = Modifier.testTag("settings_cancel_clear_inbox_button"),
                ) {
                    Text("Cancel")
                }
            },
        )
    }

    Scaffold(
        snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
        topBar = {
            TopAppBar(
                title = { Text("Settings") },
                navigationIcon = {
                    IconButton(
                        onClick = onBack,
                        modifier = Modifier.testTag("settings_back_button"),
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = "Back",
                        )
                    }
                },
            )
        },
    ) { innerPadding ->
        Column(
            modifier =
                Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
                    .padding(16.dp)
                    .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text(
                        text = "Current Firebase Config",
                        style = MaterialTheme.typography.titleMedium,
                    )
                    Text(
                        text = "Project ID: ${currentConfig?.projectId ?: "Not configured"}",
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.testTag("settings_project_id"),
                    )
                    Text(
                        text = "Topics: ${subscribedTopics.joinToString(", ").ifEmpty { "None" }}",
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.testTag("settings_topic"),
                    )
                    val statusLabel =
                        when (subscriptionState) {
                            TopicSubscriptionState.SUBSCRIBED -> "Subscribed"
                            TopicSubscriptionState.PENDING -> "Pending"
                            TopicSubscriptionState.FAILED -> "Failed"
                        }
                    Text(
                        text = "Topic status: $statusLabel",
                        style = MaterialTheme.typography.bodyMedium,
                        color =
                            if (subscriptionState == TopicSubscriptionState.FAILED) {
                                MaterialTheme.colorScheme.error
                            } else {
                                MaterialTheme.colorScheme.onSurface
                            },
                        modifier = Modifier.testTag("settings_topic_status"),
                    )
                    if (subscriptionState == TopicSubscriptionState.FAILED) {
                        OutlinedButton(
                            onClick = {
                                onRetryTopicSubscription()
                                showFeedback("Retrying topic subscription...")
                            },
                            modifier =
                                Modifier
                                    .padding(top = 4.dp)
                                    .testTag("settings_retry_subscribe_button"),
                        ) {
                            Text("Retry subscribe")
                        }
                    }
                }
            }

            Text(
                text = "Replace Firebase Config",
                style = MaterialTheme.typography.titleMedium,
            )

            FirebaseConfigEditor(
                initialConfig = currentConfig,
                importButtonLabel = "Replace via google-services.json",
                importButtonTag = "settings_import_button",
                manualToggleTag = "settings_toggle_manual_entry_button",
                manualSaveLabel = "Save & Reconnect",
                manualSaveTag = "settings_save_manual_button",
                errorTag = "settings_error",
                statusMessage = statusMessage,
                statusTag = "settings_status",
                onConfigSubmitted = { updated ->
                    onSwapConfig(updated)
                    statusMessage = "Swapped Firebase project to '${updated.projectId}'."
                    showKeepOrClearDialog = true
                },
            )

            Card(modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = "FCM Topics",
                        style = MaterialTheme.typography.titleMedium,
                    )
                    Text(
                        text = "FCM Topics subscribed by this device (matches ting-server).",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (subscribedTopics.isEmpty()) {
                        Text(
                            text = "No topics subscribed. Add a topic below to receive alerts.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.testTag("settings_topics_empty"),
                        )
                    } else {
                        subscribedTopics.forEach { topic ->
                            val perTopicState =
                                topicSubscriptionStates[topic] ?: if (topicSubscriptionStates.isEmpty()) {
                                    subscriptionState
                                } else {
                                    TopicSubscriptionState.PENDING
                                }
                            val perTopicStatusLabel =
                                when (perTopicState) {
                                    TopicSubscriptionState.SUBSCRIBED -> "Subscribed"
                                    TopicSubscriptionState.PENDING -> "Pending"
                                    TopicSubscriptionState.FAILED -> "Failed"
                                }
                            Row(
                                modifier =
                                    Modifier
                                        .fillMaxWidth()
                                        .testTag("settings_topic_item_$topic"),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Text(
                                    text = topic,
                                    style = MaterialTheme.typography.bodyMedium,
                                    modifier = Modifier.weight(1f),
                                )
                                Text(
                                    text = perTopicStatusLabel,
                                    style = MaterialTheme.typography.labelSmall,
                                    color =
                                        if (perTopicState == TopicSubscriptionState.FAILED) {
                                            MaterialTheme.colorScheme.error
                                        } else {
                                            MaterialTheme.colorScheme.onSurfaceVariant
                                        },
                                    modifier = Modifier.testTag("settings_topic_status_$topic"),
                                )
                                IconButton(
                                    onClick = {
                                        topicError = null
                                        onRemoveTopic(topic)
                                        val msg = "Removed topic '$topic'."
                                        topicStatusMessage = msg
                                        showFeedback(msg)
                                    },
                                    modifier = Modifier.testTag("settings_remove_topic_$topic"),
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Close,
                                        contentDescription = "Remove topic $topic",
                                    )
                                }
                            }
                        }
                    }
                    OutlinedTextField(
                        value = topicInput,
                        onValueChange = {
                            topicInput = it
                            topicError = null
                            topicStatusMessage = null
                        },
                        label = { Text("Add topic") },
                        singleLine = true,
                        modifier =
                            Modifier
                                .fillMaxWidth()
                                .testTag("settings_topic_input"),
                    )
                    if (topicError != null) {
                        Text(
                            text = topicError!!,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error,
                            modifier = Modifier.testTag("settings_topic_error"),
                        )
                    }
                    topicStatusMessage?.let { msg ->
                        Text(
                            text = msg,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.testTag("settings_topic_status_message"),
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.End,
                    ) {
                        OutlinedButton(
                            onClick = {
                                val trimmed = topicInput.trim()
                                if (!isValidFcmTopic(trimmed)) {
                                    topicStatusMessage = null
                                    topicError = "Topic must be 1-900 characters (letters, digits, - _ . ~ %)."
                                } else if (trimmed in subscribedTopics) {
                                    topicStatusMessage = null
                                    topicError = "Topic '$trimmed' is already subscribed."
                                } else {
                                    topicError = null
                                    topicInput = ""
                                    onAddTopic(trimmed)
                                    val msg = "Added topic '$trimmed'."
                                    topicStatusMessage = msg
                                    showFeedback(msg)
                                }
                            },
                            modifier = Modifier.testTag("settings_add_topic_button"),
                        ) {
                            Text("Add Topic")
                        }
                    }
                }
            }

            HorizontalDivider()

            Card(modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Auto-Prune Read Alerts",
                                style = MaterialTheme.typography.titleMedium,
                            )
                            Text(
                                text = "Only read alerts are deleted. Unread alerts are never pruned.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Switch(
                            checked = retentionEnabled,
                            onCheckedChange = {
                                retentionEnabled = it
                                retentionError = null
                            },
                            modifier = Modifier.testTag("settings_autoprune_switch"),
                        )
                    }

                    OutlinedTextField(
                        value = maxAgeInput,
                        onValueChange = {
                            maxAgeInput = it
                            retentionError = null
                        },
                        enabled = retentionEnabled,
                        label = { Text("Max age (days, optional)") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier =
                            Modifier
                                .fillMaxWidth()
                                .testTag("settings_autoprune_max_age_input"),
                    )

                    OutlinedTextField(
                        value = maxCountInput,
                        onValueChange = {
                            maxCountInput = it
                            retentionError = null
                        },
                        enabled = retentionEnabled,
                        label = { Text("Max alert count (optional)") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier =
                            Modifier
                                .fillMaxWidth()
                                .testTag("settings_autoprune_max_count_input"),
                    )

                    retentionError?.let { error ->
                        Text(
                            text = error,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error,
                            modifier = Modifier.testTag("settings_autoprune_error"),
                        )
                    }

                    retentionStatusMessage?.let { msg ->
                        Text(
                            text = msg,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.testTag("settings_autoprune_status"),
                        )
                    }

                    OutlinedButton(
                        onClick = {
                            val ageTrimmed = maxAgeInput.trim()
                            val countTrimmed = maxCountInput.trim()
                            val parsedAge =
                                if (ageTrimmed.isEmpty()) {
                                    null
                                } else {
                                    ageTrimmed.toIntOrNull()?.takeIf { it > 0 }
                                }
                            val parsedCount =
                                if (countTrimmed.isEmpty()) {
                                    null
                                } else {
                                    countTrimmed.toIntOrNull()?.takeIf { it > 0 }
                                }

                            when {
                                ageTrimmed.isNotEmpty() && parsedAge == null -> {
                                    retentionError = "Max age must be a positive number of days."
                                }
                                countTrimmed.isNotEmpty() && parsedCount == null -> {
                                    retentionError = "Max alert count must be a positive number."
                                }
                                retentionEnabled && parsedAge == null && parsedCount == null -> {
                                    retentionError = "Set max age in days or max alert count."
                                }
                                else -> {
                                    retentionError = null
                                    onSaveRetentionPreferences(
                                        RetentionPreferences(
                                            enabled = retentionEnabled,
                                            maxAgeDays = parsedAge,
                                            maxCount = parsedCount,
                                        ),
                                    )
                                }
                            }
                        },
                        modifier =
                            Modifier
                                .fillMaxWidth()
                                .testTag("settings_autoprune_save_button"),
                    ) {
                        Text("Save & Prune Now")
                    }
                }
            }

            HorizontalDivider()

            Card(modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Text(
                        text = "Privacy & Diagnostics",
                        style = MaterialTheme.typography.titleMedium,
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
                            Text(
                                text = "Hide alert details on lock screen",
                                style = MaterialTheme.typography.bodyMedium,
                            )
                            Text(
                                text = "Shows a generic notification on the lock screen (VISIBILITY_PRIVATE).",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Switch(
                            checked = redactLockScreen,
                            onCheckedChange = onToggleRedactLockScreen,
                            modifier = Modifier.testTag("settings_redact_lock_screen_switch"),
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
                            Text(
                                text = "Insistent high-priority sound",
                                style = MaterialTheme.typography.bodyMedium,
                            )
                            Text(
                                text = "Repeats sound until dismissed for high Priority alerts (FLAG_INSISTENT).",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Switch(
                            checked = insistentHighPriority,
                            onCheckedChange = onToggleInsistentHighPriority,
                            modifier = Modifier.testTag("settings_insistent_high_priority_switch"),
                        )
                    }
                    testNotificationStatus?.let { msg ->
                        Text(
                            text = msg,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.testTag("settings_test_notification_status"),
                        )
                    }
                    OutlinedButton(
                        onClick = {
                            onSendTestNotification()
                            val msg = "Test notification sent."
                            testNotificationStatus = msg
                            showFeedback(msg)
                        },
                        modifier =
                            Modifier
                                .fillMaxWidth()
                                .testTag("settings_send_test_notification_button"),
                    ) {
                        Text("Send test notification")
                    }
                }
            }

            HorizontalDivider()

            Card(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .testTag("settings_quiet_hours_section"),
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Quiet Hours",
                                style = MaterialTheme.typography.titleMedium,
                            )
                            Text(
                                text = "Suppress notifications daily while saving alerts",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Switch(
                            checked = quietHoursConfig.enabled,
                            onCheckedChange = { enabled ->
                                onUpdateQuietHours(quietHoursConfig.copy(enabled = enabled))
                            },
                            modifier = Modifier.testTag("settings_quiet_hours_switch"),
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        OutlinedButton(
                            onClick = { editingQuietTimeField = QuietTimeField.START },
                            modifier =
                                Modifier
                                    .weight(1f)
                                    .testTag("settings_quiet_hours_start_button"),
                        ) {
                            Text("Start: ${formatMinuteOfDay(quietHoursConfig.startMinuteOfDay)}")
                        }
                        OutlinedButton(
                            onClick = { editingQuietTimeField = QuietTimeField.END },
                            modifier =
                                Modifier
                                    .weight(1f)
                                    .testTag("settings_quiet_hours_end_button"),
                        ) {
                            Text("End: ${formatMinuteOfDay(quietHoursConfig.endMinuteOfDay)}")
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Allow high priority bypass",
                                style = MaterialTheme.typography.bodyMedium,
                            )
                            Text(
                                text = "High priority alerts still notify during Quiet Hours",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Switch(
                            checked = quietHoursConfig.allowHighPriorityBypass,
                            onCheckedChange = { bypass ->
                                onUpdateQuietHours(
                                    quietHoursConfig.copy(allowHighPriorityBypass = bypass),
                                )
                            },
                            modifier = Modifier.testTag("settings_quiet_hours_bypass_switch"),
                        )
                    }
                }
            }

            Card(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .testTag("settings_muted_sources_section"),
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = "Muted Sources",
                        style = MaterialTheme.typography.titleMedium,
                    )
                    if (mutedSources.isEmpty()) {
                        Text(
                            text = "No muted sources",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.testTag("settings_no_muted_sources"),
                        )
                    } else {
                        mutedSources.forEach { muted ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = muted.source,
                                        style =
                                            MaterialTheme.typography.bodyMedium.copy(
                                                fontFamily = FontFamily.Monospace,
                                            ),
                                    )
                                    val until = muted.mutedUntilEpochMs
                                    Text(
                                        text =
                                            if (until == null) {
                                                "Until unmuted"
                                            } else {
                                                "Until ${formatTimestamp(until)}"
                                            },
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                TextButton(
                                    onClick = {
                                        onUnmuteSource(muted.source)
                                        showFeedback("Unmuted ${muted.source}.")
                                    },
                                    modifier = Modifier.testTag("settings_unmute_${muted.source}"),
                                ) {
                                    Text("Unmute")
                                }
                            }
                        }
                    }
                }
            }

            HorizontalDivider()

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
                        text = "Export & Backup",
                        style = MaterialTheme.typography.titleMedium,
                    )
                    Text(
                        text = "Export Alert history or back up and restore app settings.",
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

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
                            Text(
                                text = "Include Firebase Config (sensitive)",
                                style = MaterialTheme.typography.bodyMedium,
                            )
                            Text(
                                text = "Excludes Firebase Config by default.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Switch(
                            checked = includeFirebaseInBackup,
                            onCheckedChange = { includeFirebaseInBackup = it },
                            modifier = Modifier.testTag("settings_backup_include_firebase_switch"),
                        )
                    }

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
                            Text("Backup Settings")
                        }
                        OutlinedButton(
                            onClick = { restoreBackupLauncher.launch(arrayOf("application/json", "*/*")) },
                            modifier =
                                Modifier
                                    .weight(1f)
                                    .testTag("settings_restore_backup_button"),
                        ) {
                            Text("Restore Settings")
                        }
                    }
                }
            }

            HorizontalDivider()

            SetupHealthChecklist(
                hasFirebaseConfig = currentConfig != null,
                hasNotificationPermission = hasNotificationPermission,
                subscriptionState = subscriptionState,
                subscribedTopics = subscribedTopics,
                topicSubscriptionStates = topicSubscriptionStates,
                hasExactAlarmPermission = hasExactAlarmPermission,
                onRequestNotificationPermission = onRequestNotificationPermission,
                onRetryTopicSubscription = onRetryTopicSubscription,
                onRequestExactAlarmPermission = onRequestExactAlarmPermission,
            )
            OutlinedButton(
                onClick = {
                    runCatching {
                        val intent =
                            Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
                                putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
                                if (context !is Activity) {
                                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                }
                            }
                        context.startActivity(intent)
                    }
                },
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .testTag("settings_notification_channels_button"),
            ) {
                Text("Notification Channels")
            }

            OutlinedButton(
                onClick = { showClearInboxConfirm = true },
                colors =
                    ButtonDefaults.outlinedButtonColors(
                        contentColor = MaterialTheme.colorScheme.error,
                    ),
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .testTag("settings_clear_inbox_button"),
            ) {
                Text("Clear Inbox")
            }
        }
    }
}

private enum class QuietTimeField {
    START,
    END,
}

@Composable
private fun QuietHoursTimeDialog(
    title: String,
    initialMinuteOfDay: Int,
    onDismiss: () -> Unit,
    onConfirm: (Int) -> Unit,
) {
    var text by remember(initialMinuteOfDay) { mutableStateOf(formatMinuteOfDay(initialMinuteOfDay)) }
    var error by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = text,
                    onValueChange = {
                        text = it
                        error = null
                    },
                    label = { Text("24-hour time (HH:MM)") },
                    singleLine = true,
                    isError = error != null,
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .testTag("quiet_hours_time_input"),
                )
                error?.let {
                    Text(
                        text = it,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    val parsed = parseMinuteOfDay(text)
                    if (parsed == null) {
                        error = "Enter a valid time between 00:00 and 23:59"
                    } else {
                        onConfirm(parsed)
                    }
                },
                modifier = Modifier.testTag("quiet_hours_time_confirm"),
            ) {
                Text("Save")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        },
    )
}

private fun formatMinuteOfDay(minuteOfDay: Int): String {
    val clamped = minuteOfDay.coerceIn(0, 24 * 60 - 1)
    return String.format(Locale.US, "%02d:%02d", clamped / 60, clamped % 60)
}

private fun parseMinuteOfDay(raw: String): Int? {
    val parts = raw.trim().split(":")
    if (parts.size != 2) return null
    val hour = parts[0].toIntOrNull() ?: return null
    val minute = parts[1].toIntOrNull() ?: return null
    if (hour !in 0..23 || minute !in 0..59) return null
    return hour * 60 + minute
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

private fun writeTextToUri(
    context: android.content.Context,
    uri: Uri,
    content: String,
) {
    val stream =
        context.contentResolver.openOutputStream(uri)
            ?: error("Unable to open destination file for writing.")
    stream.bufferedWriter().use { writer ->
        writer.write(content)
    }
}
