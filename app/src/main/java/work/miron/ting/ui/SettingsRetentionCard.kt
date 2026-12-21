package work.miron.ting.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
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
    var archiveMaxAgeInput by remember(preferences) {
        mutableStateOf((preferences.archiveMaxAgeDays ?: RetentionPreferences.DEFAULT_ARCHIVE_MAX_AGE_DAYS).toString())
    }
    var retentionError by remember { mutableStateOf<String?>(null) }

    Card(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            SettingsSwitchRow(
                title = "Auto-prune read alerts",
                description = "Read alerts past the retention age are archived. Unread alerts are never pruned.",
                checked = retentionEnabled,
                onCheckedChange = {
                    retentionEnabled = it
                    retentionError = null
                },
                testTag = "settings_autoprune_switch",
                titleStyle = MaterialTheme.typography.titleMedium,
                endPadding = 0.dp,
            )

            RetentionNumberField(
                value = maxAgeInput,
                onValueChange = {
                    maxAgeInput = it
                    retentionError = null
                },
                enabled = retentionEnabled,
                label = "Max age (days, optional)",
                testTag = "settings_autoprune_max_age_input",
            )
            RetentionNumberField(
                value = maxCountInput,
                onValueChange = {
                    maxCountInput = it
                    retentionError = null
                },
                enabled = retentionEnabled,
                label = "Max alert count (optional)",
                testTag = "settings_autoprune_max_count_input",
            )
            RetentionNumberField(
                value = archiveMaxAgeInput,
                onValueChange = {
                    archiveMaxAgeInput = it
                    retentionError = null
                },
                enabled = retentionEnabled,
                label = "Archive retention (days, 0 = never)",
                testTag = "settings_autoprune_archive_max_age_input",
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
                    val archiveAgeTrimmed = archiveMaxAgeInput.trim()
                    val parsedAge = parseRetentionInt(ageTrimmed, minValue = 1, defaultValue = null)
                    val parsedCount = parseRetentionInt(countTrimmed, minValue = 1, defaultValue = null)
                    val parsedArchiveAge =
                        parseRetentionInt(
                            archiveAgeTrimmed,
                            minValue = 0,
                            defaultValue = RetentionPreferences.DEFAULT_ARCHIVE_MAX_AGE_DAYS,
                        )

                    when {
                        ageTrimmed.isNotEmpty() && parsedAge == null -> {
                            retentionError = "Max age must be a positive number of days."
                        }
                        countTrimmed.isNotEmpty() && parsedCount == null -> {
                            retentionError = "Max alert count must be a positive number."
                        }
                        archiveAgeTrimmed.isNotEmpty() && parsedArchiveAge == null -> {
                            retentionError = "Archive retention must be a number of days."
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
                                    archiveMaxAgeDays =
                                        parsedArchiveAge ?: RetentionPreferences.DEFAULT_ARCHIVE_MAX_AGE_DAYS,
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
                Text("Save & prune now")
            }
        }
    }
}

@Composable
private fun RetentionNumberField(
    value: String,
    onValueChange: (String) -> Unit,
    enabled: Boolean,
    label: String,
    testTag: String,
) {
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        enabled = enabled,
        label = { Text(label) },
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
        modifier =
            Modifier
                .fillMaxWidth()
                .testTag(testTag),
    )
}

private fun parseRetentionInt(
    trimmed: String,
    minValue: Int,
    defaultValue: Int?,
): Int? = if (trimmed.isEmpty()) defaultValue else trimmed.toIntOrNull()?.takeIf { it >= minValue }
