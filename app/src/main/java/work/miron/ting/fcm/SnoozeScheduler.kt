package work.miron.ting.fcm

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import java.time.Instant
import java.time.ZoneId
import java.util.concurrent.TimeUnit

private const val TOMORROW_HOUR = 9
private const val TOMORROW_MINUTE = 0
private val FIFTEEN_MINUTES_MS = TimeUnit.MINUTES.toMillis(15)
private val ONE_HOUR_MS = TimeUnit.HOURS.toMillis(1)
private val THREE_HOURS_MS = TimeUnit.HOURS.toMillis(3)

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
            MINUTES_15 -> nowEpochMs + FIFTEEN_MINUTES_MS
            HOURS_1 -> nowEpochMs + ONE_HOUR_MS
            HOURS_3 -> nowEpochMs + THREE_HOURS_MS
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
            try {
                manager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAtEpochMs, pendingIntent)
            } catch (_: SecurityException) {
                manager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAtEpochMs, pendingIntent)
            }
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
