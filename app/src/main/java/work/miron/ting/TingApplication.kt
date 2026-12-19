package work.miron.ting

import android.app.Application
import work.miron.ting.config.AndroidFirebaseInitializer
import work.miron.ting.config.FirebaseConfigRepository
import work.miron.ting.config.FirebaseInitializer
import work.miron.ting.config.QuietHoursRepository
import work.miron.ting.config.RetentionPreferencesRepository
import work.miron.ting.config.SharedPreferencesFirebaseConfigRepository
import work.miron.ting.config.SharedPreferencesQuietHoursRepository
import work.miron.ting.config.SharedPreferencesRetentionPreferencesRepository
import work.miron.ting.config.SharedPreferencesTingPreferencesRepository
import work.miron.ting.config.TingPreferencesRepository
import work.miron.ting.data.AutoPruner
import work.miron.ting.data.TingDatabase
import work.miron.ting.fcm.AlarmManagerSnoozeScheduler
import work.miron.ting.fcm.AlertIngestionCoordinator
import work.miron.ting.fcm.AlertTransitionsCoordinator
import work.miron.ting.fcm.AndroidNotificationPresenter
import work.miron.ting.fcm.NotificationPresenter
import work.miron.ting.fcm.SnoozeCoordinator
import work.miron.ting.fcm.SnoozeScheduler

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

    val firebaseInitializer: FirebaseInitializer by lazy {
        AndroidFirebaseInitializer(
            context = this,
            topicsProvider = { preferencesRepository.load().subscribedTopics },
        )
    }

    val database: TingDatabase by lazy {
        TingDatabase.getInstance(this)
    }

    val autoPruner: AutoPruner by lazy {
        AutoPruner(
            alertDao = database.alertDao(),
            preferencesRepository = retentionPreferencesRepository,
        )
    }

    val notificationPresenter: NotificationPresenter by lazy {
        AndroidNotificationPresenter(
            context = this,
            redactLockScreenProvider = { preferencesRepository.load().redactLockScreen },
            insistentHighPriorityProvider = { preferencesRepository.load().insistentHighPriority },
        )
    }

    val ingestionCoordinator: AlertIngestionCoordinator by lazy {
        AlertIngestionCoordinator(
            alertDao = database.alertDao(),
            notificationPresenter = notificationPresenter,
            autoPruner = autoPruner,
            mutedSourceDao = database.mutedSourceDao(),
            quietHoursRepository = quietHoursRepository,
            snoozeScheduler = snoozeScheduler,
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
        )
    }

    val snoozeCoordinator: SnoozeCoordinator by lazy {
        SnoozeCoordinator(
            alertDao = database.alertDao(),
            notificationPresenter = notificationPresenter,
            snoozeScheduler = snoozeScheduler,
        )
    }

    override fun onCreate() {
        super.onCreate()
        notificationPresenter.ensureChannels()

        // Synchronous BYOF init so cold-start FCM pushes work even when MainActivity never runs.
        val savedConfig = configRepository.load()
        if (savedConfig != null) {
            firebaseInitializer.initialize(savedConfig)
        }
    }
}
