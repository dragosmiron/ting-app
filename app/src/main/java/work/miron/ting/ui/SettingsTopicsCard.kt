package work.miron.ting.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Card
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import work.miron.ting.config.TopicSubscriptionState
import work.miron.ting.config.isValidFcmTopic

@Composable
internal fun SettingsTopicsCard(
    subscribedTopics: List<String>,
    subscriptionState: TopicSubscriptionState,
    topicSubscriptionStates: Map<String, TopicSubscriptionState>,
    onAddTopic: (String) -> Unit,
    onRemoveTopic: (String) -> Unit,
    showFeedback: (String) -> Unit,
) {
    var topicInput by remember { mutableStateOf("") }
    var topicError by remember { mutableStateOf<String?>(null) }
    var topicStatusMessage by remember { mutableStateOf<String?>(null) }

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
                    val perTopicStatusLabel = perTopicState.statusLabel()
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
}
