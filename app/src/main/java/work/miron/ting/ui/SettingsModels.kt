package work.miron.ting.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import work.miron.ting.config.QuietHoursConfig
import work.miron.ting.config.RetentionPreferences
import work.miron.ting.config.SettingsBackup
import work.miron.ting.config.TopicsState
import work.miron.ting.data.AlertEntity
import work.miron.ting.data.MutedSourceEntity
import work.miron.ting.fcm.ServerHeartbeatStatus

data class SettingsPrivacyState(
    val redactLockScreen: Boolean = false,
    val onToggleRedactLockScreen: (Boolean) -> Unit = {},
    val insistentUrgent: Boolean = false,
    val onToggleInsistentUrgent: (Boolean) -> Unit = {},
    val urgentBypassesDnd: Boolean = true,
    val onToggleUrgentBypassesDnd: (Boolean) -> Unit = {},
    val hasNotificationPolicyAccess: Boolean = false,
)

data class SettingsHealthState(
    val hasNotificationPermission: Boolean = true,
    val onRequestNotificationPermission: () -> Unit = {},
    val hasExactAlarmPermission: Boolean = true,
    val onRequestExactAlarmPermission: () -> Unit = {},
    val serverHeartbeats: List<ServerHeartbeatStatus> = emptyList(),
    val heartbeatBaselineStale: Boolean = false,
    val onForgetHeartbeatServer: ((String) -> Unit)? = null,
    val topicsState: TopicsState = TopicsState(),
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
    val onRestoreBackup: suspend (SettingsBackup) -> Unit = {},
)

@Composable
internal fun SettingsSwitchRow(
    title: String,
    description: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    testTag: String,
    enabled: Boolean = true,
    titleStyle: TextStyle = MaterialTheme.typography.bodyMedium,
    endPadding: Dp = 12.dp,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = endPadding)) {
            Text(text = title, style = titleStyle)
            Text(
                text = description,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            enabled = enabled,
            modifier = Modifier.testTag(testTag),
        )
    }
}
