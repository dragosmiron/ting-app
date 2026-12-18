package work.miron.ting.fcm

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import work.miron.ting.data.AlertDao
import work.miron.ting.data.AlertEntity
import java.time.Instant
import java.time.ZoneId

enum class SnoozePreset(
    val label: String,
) {
    MINUTES_15("15 minutes"),
    HOURS_1("1 hour"),
    HOURS_3("3 hours"),
    TOMORROW("Tomorrow (09:00)"),
    ;

    fun computeUntilEpochMs(
        nowEpochMs: Long = System.currentTimeMillis(),
        zoneId: ZoneId = ZoneId.systemDefault(),
    ): Long =
        when (this) {
            MINUTES_15 -> nowEpochMs + 15 * 60_000L
            HOURS_1 -> nowEpochMs + 60 * 60_000L
            HOURS_3 -> nowEpochMs + 3 * 60 * 60_000L
            TOMORROW ->
                Instant
                    .ofEpochMilli(nowEpochMs)
                    .atZone(zoneId)
                    .toLocalDate()
                    .plusDays(1)
                    .atTime(9, 0)
                    .atZone(zoneId)
                    .toInstant()
                    .toEpochMilli()
        }
}

interface SnoozeScheduler {
    fun schedule(
        alertId: Long,
        triggerAtEpochMs: Long,
    )

    fun cancel(alertId: Long)
}

object NoOpSnoozeScheduler : SnoozeScheduler {
    override fun schedule(
        alertId: Long,
        triggerAtEpochMs: Long,
    ) = Unit

    override fun cancel(alertId: Long) = Unit
}

class AlarmManagerSnoozeScheduler(
    private val context: Context,
) : SnoozeScheduler {
    private val alarmManager: AlarmManager?
        get() = context.getSystemService(AlarmManager::class.java)

    override fun schedule(
        alertId: Long,
        triggerAtEpochMs: Long,
    ) {
        val manager = alarmManager ?: return
        val pendingIntent = pendingIntentFor(alertId, PendingIntent.FLAG_UPDATE_CURRENT) ?: return
        val canExact =
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                manager.canScheduleExactAlarms()
            } else {
                true
            }
        if (canExact) {
            manager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAtEpochMs, pendingIntent)
        } else {
            manager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAtEpochMs, pendingIntent)
        }
    }

    override fun cancel(alertId: Long) {
        val manager = alarmManager ?: return
        val pendingIntent = pendingIntentFor(alertId, PendingIntent.FLAG_NO_CREATE) ?: return
        manager.cancel(pendingIntent)
        pendingIntent.cancel()
    }

    private fun pendingIntentFor(
        alertId: Long,
        extraFlags: Int,
    ): PendingIntent? {
        val intent =
            Intent(context, SnoozeReminderReceiver::class.java).apply {
                action = SnoozeReminderReceiver.ACTION_SNOOZE_REMINDER
                putExtra(SnoozeReminderReceiver.EXTRA_ALERT_ID, alertId)
            }
        return PendingIntent.getBroadcast(
            context,
            alertId.toInt(),
            intent,
            extraFlags or PendingIntent.FLAG_IMMUTABLE,
        )
    }
}

class SnoozeCoordinator(
    private val alertDao: AlertDao,
    private val notificationPresenter: NotificationPresenter,
    private val snoozeScheduler: SnoozeScheduler,
    private val clockEpochMs: () -> Long = { System.currentTimeMillis() },
    private val zoneId: ZoneId = ZoneId.systemDefault(),
) {
    suspend fun snooze(
        alertId: Long,
        preset: SnoozePreset,
    ): Long {
        val untilEpochMs = preset.computeUntilEpochMs(clockEpochMs(), zoneId)
        snoozeUntil(alertId, untilEpochMs)
        return untilEpochMs
    }

    suspend fun snoozeUntil(
        alertId: Long,
        untilEpochMs: Long,
    ) {
        alertDao.setSnoozedUntil(alertId, untilEpochMs)
        notificationPresenter.cancel(alertId)
        snoozeScheduler.schedule(alertId, untilEpochMs)
    }

    suspend fun cancelSnooze(alertId: Long) {
        alertDao.clearSnooze(alertId)
        snoozeScheduler.cancel(alertId)
    }

    suspend fun onAlertMarkedRead(alertId: Long) {
        alertDao.markRead(alertId)
        notificationPresenter.cancel(alertId)
        snoozeScheduler.cancel(alertId)
    }

    suspend fun onAlertsMarkedRead(alertIds: List<Long>) {
        if (alertIds.isEmpty()) return
        alertIds.chunked(SQLITE_MAX_BIND_PARAMS).forEach { chunk ->
            alertDao.markReadByIds(chunk)
        }
        alertIds.forEach { id ->
            notificationPresenter.cancel(id)
            snoozeScheduler.cancel(id)
        }
    }

    suspend fun onMarkAllRead() {
        val snoozedIds = alertDao.getSnoozedAlertIds()
        alertDao.markAllRead()
        notificationPresenter.cancelAll()
        snoozedIds.forEach { snoozeScheduler.cancel(it) }
    }

    suspend fun onAlertDeleted(alertId: Long) {
        alertDao.deleteById(alertId)
        notificationPresenter.cancel(alertId)
        snoozeScheduler.cancel(alertId)
    }

    suspend fun onAlertsDeleted(alertIds: List<Long>) {
        if (alertIds.isEmpty()) return
        alertIds.chunked(SQLITE_MAX_BIND_PARAMS).forEach { chunk ->
            alertDao.deleteByIds(chunk)
        }
        alertIds.forEach { id ->
            notificationPresenter.cancel(id)
            snoozeScheduler.cancel(id)
        }
    }

    suspend fun onClearAll() {
        val snoozedIds = alertDao.getSnoozedAlertIds()
        alertDao.deleteAll()
        notificationPresenter.cancelAll()
        snoozedIds.forEach { snoozeScheduler.cancel(it) }
    }

    suspend fun fireReminder(alertId: Long) {
        val alert = alertDao.getById(alertId) ?: return
        if (alert.snoozedUntilEpochMs == null) return
        alertDao.clearSnooze(alertId)
        if (alert.isRead) return
        notificationPresenter.present(alert.copy(snoozedUntilEpochMs = null))
    }

    suspend fun rescheduleAllPendingSnoozes() {
        val nowEpochMs = clockEpochMs()
        for (alert in alertDao.getPendingSnoozedAlerts()) {
            val snoozedUntil = alert.snoozedUntilEpochMs ?: continue
            if (snoozedUntil <= nowEpochMs) {
                fireReminder(alert.id)
            } else {
                snoozeScheduler.schedule(alert.id, snoozedUntil)
            }
        }
    }

    suspend fun restoreAlerts(alerts: List<AlertEntity>) {
        if (alerts.isEmpty()) return
        alertDao.insertAll(alerts)
        val nowEpochMs = clockEpochMs()
        for (alert in alerts) {
            val snoozedUntil = alert.snoozedUntilEpochMs ?: continue
            if (alert.isRead) continue
            if (snoozedUntil <= nowEpochMs) {
                fireReminder(alert.id)
            } else {
                snoozeScheduler.schedule(alert.id, snoozedUntil)
            }
        }
    }

    private companion object {
        const val SQLITE_MAX_BIND_PARAMS = 500
    }
}
