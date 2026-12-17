package work.miron.ting.fcm

import work.miron.ting.data.AlertDao
import work.miron.ting.data.AlertEntity
import work.miron.ting.data.AlertPriority
import work.miron.ting.data.AutoPruner
import java.time.Instant

/**
 * Persists an inbound FCM data payload to Room immediately and presents an OS notification.
 */
class AlertIngestionCoordinator(
    private val alertDao: AlertDao,
    private val notificationPresenter: NotificationPresenter,
    private val clockEpochMs: () -> Long = { System.currentTimeMillis() },
    private val autoPruner: AutoPruner? = null
) {
    suspend fun ingest(data: Map<String, String>): AlertEntity {
        val priority = AlertPriority.fromWire(data["priority"])
        val receivedAt = parseTimestamp(data["timestamp"]) ?: clockEpochMs()
        val draft = AlertEntity(
            title = data["title"]?.trim().orEmpty().ifEmpty { "Alert" },
            body = data["body"]?.trim().orEmpty(),
            priority = priority.wireValue,
            source = data["source"]?.trim().orEmpty(),
            url = data["url"]?.trim().orEmpty(),
            receivedAtEpochMs = receivedAt
        )
        val insertedId = alertDao.insert(draft)
        val persisted = draft.copy(id = insertedId)
        notificationPresenter.present(persisted)
        autoPruner?.pruneIfEnabled()
        return persisted
    }

    private fun parseTimestamp(raw: String?): Long? {
        val trimmed = raw?.trim().orEmpty()
        if (trimmed.isEmpty()) return null
        trimmed.toLongOrNull()?.let { numeric ->
            return if (numeric < 1_000_000_000_000L) numeric * 1000L else numeric
        }
        return runCatching { Instant.parse(trimmed).toEpochMilli() }.getOrNull()
    }
}
