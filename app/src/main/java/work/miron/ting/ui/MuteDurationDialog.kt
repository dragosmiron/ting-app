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
import java.util.concurrent.TimeUnit

private val ONE_HOUR_MS = TimeUnit.HOURS.toMillis(1)
private val EIGHT_HOURS_MS = TimeUnit.HOURS.toMillis(8)

internal data class DurationOption<T>(
    val label: String,
    val testTag: String,
    val value: T,
)

@Composable
internal fun <T> DurationOptionDialog(
    title: String,
    description: String,
    options: List<DurationOption<T>>,
    cancelTestTag: String,
    onDismiss: () -> Unit,
    onSelect: (T) -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(description)
                options.forEach { option ->
                    OutlinedButton(
                        onClick = { onSelect(option.value) },
                        modifier =
                            Modifier
                                .fillMaxWidth()
                                .testTag(option.testTag),
                    ) {
                        Text(option.label)
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.testTag(cancelTestTag),
            ) {
                Text("Cancel")
            }
        },
    )
}

@Composable
fun MuteDurationDialog(
    source: String,
    onDismiss: () -> Unit,
    onSelectDuration: (durationMs: Long?) -> Unit,
) {
    DurationOptionDialog(
        title = "Mute $source",
        description = "Notifications from this source will be suppressed, while alerts still save to your inbox.",
        options =
            listOf(
                DurationOption("1 hour", "mute_duration_1h", ONE_HOUR_MS),
                DurationOption("8 hours", "mute_duration_8h", EIGHT_HOURS_MS),
                DurationOption("Until unmuted", "mute_duration_indefinite", null),
            ),
        cancelTestTag = "mute_duration_cancel",
        onDismiss = onDismiss,
        onSelect = onSelectDuration,
    )
}
