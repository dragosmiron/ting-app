package work.miron.ting.fcm

import work.miron.ting.config.QuietHoursRepository
import work.miron.ting.data.AlertDao
import work.miron.ting.data.AlertEntity
import work.miron.ting.data.AlertPriority
import work.miron.ting.data.AutoPruner
import work.miron.ting.data.MutedSourceDao
import java.time.Instant
import java.time.ZoneId

/**
 * Persists an inbound FCM data payload to Room immediately and presents an OS notification
 * unless suppressed by per-Source Mute or scheduled Quiet Hours.
 */
class AlertIngestionCoordinator(
    private val alertDao: AlertDao,
    private val notificationPresenter: NotificationPresenter,
    private val mutedSourceDao: MutedSourceDao? = null,
    private val quietHoursRepository: QuietHoursRepository? = null,
    private val zoneId: ZoneId = ZoneId.systemDefault(),
    private val clockEpochMs: () -> Long = { System.currentTimeMillis() },
    private val autoPruner: AutoPruner? = null,
    private val snoozeScheduler: SnoozeScheduler = NoOpSnoozeScheduler,
) {
    suspend fun ingest(data: Map<String, String>): AlertEntity? {
        val nowEpochMs = clockEpochMs()
        val dedupeKey = data["dedupe_key"]?.trim()?.takeIf { it.isNotEmpty() }
        val isClear = data["clear"]?.trim()?.equals("true", ignoreCase = true) == true

        if (isClear) {
            val existing = dedupeKey?.let { alertDao.getLatestByDedupeKey(it) } ?: return null
            val cleared =
                existing.copy(
                    isRead = true,
                    isResolved = true,
                    snoozedUntilEpochMs = null,
                    updatedAtEpochMs = nowEpochMs,
                )
            alertDao.update(cleared)
            snoozeScheduler.cancel(existing.id)
            notificationPresenter.cancel(existing.id)
            return cleared
        }

        val payload = parsePayload(data, nowEpochMs)
        val existing = dedupeKey?.let { alertDao.getLatestByDedupeKey(it) }
        val persisted =
            if (existing != null) {
                val updated =
                    existing.copy(
                        title = payload.title,
                        body = payload.body,
                        priority = payload.priority.wireValue,
                        source = payload.source,
                        url = payload.url,
                        receivedAtEpochMs = payload.receivedAtEpochMs,
                        isRead = false,
                        isResolved = false,
                        imageUrl = payload.imageUrl,
                        label = payload.label,
                        snoozedUntilEpochMs = null,
                        updateCount = existing.updateCount + 1,
                        updatedAtEpochMs = nowEpochMs,
                    )
                alertDao.update(updated)
                if (existing.snoozedUntilEpochMs != null) {
                    snoozeScheduler.cancel(existing.id)
                }
                updated
            } else {
                val draft =
                    AlertEntity(
                        title = payload.title,
                        body = payload.body,
                        priority = payload.priority.wireValue,
                        source = payload.source,
                        url = payload.url,
                        receivedAtEpochMs = payload.receivedAtEpochMs,
                        imageUrl = payload.imageUrl,
                        label = payload.label,
                        dedupeKey = dedupeKey,
                    )
                val insertedId = alertDao.insert(draft)
                draft.copy(id = insertedId)
            }

        if (!shouldSuppressNotification(persisted, nowEpochMs)) {
            notificationPresenter.present(persisted)
        }
        autoPruner?.pruneIfEnabled()
        return persisted
    }

    private suspend fun shouldSuppressNotification(
        alert: AlertEntity,
        nowEpochMs: Long,
    ): Boolean {
        if (alert.source.isNotEmpty() && mutedSourceDao != null) {
            val mute = mutedSourceDao.getBySource(alert.source)
            if (mute != null) {
                if (mute.isActiveAt(nowEpochMs)) {
                    return true
                } else {
                    mutedSourceDao.deleteBySource(alert.source)
                }
            }
        }

        if (quietHoursRepository != null) {
            val quietHours = quietHoursRepository.load()
            val localTime = Instant.ofEpochMilli(nowEpochMs).atZone(zoneId).toLocalTime()
            val minuteOfDay = localTime.hour * 60 + localTime.minute
            if (quietHours.isQuietAt(minuteOfDay)) {
                val bypassed = alert.alertPriority == AlertPriority.HIGH && quietHours.allowHighPriorityBypass
                if (!bypassed) {
                    return true
                }
            }
        }

        return false
    }

    private fun parsePayload(
        data: Map<String, String>,
        nowEpochMs: Long,
    ): ParsedAlertPayload =
        ParsedAlertPayload(
            title = data["title"]?.trim().orEmpty().ifEmpty { "Alert" },
            body = data["body"]?.trim().orEmpty(),
            priority = AlertPriority.fromWire(data["priority"]),
            source = data["source"]?.trim().orEmpty(),
            url = data["url"]?.trim().orEmpty(),
            imageUrl = data["image"]?.trim().orEmpty(),
            label = data["label"]?.trim().orEmpty(),
            receivedAtEpochMs = parseTimestamp(data["timestamp"]) ?: nowEpochMs,
        )

    private data class ParsedAlertPayload(
        val title: String,
        val body: String,
        val priority: AlertPriority,
        val source: String,
        val url: String,
        val imageUrl: String,
        val label: String,
        val receivedAtEpochMs: Long,
    )

    private fun parseTimestamp(raw: String?): Long? {
        val trimmed = raw?.trim().orEmpty()
        if (trimmed.isEmpty()) return null
        trimmed.toLongOrNull()?.let { numeric ->
            return if (numeric < 1_000_000_000_000L) numeric * 1000L else numeric
        }
        return runCatching { Instant.parse(trimmed).toEpochMilli() }.getOrNull()
    }
}
