package work.miron.ting.ui

import android.app.Activity
import android.content.Intent
import android.provider.Settings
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
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import work.miron.ting.config.AndroidFirebaseInitializer
import work.miron.ting.config.FirebaseConfig
import work.miron.ting.config.RetentionPreferences
import work.miron.ting.config.TopicSubscriptionState

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    currentConfig: FirebaseConfig?,
    subscriptionState: TopicSubscriptionState = TopicSubscriptionState.SUBSCRIBED,
    onRetryTopicSubscription: () -> Unit = {},
    onSwapConfig: (FirebaseConfig) -> Unit,
    onClearInbox: () -> Unit = {},
    retentionPreferences: RetentionPreferences = RetentionPreferences(),
    onSaveRetentionPreferences: (RetentionPreferences) -> Unit = {},
    retentionStatusMessage: String? = null,
    onBack: () -> Unit
) {
    val context = LocalContext.current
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
                    modifier = Modifier.testTag("swap_clear_alerts_button")
                ) {
                    Text("Clear alerts")
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { showKeepOrClearDialog = false },
                    modifier = Modifier.testTag("swap_keep_alerts_button")
                ) {
                    Text("Keep alerts")
                }
            }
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
                        statusMessage = "Inbox cleared."
                    },
                    modifier = Modifier.testTag("settings_confirm_clear_inbox_button")
                ) {
                    Text("Clear inbox")
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { showClearInboxConfirm = false },
                    modifier = Modifier.testTag("settings_cancel_clear_inbox_button")
                ) {
                    Text("Cancel")
                }
            }
        )
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Settings") },
                navigationIcon = {
                    IconButton(
                        onClick = onBack,
                        modifier = Modifier.testTag("settings_back_button")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = "Back"
                        )
                    }
                }
            )
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .padding(16.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text(
                        text = "Current Firebase Config",
                        style = MaterialTheme.typography.titleMedium
                    )
                    Text(
                        text = "Project ID: ${currentConfig?.projectId ?: "Not configured"}",
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.testTag("settings_project_id")
                    )
                    Text(
                        text = "Topic: ${AndroidFirebaseInitializer.ALERTS_TOPIC}",
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.testTag("settings_topic")
                    )
                    val statusLabel = when (subscriptionState) {
                        TopicSubscriptionState.SUBSCRIBED -> "Subscribed"
                        TopicSubscriptionState.PENDING -> "Pending"
                        TopicSubscriptionState.FAILED -> "Failed"
                    }
                    Text(
                        text = "Topic status: $statusLabel",
                        style = MaterialTheme.typography.bodyMedium,
                        color = if (subscriptionState == TopicSubscriptionState.FAILED) {
                            MaterialTheme.colorScheme.error
                        } else {
                            MaterialTheme.colorScheme.onSurface
                        },
                        modifier = Modifier.testTag("settings_topic_status")
                    )
                    if (subscriptionState == TopicSubscriptionState.FAILED) {
                        OutlinedButton(
                            onClick = onRetryTopicSubscription,
                            modifier = Modifier
                                .padding(top = 4.dp)
                                .testTag("settings_retry_subscribe_button")
                        ) {
                            Text("Retry subscribe")
                        }
                    }
                }
            }

            Text(
                text = "Replace Firebase Config",
                style = MaterialTheme.typography.titleMedium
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
                }
            )

            HorizontalDivider()

            Card(modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Auto-Prune Read Alerts",
                                style = MaterialTheme.typography.titleMedium
                            )
                            Text(
                                text = "Only read alerts are deleted. Unread alerts are never pruned.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(
                            checked = retentionEnabled,
                            onCheckedChange = {
                                retentionEnabled = it
                                retentionError = null
                            },
                            modifier = Modifier.testTag("settings_autoprune_switch")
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
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("settings_autoprune_max_age_input")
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
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("settings_autoprune_max_count_input")
                    )

                    retentionError?.let { error ->
                        Text(
                            text = error,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error,
                            modifier = Modifier.testTag("settings_autoprune_error")
                        )
                    }

                    retentionStatusMessage?.let { msg ->
                        Text(
                            text = msg,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.testTag("settings_autoprune_status")
                        )
                    }

                    OutlinedButton(
                        onClick = {
                            val ageTrimmed = maxAgeInput.trim()
                            val countTrimmed = maxCountInput.trim()
                            val parsedAge = if (ageTrimmed.isEmpty()) {
                                null
                            } else {
                                ageTrimmed.toIntOrNull()?.takeIf { it > 0 }
                            }
                            val parsedCount = if (countTrimmed.isEmpty()) {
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
                                            maxCount = parsedCount
                                        )
                                    )
                                }
                            }
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("settings_autoprune_save_button")
                    ) {
                        Text("Save & Prune Now")
                    }
                }
            }

            HorizontalDivider()

            OutlinedButton(
                onClick = {
                    runCatching {
                        val intent = Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
                            putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
                            if (context !is Activity) {
                                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                            }
                        }
                        context.startActivity(intent)
                    }
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("settings_notification_channels_button")
            ) {
                Text("Notification Channels")
            }

            OutlinedButton(
                onClick = { showClearInboxConfirm = true },
                colors = ButtonDefaults.outlinedButtonColors(
                    contentColor = MaterialTheme.colorScheme.error
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("settings_clear_inbox_button")
            ) {
                Text("Clear Inbox")
            }
        }
    }
}
