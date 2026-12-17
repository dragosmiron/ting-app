package work.miron.ting.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.unit.dp
import work.miron.ting.config.AndroidFirebaseInitializer
import work.miron.ting.config.FirebaseConfig

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    currentConfig: FirebaseConfig?,
    onSwapConfig: (FirebaseConfig) -> Unit,
    onBack: () -> Unit
) {
    var statusMessage by remember { mutableStateOf<String?>(null) }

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

            FirebaseConfigEditor(
                initialConfig = currentConfig,
                importButtonLabel = "Replace via google-services.json",
                importButtonTag = "settings_import_button",
                manualToggleTag = null,
                manualSaveLabel = "Save & Reconnect",
                manualSaveTag = "settings_save_manual_button",
                errorTag = "settings_error",
                statusMessage = statusMessage,
                statusTag = "settings_status",
                onConfigSubmitted = { updated ->
                    onSwapConfig(updated)
                    statusMessage = "Swapped Firebase project to '${updated.projectId}'."
                }
            )
        }
    }
}
