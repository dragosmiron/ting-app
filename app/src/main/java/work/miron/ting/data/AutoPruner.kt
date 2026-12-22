package work.miron.ting.data

import work.miron.ting.config.RetentionPreferencesRepository
import work.miron.ting.fcm.AlertTransitionsCoordinator

/**
 * Enforces configured read-only Alert retention thresholds without ever deleting unread Alerts.
 */
class AutoPruner(
    private val preferencesRepository: RetentionPreferencesRepository,
    private val alertTransitions: AlertTransitionsCoordinator,
) {
    suspend fun prune(): Int = alertTransitions.pruneByRetention(preferencesRepository.load())
}
