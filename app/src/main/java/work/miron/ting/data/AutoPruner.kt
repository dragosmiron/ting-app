package work.miron.ting.data

import work.miron.ting.config.RetentionPreferencesRepository
import work.miron.ting.fcm.AlertTransitionsCoordinator
import work.miron.ting.fcm.NoOpNotificationPresenter
import work.miron.ting.fcm.NoOpSnoozeScheduler
import work.miron.ting.fcm.NotificationPolicy

/**
 * Enforces configured read-only Alert retention thresholds without ever deleting unread Alerts.
 */
class AutoPruner(
    private val alertDao: AlertDao,
    private val preferencesRepository: RetentionPreferencesRepository,
    private val clockEpochMs: () -> Long = { System.currentTimeMillis() },
    private val alertTransitions: AlertTransitionsCoordinator =
        AlertTransitionsCoordinator(
            alertDao = alertDao,
            notificationPresenter = NoOpNotificationPresenter,
            snoozeScheduler = NoOpSnoozeScheduler,
            clockEpochMs = clockEpochMs,
            notificationPolicy = NotificationPolicy(clockEpochMs = clockEpochMs),
        ),
) {
    suspend fun pruneIfEnabled(): Int = alertTransitions.pruneByRetention(preferencesRepository.load())
}
