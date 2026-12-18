package work.miron.ting.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import work.miron.ting.config.FirebaseConfig
import work.miron.ting.config.GoogleServicesParser

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun OnboardingScreen(onConfigSaved: (FirebaseConfig) -> Unit) {
    Scaffold(
        topBar = {
            TopAppBar(title = { Text("Set up Ting") })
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
                manualSaveLabel = "Save & Connect",
                manualSaveTag = "save_manual_config_button",
                errorTag = "onboarding_error",
                onConfigSubmitted = onConfigSaved,
            )
        }
    }
}
