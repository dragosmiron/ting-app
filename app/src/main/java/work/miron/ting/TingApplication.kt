package work.miron.ting

import android.app.Application
import work.miron.ting.config.AndroidFirebaseInitializer
import work.miron.ting.config.FirebaseConfigRepository
import work.miron.ting.config.FirebaseInitializer
import work.miron.ting.config.QuietHoursRepository
import work.miron.ting.config.SharedPreferencesFirebaseConfigRepository
import work.miron.ting.config.SharedPreferencesQuietHoursRepository
import work.miron.ting.data.TingDatabase
import work.miron.ting.fcm.AlertIngestionCoordinator
import work.miron.ting.fcm.AndroidNotificationPresenter
import work.miron.ting.fcm.NotificationPresenter

class TingApplication : Application() {

    val configRepository: FirebaseConfigRepository by lazy {
        SharedPreferencesFirebaseConfigRepository(this)
    }

    val quietHoursRepository: QuietHoursRepository by lazy {
        SharedPreferencesQuietHoursRepository(this)
    }

    val firebaseInitializer: FirebaseInitializer by lazy {
        AndroidFirebaseInitializer(this)
    }

    val database: TingDatabase by lazy {
        TingDatabase.getInstance(this)
    }

    val notificationPresenter: NotificationPresenter by lazy {
        AndroidNotificationPresenter(this)
    }

    val ingestionCoordinator: AlertIngestionCoordinator by lazy {
        AlertIngestionCoordinator(
            alertDao = database.alertDao(),
            notificationPresenter = notificationPresenter,
            mutedSourceDao = database.mutedSourceDao(),
            quietHoursRepository = quietHoursRepository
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
