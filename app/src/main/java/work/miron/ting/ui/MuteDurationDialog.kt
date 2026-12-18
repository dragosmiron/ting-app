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

private const val ONE_HOUR_MS = 3_600_000L
private const val EIGHT_HOURS_MS = 8 * ONE_HOUR_MS

@Composable
fun MuteDurationDialog(
    source: String,
    onDismiss: () -> Unit,
    onSelectDuration: (durationMs: Long?) -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Mute $source") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Notifications from this source will be suppressed, while alerts still save to your inbox.")
                OutlinedButton(
                    onClick = { onSelectDuration(ONE_HOUR_MS) },
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .testTag("mute_duration_1h"),
                ) {
                    Text("1 hour")
                }
                OutlinedButton(
                    onClick = { onSelectDuration(EIGHT_HOURS_MS) },
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .testTag("mute_duration_8h"),
                ) {
                    Text("8 hours")
                }
                OutlinedButton(
                    onClick = { onSelectDuration(null) },
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .testTag("mute_duration_indefinite"),
                ) {
                    Text("Until unmuted")
                }
            }
        },
        confirmButton = {},
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.testTag("mute_duration_cancel"),
            ) {
                Text("Cancel")
            }
        },
    )
}
