package work.miron.ting.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import work.miron.ting.fcm.SnoozePreset

@Composable
fun SnoozeDurationDialog(
    onDismiss: () -> Unit,
    onSelectPreset: (SnoozePreset) -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Snooze alert") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Dismiss the notification now and remind me later.")
                OutlinedButton(
                    onClick = { onSelectPreset(SnoozePreset.MINUTES_15) },
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .testTag("snooze_duration_15m"),
                ) {
                    Text(SnoozePreset.MINUTES_15.label)
                }
                OutlinedButton(
                    onClick = { onSelectPreset(SnoozePreset.HOURS_1) },
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .testTag("snooze_duration_1h"),
                ) {
                    Text(SnoozePreset.HOURS_1.label)
                }
                OutlinedButton(
                    onClick = { onSelectPreset(SnoozePreset.HOURS_3) },
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .testTag("snooze_duration_3h"),
                ) {
                    Text(SnoozePreset.HOURS_3.label)
                }
                OutlinedButton(
                    onClick = { onSelectPreset(SnoozePreset.TOMORROW) },
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .testTag("snooze_duration_tomorrow"),
                ) {
                    Text(SnoozePreset.TOMORROW.label)
                }
            }
        },
        confirmButton = {},
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.testTag("snooze_duration_cancel"),
            ) {
                Text("Cancel")
            }
        },
    )
}
