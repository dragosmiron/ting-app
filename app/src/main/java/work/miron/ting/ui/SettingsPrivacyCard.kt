package work.miron.ting.ui

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.provider.Settings
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp

@Composable
internal fun SettingsPrivacyCard(privacy: SettingsPrivacyState) {
    val context = LocalContext.current

    Card(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                text = "Notifications",
                style = MaterialTheme.typography.titleMedium,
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
                description =
                    if (privacy.hasNotificationPolicyAccess) {
                        "Allows urgent alerts to bypass phone Do Not Disturb."
                    } else {
                        "Requires Do Not Disturb access in Android settings."
                    },
                checked = privacy.urgentBypassesDnd,
                onCheckedChange = privacy.onToggleUrgentBypassesDnd,
                enabled = privacy.hasNotificationPolicyAccess,
                testTag = "settings_urgent_bypasses_dnd_switch",
            )
            if (!privacy.hasNotificationPolicyAccess) {
                OutlinedButton(
                    onClick = { launchSettings(context, Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS) },
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .testTag("settings_grant_dnd_access_button"),
                ) {
                    Text("Grant DND access")
                }
            }
            SettingsSwitchRow(
                title = "Hide alert details on lock screen",
                description = "Shows a generic notification on the lock screen.",
                checked = privacy.redactLockScreen,
                onCheckedChange = privacy.onToggleRedactLockScreen,
                testTag = "settings_redact_lock_screen_switch",
            )
            OutlinedButton(
                onClick = {
                    launchSettings(context, Settings.ACTION_APP_NOTIFICATION_SETTINGS) {
                        putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
                    }
                },
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .testTag("settings_notification_channels_button"),
            ) {
                Text("Notification settings")
            }
        }
    }
}

private fun launchSettings(
    context: Context,
    action: String,
    configure: Intent.() -> Unit = {},
) {
    runCatching {
        val intent =
            Intent(action).apply {
                configure()
                if (context !is Activity) {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
            }
        context.startActivity(intent)
    }
}
