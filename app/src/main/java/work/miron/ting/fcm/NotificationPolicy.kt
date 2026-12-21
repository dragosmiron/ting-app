package work.miron.ting.fcm

import androidx.core.app.NotificationCompat
import work.miron.ting.config.QuietHoursRepository
import work.miron.ting.data.AlertEntity
import work.miron.ting.data.AlertPriority
import work.miron.ting.data.MutedSourceDao
import java.time.Instant
import java.time.ZoneId

private const val MINUTES_PER_HOUR = 60

object NotificationChannels {
    const val CHANNEL_LOW = "ting_alerts_low"
    const val CHANNEL_NORMAL = "ting_alerts_normal"
    const val CHANNEL_HIGH = "ting_alerts_high"
    const val CHANNEL_URGENT = "ting_alerts_urgent"
    const val CHANNEL_URGENT_NO_DND = "ting_alerts_urgent_no_dnd"
}

data class NotificationDecision(
    val postsToShade: Boolean,
    val suppressReason: String? = null,
    val insistent: Boolean = false,
    val channelId: String? = null,
    val compatPriority: Int? = null,
)

class NotificationPolicy(
    private val mutedSourceDao: MutedSourceDao? = null,
    private val quietHoursRepository: QuietHoursRepository? = null,
    private val zoneId: ZoneId = ZoneId.systemDefault(),
    private val clockEpochMs: () -> Long = { System.currentTimeMillis() },
    private val insistentUrgentProvider: () -> Boolean = { false },
) {
    suspend fun evaluate(alert: AlertEntity): NotificationDecision {
        val nowEpochMs = clockEpochMs()
        var decision: NotificationDecision? = null
        if (alert.source.isNotEmpty()) {
            val dao = mutedSourceDao
            val mute = dao?.getBySource(alert.source)
            if (mute != null) {
                if (mute.isActiveAt(nowEpochMs)) {
                    decision = NotificationDecision(false, "muted")
                } else {
                    dao.deleteBySource(alert.source)
                }
            }
        }
        if (decision == null && alert.alertPriority == AlertPriority.INFO) {
            decision = NotificationDecision(false, "info")
        }
        if (decision == null) {
            val quietHours = quietHoursRepository?.load()
            if (quietHours != null) {
                val localTime = Instant.ofEpochMilli(nowEpochMs).atZone(zoneId).toLocalTime()
                val minuteOfDay = localTime.hour * MINUTES_PER_HOUR + localTime.minute
                val quiet = quietHours.isQuietAt(minuteOfDay)
                val bypass = alert.alertPriority == AlertPriority.URGENT && quietHours.allowUrgentBypass
                if (quiet && !bypass) {
                    decision = NotificationDecision(false, "quietHours")
                }
            }
        }
        if (decision == null) {
            val insistent = alert.alertPriority == AlertPriority.URGENT && insistentUrgentProvider()
            decision = decisionForPost(alert, insistent)
        }
        return decision
    }

    companion object {
        fun decisionForPost(
            alert: AlertEntity,
            insistent: Boolean = false,
        ): NotificationDecision =
            NotificationDecision(
                postsToShade = true,
                suppressReason = null,
                insistent = insistent,
                channelId = channelIdFor(alert.alertPriority),
                compatPriority = compatPriorityFor(alert.alertPriority),
            )

        fun channelIdFor(priority: AlertPriority): String =
            when (priority) {
                AlertPriority.INFO -> error("INFO has no notification channel")
                AlertPriority.LOW -> NotificationChannels.CHANNEL_LOW
                AlertPriority.NORMAL -> NotificationChannels.CHANNEL_NORMAL
                AlertPriority.HIGH -> NotificationChannels.CHANNEL_HIGH
                AlertPriority.URGENT -> NotificationChannels.CHANNEL_URGENT
            }

        fun compatPriorityFor(priority: AlertPriority): Int =
            when (priority) {
                AlertPriority.INFO -> error("INFO has no compat priority")
                AlertPriority.LOW -> NotificationCompat.PRIORITY_LOW
                AlertPriority.NORMAL -> NotificationCompat.PRIORITY_DEFAULT
                AlertPriority.HIGH -> NotificationCompat.PRIORITY_HIGH
                AlertPriority.URGENT -> NotificationCompat.PRIORITY_MAX
            }
    }
}
