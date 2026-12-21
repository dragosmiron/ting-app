package work.miron.ting

import android.app.Application
import android.util.Log
import work.miron.ting.config.AndroidFirebaseInitializer
import work.miron.ting.config.AndroidTopicSubscriptionClient
import work.miron.ting.config.DefaultTopicsManager
import work.miron.ting.config.FirebaseConfigRepository
import work.miron.ting.config.FirebaseInitializer
import work.miron.ting.config.QuietHoursRepository
import work.miron.ting.config.RetentionPreferencesRepository
import work.miron.ting.config.SharedPreferencesFirebaseConfigRepository
import work.miron.ting.config.SharedPreferencesQuietHoursRepository
import work.miron.ting.config.SharedPreferencesRetentionPreferencesRepository
import work.miron.ting.config.SharedPreferencesTingPreferencesRepository
import work.miron.ting.config.TingPreferencesRepository
import work.miron.ting.config.TopicSubscriptionClient
import work.miron.ting.config.TopicSubscriptionState
import work.miron.ting.data.AutoPruner
import work.miron.ting.data.TingDatabase
import work.miron.ting.fcm.AlarmManagerSnoozeScheduler
import work.miron.ting.fcm.AlertIngestionCoordinator
import work.miron.ting.fcm.AlertTransitionsCoordinator
import work.miron.ting.fcm.AndroidNotificationPresenter
import work.miron.ting.fcm.HeartbeatStore
import work.miron.ting.fcm.HeartbeatWatchdog
import work.miron.ting.fcm.NotificationPolicy
import work.miron.ting.fcm.NotificationPresenter
import work.miron.ting.fcm.SharedPreferencesHeartbeatStore
import work.miron.ting.fcm.SnoozeScheduler
import work.miron.ting.ui.TingAppDependencies

class TingApplication : Application() {
    val configRepository: FirebaseConfigRepository by lazy {
        SharedPreferencesFirebaseConfigRepository(this)
    }

    val retentionPreferencesRepository: RetentionPreferencesRepository by lazy {
        SharedPreferencesRetentionPreferencesRepository(this)
    }

    val preferencesRepository: TingPreferencesRepository by lazy {
        SharedPreferencesTingPreferencesRepository(this)
    }

    val quietHoursRepository: QuietHoursRepository by lazy {
        SharedPreferencesQuietHoursRepository(this)
    }

    private val topicSubscriptionClient: TopicSubscriptionClient by lazy {
        AndroidTopicSubscriptionClient(this)
    }

    val topicsManager: DefaultTopicsManager by lazy {
        DefaultTopicsManager(
            preferencesRepository = preferencesRepository,
            client = topicSubscriptionClient,
            onError = { message, error -> Log.w("TingTopicsManager", message, error) },
        )
    }

    val firebaseInitializer: FirebaseInitializer by lazy {
        AndroidFirebaseInitializer(
            context = this,
            client = topicSubscriptionClient,
            onResubscribeTopics = { reset -> topicsManager.resubscribeAll(reset) },
            hasFailedTopics = { topicsManager.state.value.overallState == TopicSubscriptionState.FAILED },
        )
    }

    val database: TingDatabase by lazy {
        TingDatabase.getInstance(this)
    }

    val autoPruner: AutoPruner by lazy {
        AutoPruner(
            alertDao = database.alertDao(),
            preferencesRepository = retentionPreferencesRepository,
            alertTransitions = alertTransitions,
        )
    }

    val notificationPresenter: NotificationPresenter by lazy {
        AndroidNotificationPresenter(
            context = this,
            redactLockScreenProvider = { preferencesRepository.load().redactLockScreen },
            urgentDndBypassProvider = { preferencesRepository.load().urgentBypassesDnd },
        )
    }

    val notificationPolicy: NotificationPolicy by lazy {
        NotificationPolicy(
            mutedSourceDao = database.mutedSourceDao(),
            quietHoursRepository = quietHoursRepository,
            insistentUrgentProvider = { preferencesRepository.load().insistentUrgent },
        )
    }

    val heartbeatStore: HeartbeatStore by lazy {
        SharedPreferencesHeartbeatStore(this)
    }

    val ingestionCoordinator: AlertIngestionCoordinator by lazy {
        AlertIngestionCoordinator(
            alertDao = database.alertDao(),
            alertTransitions = alertTransitions,
            notificationPresenter = notificationPresenter,
            autoPruner = autoPruner,
            notificationPolicy = notificationPolicy,
            heartbeatStore = heartbeatStore,
        )
    }

    val snoozeScheduler: SnoozeScheduler by lazy {
        AlarmManagerSnoozeScheduler(this)
    }

    val alertTransitions: AlertTransitionsCoordinator by lazy {
        AlertTransitionsCoordinator(
            alertDao = database.alertDao(),
            notificationPresenter = notificationPresenter,
            snoozeScheduler = snoozeScheduler,
            notificationPolicy = notificationPolicy,
        )
    }

    val uiDependencies: TingAppDependencies by lazy {
        TingAppDependencies(
            alertDao = database.alertDao(),
            configRepository = configRepository,
            firebaseInitializer = firebaseInitializer,
            notificationPresenter = notificationPresenter,
            preferencesRepository = preferencesRepository,
            topicsManager = topicsManager,
            retentionPreferencesRepository = retentionPreferencesRepository,
            mutedSourceDao = database.mutedSourceDao(),
            quietHoursRepository = quietHoursRepository,
            alertTransitions = alertTransitions,
            autoPruner = autoPruner,
        )
    }

    override fun onCreate() {
        super.onCreate()
        notificationPresenter.ensureChannels()

        // Synchronous BYOF init so cold-start FCM pushes work even when MainActivity never runs.
        val savedConfig = configRepository.load()
        if (savedConfig != null) {
            firebaseInitializer.initialize(savedConfig)
            heartbeatStore.ensureBaseline()
            HeartbeatWatchdog.schedule(this)
        }
    }
}
