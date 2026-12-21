package work.miron.ting.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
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
                text = "Privacy & diagnostics",
                style = MaterialTheme.typography.titleMedium,
            )
            SettingsSwitchRow(
                title = "Hide alert details on lock screen",
                description = "Shows a generic notification on the lock screen.",
                checked = privacy.redactLockScreen,
                onCheckedChange = privacy.onToggleRedactLockScreen,
                testTag = "settings_redact_lock_screen_switch",
            )
            SettingsSwitchRow(
                title = "Insistent urgent sound",
                description = "Repeats sound for urgent alerts.",
                checked = privacy.insistentUrgent,
                onCheckedChange = privacy.onToggleInsistentUrgent,
                testTag = "settings_insistent_urgent_switch",
            )
            SettingsSwitchRow(
                title = "Urgent bypasses Do Not Disturb",
                description = "Allows urgent alerts to bypass phone Do Not Disturb.",
                checked = privacy.urgentBypassesDnd,
                onCheckedChange = privacy.onToggleUrgentBypassesDnd,
                enabled = privacy.hasNotificationPolicyAccess,
                testTag = "settings_urgent_bypasses_dnd_switch",
            )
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
