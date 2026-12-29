package work.miron.ting.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.unit.dp
import work.miron.ting.config.TingPreferences
import work.miron.ting.config.TopicSubscriptionState
import work.miron.ting.fcm.ServerHeartbeatStatus
import work.miron.ting.fcm.updateInstruction
import work.miron.ting.ui.theme.appendTingBrand

private enum class HealthItemStatus {
    OK,
    PENDING,
    WARN,
}

@Composable
fun SetupHealthChecklist(
    hasFirebaseConfig: Boolean,
    hasNotificationPermission: Boolean,
    subscriptionState: TopicSubscriptionState,
    subscribedTopics: List<String> = listOf(TingPreferences.DEFAULT_TOPIC),
    failedTopics: List<String> = emptyList(),
    hasExactAlarmPermission: Boolean,
    serverHeartbeats: List<ServerHeartbeatStatus> = emptyList(),
    heartbeatBaselineStale: Boolean = false,
    onForgetHeartbeatServer: ((String) -> Unit)? = null,
    onRequestNotificationPermission: (() -> Unit)? = null,
    onRetryTopicSubscription: (() -> Unit)? = null,
    onRequestExactAlarmPermission: (() -> Unit)? = null,
    onSendTestNotification: (() -> Unit)? = null,
    showFeedback: ((String) -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    var testNotificationStatus by remember { mutableStateOf<String?>(null) }
    var pendingForgetServerId by remember { mutableStateOf<String?>(null) }

    pendingForgetServerId?.let { serverId ->
        AlertDialog(
            onDismissRequest = { pendingForgetServerId = null },
            title = { Text("Forget heartbeat for '$serverId'?") },
            text = {
                Text(
                    buildAnnotatedString {
                        append(
                            "Use this when a server has been retired or renamed. Stops tracking this server " +
                                "and clears its stale heartbeat warnings. If it sends a heartbeat again, ",
                        )
                        appendTingBrand()
                        append(" will automatically track it again.")
                    },
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        pendingForgetServerId = null
                        onForgetHeartbeatServer?.invoke(serverId)
                    },
                    modifier = Modifier.testTag("confirm_forget_heartbeat_$serverId"),
                ) {
                    Text("Forget")
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { pendingForgetServerId = null },
                    modifier = Modifier.testTag("cancel_forget_heartbeat_$serverId"),
                ) {
                    Text("Cancel")
                }
            },
        )
    }

    Card(
        modifier =
            modifier
                .fillMaxWidth()
                .testTag("setup_health_checklist"),
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text(
                text = "Health & diagnostics",
                style = MaterialTheme.typography.titleMedium,
            )
            HealthChecklistRow(
                label = "Firebase Config",
                statusText = if (hasFirebaseConfig) "Loaded" else "Missing",
                status = if (hasFirebaseConfig) HealthItemStatus.OK else HealthItemStatus.WARN,
                testTag = "health_item_firebase_config",
            )
            HealthChecklistRow(
                label = "Notification permission",
                statusText = if (hasNotificationPermission) "Granted" else "Denied",
                status = if (hasNotificationPermission) HealthItemStatus.OK else HealthItemStatus.WARN,
                actionLabel =
                    if (!hasNotificationPermission && onRequestNotificationPermission != null) "Grant" else null,
                onAction = onRequestNotificationPermission,
                testTag = "health_item_post_notifications",
            )
            val topicsLabel = subscribedTopics.joinToString(", ").ifEmpty { "none" }
            val failedLabel = failedTopics.joinToString(", ").ifEmpty { "none" }
            val (topicLabel, topicStatus) =
                when (subscriptionState) {
                    TopicSubscriptionState.SUBSCRIBED -> topicsLabel to HealthItemStatus.OK
                    TopicSubscriptionState.PENDING -> topicsLabel to HealthItemStatus.PENDING
                    TopicSubscriptionState.FAILED -> failedLabel to HealthItemStatus.WARN
                }
            val topicStatusText = "${subscriptionState.statusLabel()} ($topicLabel)"
            HealthChecklistRow(
                label = "Topic subscription",
                statusText = topicStatusText,
                status = topicStatus,
                actionLabel =
                    if (subscriptionState == TopicSubscriptionState.FAILED && onRetryTopicSubscription != null) {
                        "Retry"
                    } else {
                        null
                    },
                onAction = onRetryTopicSubscription,
                testTag = "health_item_topic_subscription",
            )
            HealthChecklistRow(
                label = "Exact-alarm (Snooze)",
                statusText = if (hasExactAlarmPermission) "Granted" else "Needs permission",
                status = if (hasExactAlarmPermission) HealthItemStatus.OK else HealthItemStatus.WARN,
                actionLabel = if (!hasExactAlarmPermission && onRequestExactAlarmPermission != null) "Allow" else null,
                onAction = onRequestExactAlarmPermission,
                testTag = "health_item_exact_alarm",
            )
            if (hasFirebaseConfig) {
                if (serverHeartbeats.isEmpty()) {
                    val (heartbeatText, heartbeatStatus) =
                        if (heartbeatBaselineStale) {
                            "Stale (none received)" to HealthItemStatus.WARN
                        } else {
                            "Waiting (12h cadence)" to HealthItemStatus.PENDING
                        }
                    HealthChecklistRow(
                        label = "Server heartbeat",
                        statusText = heartbeatText,
                        status = heartbeatStatus,
                        testTag = "health_item_heartbeat",
                    )
                } else {
                    serverHeartbeats.forEach { server ->
                        val (statusText, status) =
                            when {
                                server.lastHeartbeatEpochMs == 0L ->
                                    "Waiting (no heartbeat yet)" to HealthItemStatus.PENDING
                                server.isStale ->
                                    heartbeatStaleLabel(server.lastHeartbeatEpochMs) to HealthItemStatus.WARN
                                else ->
                                    formatRelativeAge(server.lastHeartbeatEpochMs) to HealthItemStatus.OK
                            }
                        HealthChecklistRow(
                            label = "Heartbeat (${server.serverId})",
                            statusText = statusText,
                            status = status,
                            actionLabel = if (onForgetHeartbeatServer != null) "Forget" else null,
                            onAction = onForgetHeartbeatServer?.let { { pendingForgetServerId = server.serverId } },
                            testTag = "health_item_heartbeat_${server.serverId}",
                        )
                        server.schemaStatus?.let { mismatch ->
                            HealthChecklistRow(
                                label = "Schema (${server.serverId})",
                                statusText = mismatch.updateInstruction(),
                                status = HealthItemStatus.WARN,
                                testTag = "health_item_schema_${server.serverId}",
                            )
                        }
                    }
                }
            }
            Text(
                text =
                    buildAnnotatedString {
                        append("Note: Force-stopping ")
                        appendTingBrand()
                        append(
                            " in Android Settings stops both push delivery " +
                                "and local heartbeat checks until reopened.",
                        )
                    },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 4.dp),
            )
            if (onSendTestNotification != null) {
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
                        val msg = "Test notification sent"
                        testNotificationStatus = msg
                        showFeedback?.invoke(msg)
                    },
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .padding(top = 4.dp)
                            .testTag("settings_send_test_notification_button"),
                ) {
                    Text("Send test notification")
                }
            }
        }
    }
}

private fun formatRelativeAge(epochMs: Long): String =
    formatRelativeTimestamp(epochMs).replaceFirstChar {
        it.uppercase()
    }

private fun heartbeatStaleLabel(lastHeartbeatEpochMs: Long): String =
    if (lastHeartbeatEpochMs > 0L) {
        "Stale (${formatRelativeAge(lastHeartbeatEpochMs)})"
    } else {
        "Stale (none received)"
    }

@Composable
private fun HealthChecklistRow(
    label: String,
    statusText: String,
    status: HealthItemStatus,
    testTag: String,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
) {
    val icon =
        when (status) {
            HealthItemStatus.OK -> Icons.Default.CheckCircle
            HealthItemStatus.PENDING -> Icons.Default.Schedule
            HealthItemStatus.WARN -> Icons.Default.Warning
        }
    val tint =
        when (status) {
            HealthItemStatus.OK -> MaterialTheme.colorScheme.primary
            HealthItemStatus.PENDING -> MaterialTheme.colorScheme.onSurfaceVariant
            HealthItemStatus.WARN -> MaterialTheme.colorScheme.error
        }

    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .testTag(testTag),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Icon(
            imageVector = icon,
            contentDescription = statusText,
            tint = tint,
            modifier = Modifier.size(16.dp),
        )
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            modifier = Modifier.weight(1f),
        )
        Text(
            text = statusText,
            style = MaterialTheme.typography.labelSmall,
            color = tint,
        )
        if (actionLabel != null && onAction != null) {
            TextButton(
                onClick = onAction,
                contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp),
            ) {
                Text(
                    text = actionLabel,
                    style = MaterialTheme.typography.labelSmall,
                )
            }
        }
    }
}
