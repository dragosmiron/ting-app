package work.miron.ting.ui

import work.miron.ting.config.FirebaseConfigRepository
import work.miron.ting.config.FirebaseInitializer
import work.miron.ting.config.QuietHoursRepository
import work.miron.ting.config.RetentionPreferencesRepository
import work.miron.ting.config.TingPreferencesRepository
import work.miron.ting.config.TopicsManager
import work.miron.ting.data.AlertDao
import work.miron.ting.data.AutoPruner
import work.miron.ting.data.MutedSourceDao
import work.miron.ting.fcm.AlertTransitionsCoordinator
import work.miron.ting.fcm.NoOpNotificationPresenter
import work.miron.ting.fcm.NoOpSnoozeScheduler
import work.miron.ting.fcm.NotificationPolicy
import work.miron.ting.fcm.NotificationPresenter

data class TingAppDependencies(
    val alertDao: AlertDao,
    val configRepository: FirebaseConfigRepository,
    val firebaseInitializer: FirebaseInitializer,
    val notificationPresenter: NotificationPresenter = NoOpNotificationPresenter,
    val preferencesRepository: TingPreferencesRepository,
    val topicsManager: TopicsManager,
    val retentionPreferencesRepository: RetentionPreferencesRepository? = null,
    val mutedSourceDao: MutedSourceDao? = null,
    val quietHoursRepository: QuietHoursRepository? = null,
    val alertTransitions: AlertTransitionsCoordinator =
        AlertTransitionsCoordinator(
            alertDao = alertDao,
            notificationPresenter = notificationPresenter,
            snoozeScheduler = NoOpSnoozeScheduler,
            notificationPolicy = NotificationPolicy(),
        ),
    val autoPruner: AutoPruner? =
        retentionPreferencesRepository?.let {
            AutoPruner(
                alertDao = alertDao,
                preferencesRepository = it,
                alertTransitions = alertTransitions,
            )
        },
)
