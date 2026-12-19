package work.miron.ting.fcm

import work.miron.ting.data.AlertDao
import work.miron.ting.data.AlertEntity
import java.time.ZoneId

private const val SQLITE_MAX_BIND_PARAMS = 500

@Suppress("TooManyFunctions")
class AlertTransitionsCoordinator(
    private val alertDao: AlertDao,
    private val notificationPresenter: NotificationPresenter,
    private val snoozeScheduler: SnoozeScheduler,
    private val clockEpochMs: () -> Long = { System.currentTimeMillis() },
    private val zoneId: ZoneId = ZoneId.systemDefault(),
) {
    suspend fun markRead(alertId: Long) = markRead(listOf(alertId))

    suspend fun markRead(alertIds: List<Long>) {
        if (alertIds.isEmpty()) return
        alertIds.chunked(SQLITE_MAX_BIND_PARAMS).forEach { chunk ->
            alertDao.markReadByIds(chunk)
        }
        alertIds.forEach { id ->
            notificationPresenter.cancel(id)
            snoozeScheduler.cancel(id)
        }
    }

    suspend fun markAllRead() {
        val snoozedIds = alertDao.getSnoozedAlertIds()
        alertDao.markAllRead()
        notificationPresenter.cancelAll()
        snoozedIds.forEach { snoozeScheduler.cancel(it) }
    }

    suspend fun markUnread(alertId: Long) = markUnread(listOf(alertId))

    suspend fun markUnread(alertIds: List<Long>) {
        if (alertIds.isEmpty()) return
        alertIds.chunked(SQLITE_MAX_BIND_PARAMS).forEach { chunk ->
            alertDao.markUnreadByIds(chunk)
        }
    }

    suspend fun delete(alertIds: List<Long>) {
        if (alertIds.isEmpty()) return
        alertIds.chunked(SQLITE_MAX_BIND_PARAMS).forEach { chunk ->
            alertDao.deleteByIds(chunk)
        }
        alertIds.forEach { id ->
            notificationPresenter.cancel(id)
            snoozeScheduler.cancel(id)
        }
    }

    suspend fun clearAll() {
        val snoozedIds = alertDao.getSnoozedAlertIds()
        alertDao.deleteAll()
        notificationPresenter.cancelAll()
        snoozedIds.forEach { snoozeScheduler.cancel(it) }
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
        val alert = alertDao.getById(alertId)
        if (alert != null && alert.snoozedUntilEpochMs != null) {
            alertDao.clearSnooze(alertId)
            if (!alert.isRead) {
                notificationPresenter.present(alert.copy(snoozedUntilEpochMs = null))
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
        alertDao.insertAll(alerts)
        val nowEpochMs = clockEpochMs()
        for (alert in alerts) {
            val snoozedUntil = alert.snoozedUntilEpochMs
            if (snoozedUntil != null && !alert.isRead) {
                scheduleOrFire(alert.id, snoozedUntil, nowEpochMs)
            }
        }
    }

    suspend fun applyIncoming(
        existing: AlertEntity?,
        incoming: AlertEntity,
    ): AlertEntity =
        if (existing != null) {
            val updated =
                existing.copy(
                    title = incoming.title,
                    body = incoming.body,
                    priority = incoming.priority,
                    source = incoming.source,
                    url = incoming.url,
                    receivedAtEpochMs = incoming.receivedAtEpochMs,
                    isRead = false,
                    imageUrl = incoming.imageUrl,
                    label = incoming.label,
                    snoozedUntilEpochMs = null,
                    updateCount = existing.updateCount + 1,
                    updatedAtEpochMs = clockEpochMs(),
                    isResolved = false,
                )
            alertDao.update(updated)
            if (existing.snoozedUntilEpochMs != null) {
                snoozeScheduler.cancel(existing.id)
            }
            updated
        } else {
            val draft =
                incoming.copy(
                    id = 0L,
                    isRead = false,
                    snoozedUntilEpochMs = null,
                    updateCount = 0,
                    updatedAtEpochMs = null,
                    isResolved = false,
                )
            val insertedId = alertDao.insert(draft)
            draft.copy(id = insertedId)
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
