package work.miron.ting.ui

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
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
import work.miron.ting.config.FirebaseConfig
import work.miron.ting.config.GoogleServicesParser

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun OnboardingScreen(
    onConfigSaved: (FirebaseConfig) -> Unit
) {
    val context = LocalContext.current
    var showManualForm by remember { mutableStateOf(false) }
    var projectId by remember { mutableStateOf("") }
    var applicationId by remember { mutableStateOf("") }
    var apiKey by remember { mutableStateOf("") }
    var gcmSenderId by remember { mutableStateOf("") }
    var errorMessage by remember { mutableStateOf<String?>(null) }

    val filePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        val rawJson = runCatching {
            context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
        }.getOrNull()

        if (rawJson == null) {
            errorMessage = "Unable to read the selected file."
            return@rememberLauncherForActivityResult
        }

        GoogleServicesParser.parse(rawJson)
            .onSuccess { parsed ->
                errorMessage = null
                onConfigSaved(parsed)
            }
            .onFailure { err ->
                errorMessage = err.message ?: "Invalid google-services.json"
            }
    }

    Scaffold(
        topBar = {
            TopAppBar(title = { Text("Set up Ting") })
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
            Text(
                text = "Bring Your Own Firebase",
                style = MaterialTheme.typography.headlineSmall
            )
            Text(
                text = "Register Android package '${GoogleServicesParser.DEFAULT_PACKAGE_NAME}' " +
                    "in your Firebase project (leave SHA-1 blank), download google-services.json, " +
                    "and import it below.",
                style = MaterialTheme.typography.bodyMedium
            )

            errorMessage?.let { err ->
                Card(
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.errorContainer
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("onboarding_error")
                ) {
                    Text(
                        text = err,
                        color = MaterialTheme.colorScheme.onErrorContainer,
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.padding(12.dp)
                    )
                }
            }

            Button(
                onClick = { filePicker.launch(arrayOf("application/json", "*/*")) },
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("import_google_services_button")
            ) {
                Text("Import google-services.json")
            }

            OutlinedButton(
                onClick = { showManualForm = !showManualForm },
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("toggle_manual_entry_button")
            ) {
                Text(if (showManualForm) "Hide manual entry" else "Enter Firebase fields manually")
            }

            if (showManualForm) {
                Spacer(modifier = Modifier.height(4.dp))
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
                    label = { Text("Application ID (mobilesdk_app_id)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = apiKey,
                    onValueChange = { apiKey = it },
                    label = { Text("API Key (current_key)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = gcmSenderId,
                    onValueChange = { gcmSenderId = it },
                    label = { Text("GCM Sender ID (project_number)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                Button(
                    onClick = {
                        val manual = FirebaseConfig(
                            projectId = projectId.trim(),
                            applicationId = applicationId.trim(),
                            apiKey = apiKey.trim(),
                            gcmSenderId = gcmSenderId.trim()
                        )
                        if (!manual.isValid()) {
                            errorMessage = "All Firebase fields are required."
                        } else {
                            errorMessage = null
                            onConfigSaved(manual)
                        }
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("save_manual_config_button")
                ) {
                    Text("Save & Connect")
                }
            }
        }
    }
}
