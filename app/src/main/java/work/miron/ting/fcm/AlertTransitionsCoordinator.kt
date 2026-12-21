package work.miron.ting.fcm

import android.graphics.Bitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import work.miron.ting.config.RetentionPreferences
import work.miron.ting.data.AlertDao
import work.miron.ting.data.AlertEntity
import work.miron.ting.data.AlertPriority
import java.time.ZoneId
import java.util.concurrent.TimeUnit

private const val SQLITE_MAX_BIND_PARAMS = 500

@Suppress("TooManyFunctions", "LongParameterList")
class AlertTransitionsCoordinator(
    private val alertDao: AlertDao,
    private val notificationPresenter: NotificationPresenter,
    private val snoozeScheduler: SnoozeScheduler,
    private val clockEpochMs: () -> Long = { System.currentTimeMillis() },
    private val zoneId: ZoneId = ZoneId.systemDefault(),
    private val notificationPolicy: NotificationPolicy,
    private val imageLoader: suspend (String) -> Bitmap? = { url ->
        withContext(Dispatchers.IO) { loadAlertBitmap(url) }
    },
) {
    suspend fun markRead(alertId: Long) = markRead(listOf(alertId))

    suspend fun markRead(alertIds: List<Long>) {
        chunkedWrite(alertIds) { chunk -> alertDao.markReadByIds(chunk) }
        cancelSideEffects(alertIds)
    }

    suspend fun markAllRead() = clearWith { alertDao.markAllRead() }

    suspend fun markUnread(alertId: Long) = markUnread(listOf(alertId))

    suspend fun markUnread(alertIds: List<Long>) {
        chunkedWrite(alertIds) { chunk -> alertDao.markUnreadByIds(chunk) }
    }

    suspend fun archive(alertIds: List<Long>) {
        val now = clockEpochMs()
        chunkedWrite(alertIds) { chunk -> alertDao.archiveByIds(chunk, now) }
        cancelSideEffects(alertIds)
    }

    suspend fun archiveAll() = clearWith { alertDao.archiveAll(clockEpochMs()) }

    suspend fun restoreArchived(alertIds: List<Long>) {
        chunkedWrite(alertIds) { chunk -> alertDao.restoreByIds(chunk) }
    }

    suspend fun deleteArchived(alertIds: List<Long>) {
        chunkedWrite(alertIds) { chunk -> alertDao.deleteArchivedByIds(chunk) }
    }

    suspend fun deleteAllArchived() = alertDao.deleteAllArchived()

    suspend fun pruneByRetention(preferences: RetentionPreferences): Int {
        if (!preferences.enabled) return 0

        var transitioned = 0
        val now = clockEpochMs()
        val maxAgeDays = preferences.maxAgeDays?.takeIf { it > 0 }
        if (maxAgeDays != null) {
            val cutoffEpochMs = now - TimeUnit.DAYS.toMillis(maxAgeDays.toLong())
            transitioned += alertDao.archiveReadOlderThan(cutoffEpochMs, now)
        }
        val maxCount = preferences.maxCount?.takeIf { it > 0 }
        if (maxCount != null) {
            transitioned += alertDao.archiveReadExceedingTotalCount(maxCount, now)
        }
        val archiveAgeDays = preferences.archiveMaxAgeDays ?: RetentionPreferences.DEFAULT_ARCHIVE_MAX_AGE_DAYS
        if (archiveAgeDays > 0) {
            val archiveCutoff = now - TimeUnit.DAYS.toMillis(archiveAgeDays.toLong())
            transitioned += alertDao.pruneArchivedOlderThan(archiveCutoff)
        }
        return transitioned
    }

    suspend fun snooze(
        alertId: Long,
        preset: SnoozePreset,
    ): Long {
        val untilEpochMs = preset.computeUntilEpochMs(clockEpochMs(), zoneId)
        alertDao.setSnoozedUntil(alertId, untilEpochMs)
        notificationPresenter.cancel(alertId)
        snoozeScheduler.schedule(alertId, untilEpochMs)
        return untilEpochMs
    }

    suspend fun cancelSnooze(alertId: Long) {
        alertDao.clearSnooze(alertId)
        snoozeScheduler.cancel(alertId)
    }

    suspend fun fireReminder(alertId: Long) {
        val alert = alertDao.getById(alertId) ?: return
        alertDao.clearSnooze(alertId)
        if (!alert.isRead && alert.alertPriority != AlertPriority.INFO) {
            val decision = notificationPolicy.evaluate(alert)
            if (decision.postsToShade) {
                val image =
                    alert.imageUrl
                        .takeIf { it.isNotBlank() }
                        ?.let { url -> runCatching { imageLoader(url) }.getOrNull() }
                notificationPresenter.present(alert.copy(snoozedUntilEpochMs = null), decision, image)
            }
        }
    }

    suspend fun rescheduleAllPendingSnoozes() {
        val nowEpochMs = clockEpochMs()
        for (alert in alertDao.getPendingSnoozedAlerts()) {
            val snoozedUntil = alert.snoozedUntilEpochMs
            if (snoozedUntil != null) {
                scheduleOrFire(alert.id, snoozedUntil, nowEpochMs)
            }
        }
    }

    suspend fun restoreAlerts(alerts: List<AlertEntity>) {
        if (alerts.isEmpty()) return
        // Every Snooze state implies an unread Alert, so a restored read Alert drops it.
        val restored = alerts.map { if (it.isRead) it.copy(snoozedUntilEpochMs = null) else it }
        alertDao.insertAll(restored)
        val nowEpochMs = clockEpochMs()
        for (alert in restored) {
            val snoozedUntil = alert.snoozedUntilEpochMs
            if (snoozedUntil != null) {
                scheduleOrFire(alert.id, snoozedUntil, nowEpochMs)
            }
        }
    }

    suspend fun applyIncoming(
        existing: AlertEntity?,
        draft: AlertEntity,
    ): AlertEntity =
        if (existing != null) {
            val updated =
                existing.copy(
                    title = draft.title,
                    body = draft.body,
                    priority = draft.priority,
                    source = draft.source,
                    url = draft.url,
                    receivedAtEpochMs = draft.receivedAtEpochMs,
                    sentAtEpochMs = draft.sentAtEpochMs,
                    isRead = false,
                    imageUrl = draft.imageUrl,
                    label = draft.label,
                    topic = draft.topic,
                    snoozedUntilEpochMs = null,
                    updateCount = existing.updateCount + 1,
                    updatedAtEpochMs = clockEpochMs(),
                    isResolved = false,
                    archived = existing.archived,
                    archivedAtEpochMs = existing.archivedAtEpochMs,
                )
            alertDao.update(updated)
            if (existing.snoozedUntilEpochMs != null) {
                snoozeScheduler.cancel(existing.id)
            }
            updated
        } else {
            val inserted = draft.copy(snoozedUntilEpochMs = null)
            val insertedId = alertDao.insert(inserted)
            inserted.copy(id = insertedId)
        }

    suspend fun resolveIncomingClear(alert: AlertEntity): AlertEntity {
        val cleared =
            alert.copy(
                isRead = true,
                isResolved = true,
                snoozedUntilEpochMs = null,
                updatedAtEpochMs = clockEpochMs(),
            )
        alertDao.update(cleared)
        notificationPresenter.cancel(alert.id)
        snoozeScheduler.cancel(alert.id)
        return cleared
    }

    private suspend fun chunkedWrite(
        alertIds: List<Long>,
        write: suspend (List<Long>) -> Unit,
    ) {
        if (alertIds.isEmpty()) return
        alertIds.chunked(SQLITE_MAX_BIND_PARAMS).forEach { chunk -> write(chunk) }
    }

    private fun cancelSideEffects(alertIds: List<Long>) {
        alertIds.forEach { id ->
            notificationPresenter.cancel(id)
            snoozeScheduler.cancel(id)
        }
    }

    private suspend fun clearWith(deleteOp: suspend () -> Unit) {
        val snoozedIds = alertDao.getSnoozedAlertIds()
        deleteOp()
        notificationPresenter.cancelAll()
        snoozedIds.forEach { snoozeScheduler.cancel(it) }
    }

    private suspend fun scheduleOrFire(
        alertId: Long,
        snoozedUntil: Long,
        nowEpochMs: Long,
    ) {
        if (snoozedUntil <= nowEpochMs) {
            fireReminder(alertId)
        } else {
            snoozeScheduler.schedule(alertId, snoozedUntil)
        }
    }
}
