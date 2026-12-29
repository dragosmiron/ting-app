package work.miron.ting.fcm

import android.graphics.Bitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import work.miron.ting.data.AlertDao
import work.miron.ting.data.AlertEntity
import work.miron.ting.data.AlertPriority
import work.miron.ting.data.AutoPruner
import java.time.Instant
import java.util.concurrent.TimeUnit

/**
 * Persists an inbound FCM data payload to Room immediately and presents an OS notification
 * unless suppressed by per-Source Mute or scheduled Quiet Hours.
 */
private const val EPOCH_MILLIS_THRESHOLD = 1_000_000_000_000L
private const val TOPIC_PREFIX = "/topics/"

@Suppress("LongParameterList")
class AlertIngestionCoordinator(
    private val alertDao: AlertDao,
    private val alertTransitions: AlertTransitionsCoordinator,
    private val notificationPresenter: NotificationPresenter,
    private val notificationPolicy: NotificationPolicy,
    private val autoPruner: AutoPruner,
    private val heartbeatStore: HeartbeatStore,
    private val clockEpochMs: () -> Long = { System.currentTimeMillis() },
    private val imageLoader: suspend (String) -> Bitmap? = { url ->
        withContext(Dispatchers.IO) { loadAlertBitmap(url) }
    },
) {
    suspend fun ingest(
        data: Map<String, String>,
        from: String? = null,
        fcmSentAtEpochMs: Long? = null,
    ): AlertEntity? {
        val nowEpochMs = clockEpochMs()
        val serverId = resolveServerId(data["server_id"])
        when (val evaluation = evaluateSchemaVersion(data["schema_version"])) {
            SchemaEvaluation.Compatible ->
                if (serverId in heartbeatStore.schemaMismatches()) {
                    heartbeatStore.clearSchemaMismatch(serverId)
                    notificationPresenter.cancel(AndroidNotificationPresenter.schemaMismatchIdFor(serverId))
                }
            is SchemaEvaluation.Mismatch -> {
                val shouldWarn =
                    heartbeatStore.recordSchemaMismatch(
                        serverId = serverId,
                        mismatch = evaluation.mismatch,
                        versionKey = evaluation.versionKey,
                        nowEpochMs = nowEpochMs,
                    )
                if (shouldWarn) {
                    notificationPresenter.presentSchemaMismatch(
                        serverId = serverId,
                        mismatch = evaluation.mismatch,
                        observedVersionKey = evaluation.versionKey,
                    )
                }
            }
        }
        if (data["heartbeat"]?.trim()?.equals("true", ignoreCase = true) == true) {
            heartbeatStore.recordHeartbeat(serverId, nowEpochMs)
            return null
        }
        val dedupeKey = data["dedupe_key"]?.trim()?.takeIf { it.isNotEmpty() }
        val isClear = data["clear"]?.trim()?.equals("true", ignoreCase = true) == true
        return if (isClear) {
            clearMatching(dedupeKey)
        } else {
            val payload = parsePayload(data, from, fcmSentAtEpochMs, nowEpochMs)
            val existing = dedupeKey?.let { alertDao.getLatestByDedupeKey(it) }
            val persisted = updateOrInsert(existing, dedupeKey, payload)
            val decision = notificationPolicy.evaluate(persisted)
            if (decision.postsToShade) {
                val image =
                    persisted.imageUrl
                        .takeIf { it.isNotBlank() }
                        ?.let { url -> runCatching { imageLoader(url) }.getOrNull() }
                notificationPresenter.present(persisted, decision, image)
            } else if (existing != null) {
                notificationPresenter.cancel(persisted.id)
            }
            autoPruner.prune()
            persisted
        }
    }

    private suspend fun clearMatching(dedupeKey: String?): AlertEntity? {
        val existing = dedupeKey?.let { alertDao.getLatestByDedupeKey(it) } ?: return null
        return alertTransitions.resolveIncomingClear(existing)
    }

    private suspend fun updateOrInsert(
        existing: AlertEntity?,
        dedupeKey: String?,
        payload: ParsedAlertPayload,
    ): AlertEntity {
        val draft =
            AlertEntity(
                title = payload.title,
                body = payload.body,
                priority = payload.priority.wireValue,
                source = payload.source,
                url = payload.url,
                receivedAtEpochMs = payload.receivedAtEpochMs,
                sentAtEpochMs = payload.sentAtEpochMs,
                imageUrl = payload.imageUrl,
                label = payload.label,
                topic = payload.topic,
                dedupeKey = dedupeKey,
            )
        return alertTransitions.applyIncoming(existing, draft)
    }

    private fun parsePayload(
        data: Map<String, String>,
        from: String?,
        fcmSentAtEpochMs: Long?,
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
            receivedAtEpochMs = nowEpochMs,
            sentAtEpochMs = parseTimestamp(data["timestamp"]) ?: fcmSentAtEpochMs?.takeIf { it > 0L },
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
        val sentAtEpochMs: Long?,
    )

    private fun parseTimestamp(raw: String?): Long? {
        val trimmed = raw?.trim().orEmpty()
        if (trimmed.isEmpty()) return null
        val numeric = trimmed.toLongOrNull()
        val epochMs =
            if (numeric != null) {
                if (numeric < EPOCH_MILLIS_THRESHOLD) TimeUnit.SECONDS.toMillis(numeric) else numeric
            } else {
                runCatching { Instant.parse(trimmed).toEpochMilli() }.getOrNull()
            }
        return epochMs?.takeIf { it > 0L }
    }
}
