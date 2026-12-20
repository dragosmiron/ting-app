package work.miron.ting.data

import work.miron.ting.config.RetentionPreferencesRepository
import java.util.concurrent.TimeUnit

/**
 * Enforces configured read-only Alert retention thresholds without ever deleting unread Alerts.
 */
class AutoPruner(
    private val alertDao: AlertDao,
    private val preferencesRepository: RetentionPreferencesRepository,
    private val clockEpochMs: () -> Long = { System.currentTimeMillis() },
) {
    private companion object {
        const val DEFAULT_ARCHIVE_AGE_DAYS = 30
    }

    suspend fun pruneIfEnabled(): Int {
        val prefs = preferencesRepository.load()
        if (!prefs.enabled) return 0

        var deleted = 0
        val maxAgeDays = prefs.maxAgeDays?.takeIf { it > 0 }
        if (maxAgeDays != null) {
            val cutoffEpochMs = clockEpochMs() - TimeUnit.DAYS.toMillis(maxAgeDays.toLong())
            deleted += alertDao.pruneReadOlderThan(cutoffEpochMs)
        }
        val maxCount = prefs.maxCount?.takeIf { it > 0 }
        if (maxCount != null) {
            deleted += alertDao.pruneReadExceedingTotalCount(maxCount)
        }
        val archiveAgeDays = prefs.archiveMaxAgeDays ?: DEFAULT_ARCHIVE_AGE_DAYS
        if (archiveAgeDays > 0) {
            val archiveCutoff = clockEpochMs() - TimeUnit.DAYS.toMillis(archiveAgeDays.toLong())
            deleted += alertDao.pruneArchivedOlderThan(archiveCutoff)
        }
        return deleted
    }
}
