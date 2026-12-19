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
import androidx.compose.material3.Card
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import work.miron.ting.config.TingPreferences
import work.miron.ting.config.TopicSubscriptionState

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
    topicSubscriptionStates: Map<String, TopicSubscriptionState> = emptyMap(),
    hasExactAlarmPermission: Boolean,
    onRequestNotificationPermission: (() -> Unit)? = null,
    onRetryTopicSubscription: (() -> Unit)? = null,
    onRequestExactAlarmPermission: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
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
                text = "Setup & Health Checklist",
                style = MaterialTheme.typography.titleSmall,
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
            val failedTopics =
                subscribedTopics.filter {
                    topicSubscriptionStates[it] == TopicSubscriptionState.FAILED
                }
            val topicsLabel = subscribedTopics.joinToString(", ").ifEmpty { "none" }
            val failedLabel = failedTopics.ifEmpty { subscribedTopics }.joinToString(", ")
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
        }
    }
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
