package work.miron.ting.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.unit.dp
import work.miron.ting.config.FirebaseConfig
import work.miron.ting.config.GoogleServicesParser
import work.miron.ting.config.SettingsBackup
import work.miron.ting.ui.theme.appendTingBrand

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun OnboardingScreen(
    onConfigSaved: (FirebaseConfig) -> Unit,
    onRestoreBackup: suspend (SettingsBackup) -> Unit,
) {
    var backupError by remember { mutableStateOf<String?>(null) }
    var backupStatus by remember { mutableStateOf<String?>(null) }

    val restoreBackupLauncher =
        rememberRestoreBackupLauncher(
            onRestoreSettingsBackup = onRestoreBackup,
            onRestored = { backup ->
                backupError = null
                backupStatus =
                    if (backup.firebaseConfig == null) {
                        "Settings restored from backup. Add your Firebase Config to continue."
                    } else {
                        null
                    }
            },
            onError = { msg ->
                backupStatus = null
                backupError = msg
            },
            onStart = {
                backupError = null
                backupStatus = null
            },
        )

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        buildAnnotatedString {
                            append("Set up ")
                            appendTingBrand()
                        },
                    )
                },
            )
        },
    ) { innerPadding ->
        Column(
            modifier =
                Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
                    .padding(16.dp)
                    .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = "Bring Your Own Firebase",
                style = MaterialTheme.typography.headlineSmall,
            )
            Text(
                text =
                    "Register Android package '${GoogleServicesParser.DEFAULT_PACKAGE_NAME}' " +
                        "in your Firebase project (leave SHA-1 blank), download google-services.json, " +
                        "and import it below.",
                style = MaterialTheme.typography.bodyMedium,
            )

            FirebaseConfigEditor(
                initialConfig = null,
                importButtonLabel = "Import google-services.json",
                importButtonTag = "import_google_services_button",
                manualToggleTag = "toggle_manual_entry_button",
                manualSaveLabel = "Save & connect",
                manualSaveTag = "save_manual_config_button",
                errorTag = "onboarding_error",
                onConfigSubmitted = { config ->
                    backupError = null
                    backupStatus = null
                    onConfigSaved(config)
                },
            )

            HorizontalDivider(modifier = Modifier.padding(top = 4.dp))

            Text(
                text = "Restoring an existing setup?",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            backupError?.let { err ->
                FeedbackBannerCard(
                    message = err,
                    isError = true,
                    tag = "onboarding_backup_error",
                )
            }

            if (backupError == null && backupStatus != null) {
                FeedbackBannerCard(
                    message = backupStatus.orEmpty(),
                    isError = false,
                    tag = "onboarding_backup_status",
                )
            }

            OutlinedButton(
                onClick = { restoreBackupLauncher.launch(arrayOf("application/json", "*/*")) },
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .testTag("onboarding_restore_backup_button"),
            ) {
                Text("Restore from backup")
            }
        }
    }
}
