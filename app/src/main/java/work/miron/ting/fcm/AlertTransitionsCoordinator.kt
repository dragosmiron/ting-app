package work.miron.ting.fcm

import work.miron.ting.data.AlertDao
import java.time.ZoneId

private const val SQLITE_MAX_BIND_PARAMS = 500

class AlertTransitionsCoordinator(
    private val alertDao: AlertDao,
    private val notificationPresenter: NotificationPresenter,
    private val snoozeScheduler: SnoozeScheduler,
    @Suppress("UnusedPrivateProperty")
    private val clockEpochMs: () -> Long = { System.currentTimeMillis() },
    @Suppress("UnusedPrivateProperty")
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
}
