package work.miron.ting.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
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

@Composable
internal fun SettingsPrivacyCard(
    privacy: SettingsPrivacyState,
    onSendTestNotification: () -> Unit,
    showFeedback: (String) -> Unit,
) {
    var testNotificationStatus by remember { mutableStateOf<String?>(null) }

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
                    checked = privacy.redactLockScreen,
                    onCheckedChange = privacy.onToggleRedactLockScreen,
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
                        text = "Insistent high or urgent sound",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    Text(
                        text = "Repeats sound for high or urgent Priority alerts (FLAG_INSISTENT).",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Switch(
                    checked = privacy.insistentHighPriority,
                    onCheckedChange = privacy.onToggleInsistentHighPriority,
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
}
