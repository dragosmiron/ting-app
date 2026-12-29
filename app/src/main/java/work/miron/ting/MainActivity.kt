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
import work.miron.ting.fcm.AndroidNotificationPresenter
import work.miron.ting.fcm.HeartbeatWatchdog
import work.miron.ting.fcm.ServerHeartbeatStatus
import work.miron.ting.ui.TingAppRoot
import work.miron.ting.ui.theme.TingTheme

@Suppress("TooManyFunctions")
class MainActivity : ComponentActivity() {
    private var deepLinkAlertId by mutableStateOf<Long?>(null)
    private var openSettingsRequest by mutableStateOf(false)
    private var hasNotificationPermission by mutableStateOf(true)
    private var hasExactAlarmPermission by mutableStateOf(true)
    private var serverHeartbeats by mutableStateOf<List<ServerHeartbeatStatus>>(emptyList())
    private var heartbeatBaselineStale by mutableStateOf(false)
    private val heartbeatChangeListener: () -> Unit = {
        runOnUiThread {
            if (!isDestroyed) refreshHeartbeatStatus(application as TingApplication)
        }
    }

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
        openSettingsRequest = extractOpenSettings(intent)
        hasNotificationPermission = checkNotificationPermission()
        hasExactAlarmPermission = checkExactAlarmPermission()

        val app = application as TingApplication
        app.heartbeatStore.addListener(heartbeatChangeListener)
        refreshHeartbeatStatus(app)
        setContent {
            TingTheme {
                TingAppRoot(
                    deps = app.uiDependencies,
                    deepLinkAlertId = deepLinkAlertId,
                    onDeepLinkConsumed = { deepLinkAlertId = null },
                    openSettingsRequest = openSettingsRequest,
                    onOpenSettingsConsumed = { openSettingsRequest = false },
                    hasNotificationPermission = hasNotificationPermission,
                    onRequestNotificationPermission = { requestNotificationPermissionIfNeeded() },
                    hasExactAlarmPermission = hasExactAlarmPermission,
                    onRequestExactAlarmPermission = { requestExactAlarmPermissionIfNeeded() },
                    serverHeartbeats = serverHeartbeats,
                    heartbeatBaselineStale = heartbeatBaselineStale,
                    onForgetHeartbeatServer = { serverId ->
                        app.heartbeatStore.forgetServer(serverId)
                        app.notificationPresenter.cancel(AndroidNotificationPresenter.schemaMismatchIdFor(serverId))
                        refreshHeartbeatStatus(app)
                    },
                    onOnboardingComplete = {
                        app.heartbeatStore.ensureBaseline()
                        HeartbeatWatchdog.schedule(app)
                        refreshHeartbeatStatus(app)
                    },
                )
            }
        }
    }

    override fun onResume() {
        super.onResume()
        hasNotificationPermission = checkNotificationPermission()
        hasExactAlarmPermission = checkExactAlarmPermission()
        val app = application as TingApplication
        refreshHeartbeatStatus(app)
        app.firebaseInitializer.retryFailedTopicSubscription()
    }

    private fun refreshHeartbeatStatus(app: TingApplication) {
        serverHeartbeats = HeartbeatWatchdog.statuses(app.heartbeatStore)
        heartbeatBaselineStale =
            app.configRepository.load() != null &&
            HeartbeatWatchdog.isBaselineStale(app.heartbeatStore)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        deepLinkAlertId = extractAlertId(intent)
        openSettingsRequest = extractOpenSettings(intent)
    }

    override fun onDestroy() {
        (application as TingApplication).heartbeatStore.removeListener(heartbeatChangeListener)
        super.onDestroy()
    }

    private fun extractAlertId(intent: Intent?): Long? {
        if (intent == null || !intent.hasExtra(EXTRA_ALERT_ID)) return null
        val id = intent.getLongExtra(EXTRA_ALERT_ID, -1L)
        return id.takeIf { it > 0L }
    }

    private fun extractOpenSettings(intent: Intent?): Boolean = intent?.extras?.getBoolean(EXTRA_OPEN_SETTINGS) == true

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
        const val EXTRA_OPEN_SETTINGS = "extra_open_settings"
    }
}
