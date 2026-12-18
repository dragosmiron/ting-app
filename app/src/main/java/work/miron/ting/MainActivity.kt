package work.miron.ting

import android.Manifest
import android.app.AlarmManager
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import work.miron.ting.config.TopicSubscriptionState
import work.miron.ting.ui.TingAppRoot
import work.miron.ting.ui.theme.TingTheme

class MainActivity : ComponentActivity() {
    private var deepLinkAlertId by mutableStateOf<Long?>(null)
    private var hasNotificationPermission by mutableStateOf(true)
    private var hasExactAlarmPermission by mutableStateOf(true)

    private val requestNotificationPermission =
        registerForActivityResult(
            ActivityResultContracts.RequestPermission(),
        ) { granted ->
            hasNotificationPermission = granted || checkNotificationPermission()
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        deepLinkAlertId = extractAlertId(intent)
        hasNotificationPermission = checkNotificationPermission()
        hasExactAlarmPermission = checkExactAlarmPermission()

        val app = application as TingApplication
        setContent {
            TingTheme {
                TingAppRoot(
                    alertDao = app.database.alertDao(),
                    configRepository = app.configRepository,
                    firebaseInitializer = app.firebaseInitializer,
                    notificationPresenter = app.notificationPresenter,
                    preferencesRepository = app.preferencesRepository,
                    deepLinkAlertId = deepLinkAlertId,
                    onDeepLinkConsumed = { deepLinkAlertId = null },
                    hasNotificationPermission = hasNotificationPermission,
                    onRequestNotificationPermission = { requestNotificationPermissionIfNeeded() },
                    retentionPreferencesRepository = app.retentionPreferencesRepository,
                    hasExactAlarmPermission = hasExactAlarmPermission,
                    onRequestExactAlarmPermission = { requestExactAlarmPermissionIfNeeded() },
                    mutedSourceDao = app.database.mutedSourceDao(),
                    quietHoursRepository = app.quietHoursRepository,
                    snoozeScheduler = app.snoozeScheduler,
                )
            }
        }
    }

    override fun onResume() {
        super.onResume()
        hasNotificationPermission = checkNotificationPermission()
        hasExactAlarmPermission = checkExactAlarmPermission()
        val app = application as TingApplication
        if (app.configRepository.load() != null &&
            app.firebaseInitializer.subscriptionState.value == TopicSubscriptionState.FAILED
        ) {
            app.firebaseInitializer.retryTopicSubscription()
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

    private fun checkNotificationPermission(): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return true
        return ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.POST_NOTIFICATIONS,
        ) == PackageManager.PERMISSION_GRANTED
    }

    private fun requestNotificationPermissionIfNeeded() {
        if (!checkNotificationPermission()) {
            requestNotificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    private fun checkExactAlarmPermission(): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return true
        return getSystemService(AlarmManager::class.java)?.canScheduleExactAlarms() == true
    }

    private fun requestExactAlarmPermissionIfNeeded() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && !checkExactAlarmPermission()) {
            runCatching {
                val intent =
                    Intent(
                        Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM,
                        Uri.parse("package:$packageName"),
                    )
                startActivity(intent)
            }
        }
    }

    companion object {
        const val EXTRA_ALERT_ID = "extra_alert_id"
    }
}
