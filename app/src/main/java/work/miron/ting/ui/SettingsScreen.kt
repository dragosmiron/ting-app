package work.miron.ting.ui

import android.app.Activity
import android.content.Intent
import android.provider.Settings
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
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
import kotlinx.coroutines.launch
import work.miron.ting.config.FirebaseConfig
import work.miron.ting.config.TingPreferences
import work.miron.ting.config.TopicSubscriptionState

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

    if (showKeepOrClearDialog) {
        AlertDialog(
            onDismissRequest = { showKeepOrClearDialog = false },
            title = { Text("Keep existing alerts?") },
            text = {
                Text("Firebase Config updated. Do you want to keep your existing inbox alerts or archive them?")
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showKeepOrClearDialog = false
                        onClearInbox()
                    },
                    modifier = Modifier.testTag("swap_clear_alerts_button"),
                ) {
                    Text("Archive alerts")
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
                Text("All saved alerts will be moved to Archived and tray notifications will be cleared.")
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showClearInboxConfirm = false
                        onClearInbox()
                        showFeedback("Inbox cleared")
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
                    Text(
                        text = "Topic status: ${health.topicsState.overallState.statusLabel()}",
                        style = MaterialTheme.typography.bodyMedium,
                        color =
                            if (health.topicsState.overallState == TopicSubscriptionState.FAILED) {
                                MaterialTheme.colorScheme.error
                            } else {
                                MaterialTheme.colorScheme.onSurface
                            },
                        modifier = Modifier.testTag("settings_topic_status"),
                    )
                    if (health.topicsState.overallState == TopicSubscriptionState.FAILED) {
                        OutlinedButton(
                            onClick = {
                                health.onRetryTopicSubscription()
                                showFeedback("Retrying topic subscription…")
                            },
                            modifier =
                                Modifier
                                    .padding(top = 4.dp)
                                    .testTag("settings_retry_subscribe_button"),
                        ) {
                            Text("Retry subscription")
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
                manualSaveLabel = "Save & reconnect",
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

            SettingsTopicsCard(
                subscribedTopics = subscribedTopics,
                subscriptionState = health.topicsState.overallState,
                topicSubscriptionStates = health.topicsState.topicStates,
                onAddTopic = onAddTopic,
                onRemoveTopic = onRemoveTopic,
                showFeedback = showFeedback,
            )

            HorizontalDivider()

            SettingsRetentionCard(
                preferences = retention.preferences,
                onSave = retention.onSave,
                statusMessage = retention.statusMessage,
            )

            HorizontalDivider()

            SettingsPrivacyCard(
                privacy = privacy,
                onSendTestNotification = health.onSendTestNotification,
                showFeedback = showFeedback,
            )

            HorizontalDivider()

            SettingsQuietHoursCard(
                config = quietHours.config,
                onUpdate = quietHours.onUpdate,
            )

            SettingsMutedSourcesCard(
                mutedSources = quietHours.mutedSources,
                onUnmuteSource = quietHours.onUnmuteSource,
                showFeedback = showFeedback,
            )

            HorizontalDivider()

            SettingsExportCard(
                currentConfig = currentConfig,
                subscribedTopics = subscribedTopics,
                privacy = privacy,
                retentionPreferences = retention.preferences,
                quietHoursConfig = quietHours.config,
                mutedSources = quietHours.mutedSources,
                onLoadAllAlerts = backup.onLoadAllAlerts,
                onRestoreSettingsBackup = backup.onRestoreBackup,
            )

            HorizontalDivider()

            SetupHealthChecklist(
                hasFirebaseConfig = currentConfig != null,
                hasNotificationPermission = health.hasNotificationPermission,
                subscriptionState = health.topicsState.overallState,
                subscribedTopics = subscribedTopics,
                failedTopics = health.topicsState.failedTopics,
                hasExactAlarmPermission = health.hasExactAlarmPermission,
                serverHeartbeats = health.serverHeartbeats,
                heartbeatBaselineStale = health.heartbeatBaselineStale,
                onForgetHeartbeatServer = health.onForgetHeartbeatServer,
                onRequestNotificationPermission = health.onRequestNotificationPermission,
                onRetryTopicSubscription = health.onRetryTopicSubscription,
                onRequestExactAlarmPermission = health.onRequestExactAlarmPermission,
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
                Text("Notification settings")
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
                Text("Clear inbox")
            }
        }
    }
}
