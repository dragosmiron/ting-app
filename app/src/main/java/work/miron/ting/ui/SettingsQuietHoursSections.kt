package work.miron.ting.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import work.miron.ting.config.QuietHoursConfig
import work.miron.ting.data.MutedSourceEntity
import java.time.LocalTime
import java.util.Locale

private enum class QuietTimeField {
    START,
    END,
}

@Composable
internal fun SettingsQuietHoursCard(
    config: QuietHoursConfig,
    onUpdate: (QuietHoursConfig) -> Unit,
) {
    var editingField by remember { mutableStateOf<QuietTimeField?>(null) }

    editingField?.let { field ->
        val initialMinutes =
            when (field) {
                QuietTimeField.START -> config.startMinuteOfDay
                QuietTimeField.END -> config.endMinuteOfDay
            }
        QuietHoursTimeDialog(
            title = if (field == QuietTimeField.START) "Quiet Hours Start (HH:MM)" else "Quiet Hours End (HH:MM)",
            initialMinuteOfDay = initialMinutes,
            onDismiss = { editingField = null },
            onConfirm = { newMinuteOfDay ->
                val updated =
                    when (field) {
                        QuietTimeField.START -> config.copy(startMinuteOfDay = newMinuteOfDay)
                        QuietTimeField.END -> config.copy(endMinuteOfDay = newMinuteOfDay)
                    }
                onUpdate(updated)
                editingField = null
            },
        )
    }

    Card(
        modifier =
            Modifier
                .fillMaxWidth()
                .testTag("settings_quiet_hours_section"),
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Quiet Hours",
                        style = MaterialTheme.typography.titleMedium,
                    )
                    Text(
                        text = "Suppress notifications daily while saving alerts",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Switch(
                    checked = config.enabled,
                    onCheckedChange = { enabled -> onUpdate(config.copy(enabled = enabled)) },
                    modifier = Modifier.testTag("settings_quiet_hours_switch"),
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedButton(
                    onClick = { editingField = QuietTimeField.START },
                    modifier =
                        Modifier
                            .weight(1f)
                            .testTag("settings_quiet_hours_start_button"),
                ) {
                    Text("Start: ${formatMinuteOfDay(config.startMinuteOfDay)}")
                }
                OutlinedButton(
                    onClick = { editingField = QuietTimeField.END },
                    modifier =
                        Modifier
                            .weight(1f)
                            .testTag("settings_quiet_hours_end_button"),
                ) {
                    Text("End: ${formatMinuteOfDay(config.endMinuteOfDay)}")
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Allow high or urgent bypass",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    Text(
                        text = "High or urgent priority alerts still notify during Quiet Hours",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Switch(
                    checked = config.allowHighPriorityBypass,
                    onCheckedChange = { bypass ->
                        onUpdate(config.copy(allowHighPriorityBypass = bypass))
                    },
                    modifier = Modifier.testTag("settings_quiet_hours_bypass_switch"),
                )
            }
        }
    }
}

@Composable
internal fun SettingsMutedSourcesCard(
    mutedSources: List<MutedSourceEntity>,
    onUnmuteSource: (String) -> Unit,
    showFeedback: (String) -> Unit,
) {
    Card(
        modifier =
            Modifier
                .fillMaxWidth()
                .testTag("settings_muted_sources_section"),
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = "Muted Sources",
                style = MaterialTheme.typography.titleMedium,
            )
            if (mutedSources.isEmpty()) {
                Text(
                    text = "No muted sources",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.testTag("settings_no_muted_sources"),
                )
            } else {
                mutedSources.forEach { muted ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            MonospaceText(
                                text = muted.source,
                                style = MaterialTheme.typography.bodyMedium,
                            )
                            val until = muted.mutedUntilEpochMs
                            Text(
                                text =
                                    if (until == null) {
                                        "Until unmuted"
                                    } else {
                                        "Until ${formatTimestamp(until)}"
                                    },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        TextButton(
                            onClick = {
                                onUnmuteSource(muted.source)
                                showFeedback("Unmuted ${muted.source}.")
                            },
                            modifier = Modifier.testTag("settings_unmute_${muted.source}"),
                        ) {
                            Text("Unmute")
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun QuietHoursTimeDialog(
    title: String,
    initialMinuteOfDay: Int,
    onDismiss: () -> Unit,
    onConfirm: (Int) -> Unit,
) {
    var text by remember(initialMinuteOfDay) { mutableStateOf(formatMinuteOfDay(initialMinuteOfDay)) }
    var error by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = text,
                    onValueChange = {
                        text = it
                        error = null
                    },
                    label = { Text("24-hour time (HH:MM)") },
                    singleLine = true,
                    isError = error != null,
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .testTag("quiet_hours_time_input"),
                )
                error?.let {
                    Text(
                        text = it,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    val parsed = parseMinuteOfDay(text)
                    if (parsed == null) {
                        error = "Enter a valid time between 00:00 and 23:59"
                    } else {
                        onConfirm(parsed)
                    }
                },
                modifier = Modifier.testTag("quiet_hours_time_confirm"),
            ) {
                Text("Save")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        },
    )
}

private const val MINUTES_PER_HOUR = 60
private const val MAX_HOUR = 23

private fun formatMinuteOfDay(minuteOfDay: Int): String {
    val clamped = minuteOfDay.coerceIn(0, (MAX_HOUR + 1) * MINUTES_PER_HOUR - 1)
    return String.format(Locale.US, "%02d:%02d", clamped / MINUTES_PER_HOUR, clamped % MINUTES_PER_HOUR)
}

private fun parseMinuteOfDay(raw: String): Int? {
    val parts = raw.trim().split(":")
    return if (parts.size == 2) {
        val hour = parts[0].toIntOrNull()
        val minute = parts[1].toIntOrNull()
        if (hour != null && minute != null) {
            runCatching { LocalTime.of(hour, minute) }.getOrNull()?.let { it.hour * MINUTES_PER_HOUR + it.minute }
        } else {
            null
        }
    } else {
        null
    }
}
