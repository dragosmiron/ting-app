package work.miron.ting

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import work.miron.ting.ui.TingAppRoot
import work.miron.ting.ui.theme.TingTheme

class MainActivity : ComponentActivity() {

    private var deepLinkAlertId by mutableStateOf<Long?>(null)

    private val requestNotificationPermission = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { _ ->
        // Permission result handled; AndroidNotificationPresenter checks permission before notify().
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        deepLinkAlertId = extractAlertId(intent)
        requestNotificationPermissionIfNeeded()

        val app = application as TingApplication
        setContent {
            TingTheme {
                TingAppRoot(
                    alertDao = app.database.alertDao(),
                    configRepository = app.configRepository,
                    firebaseInitializer = app.firebaseInitializer,
                    deepLinkAlertId = deepLinkAlertId,
                    onDeepLinkConsumed = { deepLinkAlertId = null }
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        deepLinkAlertId = extractAlertId(intent)
    }

    private fun extractAlertId(intent: Intent?): Long? {
        if (intent == null || !intent.hasExtra(EXTRA_ALERT_ID)) return null
        val id = intent.getLongExtra(EXTRA_ALERT_ID, -1L)
        return id.takeIf { it > 0L }
    }

    private fun requestNotificationPermissionIfNeeded() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
        val granted = ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.POST_NOTIFICATIONS
        ) == PackageManager.PERMISSION_GRANTED
        if (!granted) {
            requestNotificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    companion object {
        const val EXTRA_ALERT_ID = "extra_alert_id"
    }
}
