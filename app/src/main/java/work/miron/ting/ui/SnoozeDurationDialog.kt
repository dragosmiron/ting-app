package work.miron.ting.ui

import androidx.compose.runtime.Composable
import work.miron.ting.fcm.SnoozePreset

@Composable
fun SnoozeDurationDialog(
    onDismiss: () -> Unit,
    onSelectPreset: (SnoozePreset) -> Unit,
) {
    DurationOptionDialog(
        title = "Snooze alert",
        description = "Dismiss the notification now and remind me later.",
        options =
            listOf(
                DurationOption(SnoozePreset.MINUTES_15.label, "snooze_duration_15m", SnoozePreset.MINUTES_15),
                DurationOption(SnoozePreset.HOURS_1.label, "snooze_duration_1h", SnoozePreset.HOURS_1),
                DurationOption(SnoozePreset.HOURS_3.label, "snooze_duration_3h", SnoozePreset.HOURS_3),
                DurationOption(SnoozePreset.TOMORROW.label, "snooze_duration_tomorrow", SnoozePreset.TOMORROW),
            ),
        cancelTestTag = "snooze_duration_cancel",
        onDismiss = onDismiss,
        onSelect = onSelectPreset,
    )
}
