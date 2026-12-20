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
private const val MINUTES_PER_HOUR = 60
private const val EPOCH_MILLIS_THRESHOLD = 1_000_000_000_000L
private const val MILLIS_PER_SECOND = 1000L
private const val TOPIC_PREFIX = "/topics/"

class AlertIngestionCoordinator
    @Suppress("LongParameterList")
    constructor(
        private val alertDao: AlertDao,
        private val notificationPresenter: NotificationPresenter,
        private val mutedSourceDao: MutedSourceDao? = null,
        private val quietHoursRepository: QuietHoursRepository? = null,
        private val zoneId: ZoneId = ZoneId.systemDefault(),
        private val clockEpochMs: () -> Long = { System.currentTimeMillis() },
        private val autoPruner: AutoPruner? = null,
        private val snoozeScheduler: SnoozeScheduler = NoOpSnoozeScheduler,
    ) {
        suspend fun ingest(
            data: Map<String, String>,
            from: String? = null,
        ): AlertEntity? {
            val nowEpochMs = clockEpochMs()
            val dedupeKey = data["dedupe_key"]?.trim()?.takeIf { it.isNotEmpty() }
            val isClear = data["clear"]?.trim()?.equals("true", ignoreCase = true) == true
            return if (isClear) {
                clearMatching(dedupeKey, nowEpochMs)
            } else {
                val payload = parsePayload(data, from, nowEpochMs)
                val persisted = updateOrInsert(dedupeKey, payload, nowEpochMs)
                if (!shouldSuppressNotification(persisted, nowEpochMs)) {
                    notificationPresenter.present(persisted)
                }
                autoPruner?.pruneIfEnabled()
                persisted
            }
        }

        private suspend fun clearMatching(
            dedupeKey: String?,
            nowEpochMs: Long,
        ): AlertEntity? {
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

        private suspend fun updateOrInsert(
            dedupeKey: String?,
            payload: ParsedAlertPayload,
            nowEpochMs: Long,
        ): AlertEntity {
            val existing = dedupeKey?.let { alertDao.getLatestByDedupeKey(it) }
            return if (existing != null) {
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
                        topic = payload.topic,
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
                        topic = payload.topic,
                        dedupeKey = dedupeKey,
                    )
                val insertedId = alertDao.insert(draft)
                draft.copy(id = insertedId)
            }
        }

        private suspend fun shouldSuppressNotification(
            alert: AlertEntity,
            nowEpochMs: Long,
        ): Boolean = isMuted(alert, nowEpochMs) || isWithinQuietHours(alert, nowEpochMs)

        private suspend fun isMuted(
            alert: AlertEntity,
            nowEpochMs: Long,
        ): Boolean {
            val dao = mutedSourceDao
            val mute = dao?.takeIf { alert.source.isNotEmpty() }?.getBySource(alert.source)
            return when {
                mute == null -> false
                mute.isActiveAt(nowEpochMs) -> true
                else -> {
                    dao?.deleteBySource(alert.source)
                    false
                }
            }
        }

        private fun isWithinQuietHours(
            alert: AlertEntity,
            nowEpochMs: Long,
        ): Boolean {
            val repository = quietHoursRepository ?: return false
            val quietHours = repository.load()
            val localTime = Instant.ofEpochMilli(nowEpochMs).atZone(zoneId).toLocalTime()
            val minuteOfDay = localTime.hour * MINUTES_PER_HOUR + localTime.minute
            return quietHours.isQuietAt(minuteOfDay) &&
                !(alert.alertPriority.isAtLeastHigh() && quietHours.allowHighPriorityBypass)
        }

        private fun parsePayload(
            data: Map<String, String>,
            from: String?,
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
                topic = parseTopic(from),
                receivedAtEpochMs = parseTimestamp(data["timestamp"]) ?: nowEpochMs,
            )

        private fun parseTopic(from: String?): String {
            val raw = from?.trim().orEmpty()
            return if (raw.startsWith(TOPIC_PREFIX)) raw.removePrefix(TOPIC_PREFIX) else ""
        }

        private data class ParsedAlertPayload(
            val title: String,
            val body: String,
            val priority: AlertPriority,
            val source: String,
            val url: String,
            val imageUrl: String,
            val label: String,
            val topic: String,
            val receivedAtEpochMs: Long,
        )

        private fun parseTimestamp(raw: String?): Long? {
            val trimmed = raw?.trim().orEmpty()
            if (trimmed.isEmpty()) return null
            val numeric = trimmed.toLongOrNull()
            return if (numeric != null) {
                if (numeric < EPOCH_MILLIS_THRESHOLD) numeric * MILLIS_PER_SECOND else numeric
            } else {
                runCatching { Instant.parse(trimmed).toEpochMilli() }.getOrNull()
            }
        }
    }
