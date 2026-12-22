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
import work.miron.ting.fcm.NotificationPresenter

data class TingAppDependencies(
    val alertDao: AlertDao,
    val configRepository: FirebaseConfigRepository,
    val firebaseInitializer: FirebaseInitializer,
    val notificationPresenter: NotificationPresenter = NoOpNotificationPresenter,
    val preferencesRepository: TingPreferencesRepository,
    val topicsManager: TopicsManager,
    val alertTransitions: AlertTransitionsCoordinator,
    val retentionPreferencesRepository: RetentionPreferencesRepository? = null,
    val mutedSourceDao: MutedSourceDao? = null,
    val quietHoursRepository: QuietHoursRepository? = null,
    val autoPruner: AutoPruner? = null,
)
