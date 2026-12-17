package work.miron.ting.ui

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import work.miron.ting.config.AndroidFirebaseInitializer
import work.miron.ting.config.FirebaseConfig
import work.miron.ting.config.GoogleServicesParser

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    currentConfig: FirebaseConfig?,
    onSwapConfig: (FirebaseConfig) -> Unit,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    var showManualEdit by remember { mutableStateOf(false) }
    var projectId by remember(currentConfig) { mutableStateOf(currentConfig?.projectId.orEmpty()) }
    var applicationId by remember(currentConfig) { mutableStateOf(currentConfig?.applicationId.orEmpty()) }
    var apiKey by remember(currentConfig) { mutableStateOf(currentConfig?.apiKey.orEmpty()) }
    var gcmSenderId by remember(currentConfig) { mutableStateOf(currentConfig?.gcmSenderId.orEmpty()) }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var statusMessage by remember { mutableStateOf<String?>(null) }

    val filePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        val rawJson = runCatching {
            context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
        }.getOrNull()

        if (rawJson == null) {
            errorMessage = "Unable to read the selected file."
            statusMessage = null
            return@rememberLauncherForActivityResult
        }

        GoogleServicesParser.parse(rawJson)
            .onSuccess { parsed ->
                errorMessage = null
                onSwapConfig(parsed)
                statusMessage = "Swapped Firebase project to '${parsed.projectId}'."
            }
            .onFailure { err ->
                errorMessage = err.message ?: "Invalid google-services.json"
                statusMessage = null
            }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Settings") },
                navigationIcon = {
                    IconButton(
                        onClick = onBack,
                        modifier = Modifier.testTag("settings_back_button")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = "Back"
                        )
                    }
                }
            )
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .padding(16.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text(
                        text = "Current Firebase Config",
                        style = MaterialTheme.typography.titleMedium
                    )
                    Text(
                        text = "Project ID: ${currentConfig?.projectId ?: "Not configured"}",
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.testTag("settings_project_id")
                    )
                    Text(
                        text = "Topic: ${AndroidFirebaseInitializer.ALERTS_TOPIC}",
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.testTag("settings_topic")
                    )
                }
            }

            errorMessage?.let { err ->
                Card(
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.errorContainer
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("settings_error")
                ) {
                    Text(
                        text = err,
                        color = MaterialTheme.colorScheme.onErrorContainer,
                        modifier = Modifier.padding(12.dp)
                    )
                }
            }

            statusMessage?.let { msg ->
                Card(
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.secondaryContainer
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("settings_status")
                ) {
                    Text(
                        text = msg,
                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                        modifier = Modifier.padding(12.dp)
                    )
                }
            }

            Button(
                onClick = { filePicker.launch(arrayOf("application/json", "*/*")) },
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("settings_import_button")
            ) {
                Text("Replace via google-services.json")
            }

            OutlinedButton(
                onClick = { showManualEdit = !showManualEdit },
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(if (showManualEdit) "Hide manual fields" else "Edit Firebase fields manually")
            }

            if (showManualEdit) {
                OutlinedTextField(
                    value = projectId,
                    onValueChange = { projectId = it },
                    label = { Text("Project ID") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = applicationId,
                    onValueChange = { applicationId = it },
                    label = { Text("Application ID") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = apiKey,
                    onValueChange = { apiKey = it },
                    label = { Text("API Key") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = gcmSenderId,
                    onValueChange = { gcmSenderId = it },
                    label = { Text("GCM Sender ID") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Button(
                    onClick = {
                        val updated = FirebaseConfig(
                            projectId = projectId.trim(),
                            applicationId = applicationId.trim(),
                            apiKey = apiKey.trim(),
                            gcmSenderId = gcmSenderId.trim()
                        )
                        if (!updated.isValid()) {
                            errorMessage = "All Firebase fields are required."
                            statusMessage = null
                        } else {
                            errorMessage = null
                            onSwapConfig(updated)
                            statusMessage = "Swapped Firebase project to '${updated.projectId}'."
                        }
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("settings_save_manual_button")
                ) {
                    Text("Save & Reconnect")
                }
            }
        }
    }
}
