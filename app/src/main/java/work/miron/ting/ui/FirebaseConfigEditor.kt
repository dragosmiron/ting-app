package work.miron.ting.ui

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import work.miron.ting.config.FirebaseConfig
import work.miron.ting.config.GoogleServicesParser

/**
 * Shared BYOF Firebase Config importer and manual entry form used by Onboarding and Settings.
 */
@Composable
fun FirebaseConfigEditor(
    initialConfig: FirebaseConfig?,
    importButtonLabel: String,
    importButtonTag: String,
    manualToggleTag: String?,
    manualSaveLabel: String,
    manualSaveTag: String,
    errorTag: String,
    statusMessage: String? = null,
    statusTag: String? = null,
    onConfigSubmitted: (FirebaseConfig) -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var showManualForm by remember { mutableStateOf(false) }
    var projectId by remember(initialConfig) { mutableStateOf(initialConfig?.projectId.orEmpty()) }
    var applicationId by remember(initialConfig) { mutableStateOf(initialConfig?.applicationId.orEmpty()) }
    var apiKey by remember(initialConfig) { mutableStateOf(initialConfig?.apiKey.orEmpty()) }
    var gcmSenderId by remember(initialConfig) { mutableStateOf(initialConfig?.gcmSenderId.orEmpty()) }
    var errorMessage by remember { mutableStateOf<String?>(null) }

    val filePicker =
        rememberLauncherForActivityResult(
            contract = ActivityResultContracts.OpenDocument(),
        ) { uri: Uri? ->
            if (uri == null) return@rememberLauncherForActivityResult
            scope.launch {
                val rawResult =
                    withContext(Dispatchers.IO) {
                        readTextWithLimit(context, uri, MAX_BACKUP_BYTES)
                    }
                val rawJson =
                    rawResult.getOrElse { err ->
                        withContext(Dispatchers.Main) {
                            errorMessage = err.message ?: "Unable to read the selected file."
                        }
                        return@launch
                    }

                val parsedResult = withContext(Dispatchers.IO) { GoogleServicesParser.parse(rawJson) }
                withContext(Dispatchers.Main) {
                    parsedResult
                        .onSuccess { parsed ->
                            errorMessage = null
                            onConfigSubmitted(parsed)
                        }.onFailure { err ->
                            errorMessage = err.message ?: "Invalid google-services.json."
                        }
                }
            }
        }

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        errorMessage?.let { err ->
            Card(
                colors =
                    CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.errorContainer,
                    ),
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .testTag(errorTag),
            ) {
                Text(
                    text = err,
                    color = MaterialTheme.colorScheme.onErrorContainer,
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.padding(12.dp),
                )
            }
        }

        if (errorMessage == null && statusMessage != null) {
            Card(
                colors =
                    CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.secondaryContainer,
                    ),
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .let { if (statusTag != null) it.testTag(statusTag) else it },
            ) {
                Text(
                    text = statusMessage,
                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                    modifier = Modifier.padding(12.dp),
                )
            }
        }

        Button(
            onClick = { filePicker.launch(arrayOf("application/json", "*/*")) },
            modifier =
                Modifier
                    .fillMaxWidth()
                    .testTag(importButtonTag),
        ) {
            Text(importButtonLabel)
        }

        OutlinedButton(
            onClick = { showManualForm = !showManualForm },
            modifier =
                Modifier
                    .fillMaxWidth()
                    .let { if (manualToggleTag != null) it.testTag(manualToggleTag) else it },
        ) {
            Text(if (showManualForm) "Hide manual entry" else "Enter manually")
        }

        if (showManualForm) {
            OutlinedTextField(
                value = projectId,
                onValueChange = { projectId = it },
                label = { Text("Project ID") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                value = applicationId,
                onValueChange = { applicationId = it },
                label = { Text("Application ID (mobilesdk_app_id)") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                value = apiKey,
                onValueChange = { apiKey = it },
                label = { Text("API key (current_key)") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                value = gcmSenderId,
                onValueChange = { gcmSenderId = it },
                label = { Text("GCM Sender ID (project_number)") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            Button(
                onClick = {
                    val config =
                        FirebaseConfig(
                            projectId = projectId.trim(),
                            applicationId = applicationId.trim(),
                            apiKey = apiKey.trim(),
                            gcmSenderId = gcmSenderId.trim(),
                        )
                    if (!config.isValid()) {
                        errorMessage = "All Firebase fields are required."
                    } else {
                        errorMessage = null
                        onConfigSubmitted(config)
                    }
                },
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .testTag(manualSaveTag),
            ) {
                Text(manualSaveLabel)
            }
        }
    }
}
