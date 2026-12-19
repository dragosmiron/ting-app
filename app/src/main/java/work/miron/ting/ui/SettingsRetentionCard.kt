package work.miron.ting.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import work.miron.ting.config.RetentionPreferences

@Composable
internal fun SettingsRetentionCard(
    preferences: RetentionPreferences,
    onSave: (RetentionPreferences) -> Unit,
    statusMessage: String?,
) {
    var retentionEnabled by remember(preferences) { mutableStateOf(preferences.enabled) }
    var maxAgeInput by remember(preferences) { mutableStateOf(preferences.maxAgeDays?.toString().orEmpty()) }
    var maxCountInput by remember(preferences) { mutableStateOf(preferences.maxCount?.toString().orEmpty()) }
    var retentionError by remember { mutableStateOf<String?>(null) }

    Card(modifier = Modifier.fillMaxWidth()) {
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
                        text = "Auto-Prune Read Alerts",
                        style = MaterialTheme.typography.titleMedium,
                    )
                    Text(
                        text = "Only read alerts are deleted. Unread alerts are never pruned.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Switch(
                    checked = retentionEnabled,
                    onCheckedChange = {
                        retentionEnabled = it
                        retentionError = null
                    },
                    modifier = Modifier.testTag("settings_autoprune_switch"),
                )
            }

            OutlinedTextField(
                value = maxAgeInput,
                onValueChange = {
                    maxAgeInput = it
                    retentionError = null
                },
                enabled = retentionEnabled,
                label = { Text("Max age (days, optional)") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .testTag("settings_autoprune_max_age_input"),
            )

            OutlinedTextField(
                value = maxCountInput,
                onValueChange = {
                    maxCountInput = it
                    retentionError = null
                },
                enabled = retentionEnabled,
                label = { Text("Max alert count (optional)") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .testTag("settings_autoprune_max_count_input"),
            )

            retentionError?.let { error ->
                Text(
                    text = error,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.testTag("settings_autoprune_error"),
                )
            }

            statusMessage?.let { msg ->
                Text(
                    text = msg,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.testTag("settings_autoprune_status"),
                )
            }

            OutlinedButton(
                onClick = {
                    val ageTrimmed = maxAgeInput.trim()
                    val countTrimmed = maxCountInput.trim()
                    val parsedAge =
                        if (ageTrimmed.isEmpty()) {
                            null
                        } else {
                            ageTrimmed.toIntOrNull()?.takeIf { it > 0 }
                        }
                    val parsedCount =
                        if (countTrimmed.isEmpty()) {
                            null
                        } else {
                            countTrimmed.toIntOrNull()?.takeIf { it > 0 }
                        }

                    when {
                        ageTrimmed.isNotEmpty() && parsedAge == null -> {
                            retentionError = "Max age must be a positive number of days."
                        }
                        countTrimmed.isNotEmpty() && parsedCount == null -> {
                            retentionError = "Max alert count must be a positive number."
                        }
                        retentionEnabled && parsedAge == null && parsedCount == null -> {
                            retentionError = "Set max age in days or max alert count."
                        }
                        else -> {
                            retentionError = null
                            onSave(
                                RetentionPreferences(
                                    enabled = retentionEnabled,
                                    maxAgeDays = parsedAge,
                                    maxCount = parsedCount,
                                ),
                            )
                        }
                    }
                },
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .testTag("settings_autoprune_save_button"),
            ) {
                Text("Save & Prune Now")
            }
        }
    }
}
