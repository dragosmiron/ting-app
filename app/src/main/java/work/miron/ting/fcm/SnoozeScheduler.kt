package work.miron.ting.fcm

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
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
