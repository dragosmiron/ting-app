package work.miron.ting.data

import work.miron.ting.config.RetentionPreferences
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
    suspend fun pruneIfEnabled(): Int {
        val prefs = preferencesRepository.load()
        if (!prefs.enabled) return 0

        var moved = 0
        val now = clockEpochMs()
        val maxAgeDays = prefs.maxAgeDays?.takeIf { it > 0 }
        if (maxAgeDays != null) {
            val cutoffEpochMs = now - TimeUnit.DAYS.toMillis(maxAgeDays.toLong())
            moved += alertDao.archiveReadOlderThan(cutoffEpochMs, now)
        }
        val maxCount = prefs.maxCount?.takeIf { it > 0 }
        if (maxCount != null) {
            moved += alertDao.archiveReadExceedingTotalCount(maxCount, now)
        }
        val archiveAgeDays = prefs.archiveMaxAgeDays ?: RetentionPreferences.DEFAULT_ARCHIVE_MAX_AGE_DAYS
        if (archiveAgeDays > 0) {
            val archiveCutoff = now - TimeUnit.DAYS.toMillis(archiveAgeDays.toLong())
            moved += alertDao.pruneArchivedOlderThan(archiveCutoff)
        }
        return moved
    }
}
