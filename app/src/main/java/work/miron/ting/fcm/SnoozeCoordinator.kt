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

private const val MS_PER_MINUTE = 60_000L
private const val MINUTES_15_MS = 15 * MS_PER_MINUTE
private const val HOURS_1_MS = 60 * MS_PER_MINUTE
private const val HOURS_3_MS = 3 * HOURS_1_MS
private const val TOMORROW_HOUR = 9
private const val TOMORROW_MINUTE = 0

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
            MINUTES_15 -> nowEpochMs + MINUTES_15_MS
            HOURS_1 -> nowEpochMs + HOURS_1_MS
            HOURS_3 -> nowEpochMs + HOURS_3_MS
            TOMORROW ->
                Instant
                    .ofEpochMilli(nowEpochMs)
                    .atZone(zoneId)
                    .toLocalDate()
                    .plusDays(1)
                    .atTime(TOMORROW_HOUR, TOMORROW_MINUTE)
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
        alertDao.setSnoozedUntil(alertId, untilEpochMs)
        notificationPresenter.cancel(alertId)
        snoozeScheduler.schedule(alertId, untilEpochMs)
        return untilEpochMs
    }

    suspend fun cancelSnooze(alertId: Long) {
        alertDao.clearSnooze(alertId)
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

    private companion object {
        const val SQLITE_MAX_BIND_PARAMS = 500
    }
}
