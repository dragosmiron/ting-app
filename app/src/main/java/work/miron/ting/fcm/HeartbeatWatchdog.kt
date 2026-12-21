package work.miron.ting.fcm

import android.content.Context
import android.content.SharedPreferences
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import org.json.JSONException
import org.json.JSONObject
import work.miron.ting.TingApplication
import java.util.concurrent.TimeUnit

interface HeartbeatStore {
    fun ensureBaseline(nowEpochMs: Long = System.currentTimeMillis())

    fun recordHeartbeat(
        serverId: String,
        nowEpochMs: Long = System.currentTimeMillis(),
    )

    fun recordWarning(
        serverId: String,
        nowEpochMs: Long = System.currentTimeMillis(),
    )

    fun forgetServer(serverId: String)

    fun serverHeartbeats(): Map<String, Long>

    fun serverWarnings(): Map<String, Long>

    fun baselineEpochMs(): Long
}

class SharedPreferencesHeartbeatStore(
    private val prefs: SharedPreferences,
) : HeartbeatStore {
    constructor(context: Context) : this(
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE),
    )

    private val lock = Any()

    override fun ensureBaseline(nowEpochMs: Long) {
        synchronized(lock) {
            if (prefs.getLong(KEY_BASELINE_MS, 0L) == 0L) {
                prefs.edit().putLong(KEY_BASELINE_MS, nowEpochMs).commit()
            }
        }
    }

    override fun recordHeartbeat(
        serverId: String,
        nowEpochMs: Long,
    ) {
        synchronized(lock) {
            val updated = readTimestampMap(KEY_SERVER_HEARTBEATS_JSON).toMutableMap()
            updated[serverId] = nowEpochMs
            writeTimestampMap(KEY_SERVER_HEARTBEATS_JSON, updated)
        }
    }

    override fun recordWarning(
        serverId: String,
        nowEpochMs: Long,
    ) {
        synchronized(lock) {
            val updated = readTimestampMap(KEY_SERVER_WARNINGS_JSON).toMutableMap()
            updated[serverId] = nowEpochMs
            writeTimestampMap(KEY_SERVER_WARNINGS_JSON, updated)
        }
    }

    override fun forgetServer(serverId: String) {
        synchronized(lock) {
            val heartbeats = readTimestampMap(KEY_SERVER_HEARTBEATS_JSON).toMutableMap()
            val warnings = readTimestampMap(KEY_SERVER_WARNINGS_JSON).toMutableMap()
            heartbeats.remove(serverId)
            warnings.remove(serverId)
            val editor =
                prefs
                    .edit()
                    .putString(KEY_SERVER_HEARTBEATS_JSON, encodeTimestampMap(heartbeats))
                    .putString(KEY_SERVER_WARNINGS_JSON, encodeTimestampMap(warnings))
            if (heartbeats.isEmpty()) {
                editor.remove(KEY_BASELINE_MS)
            }
            editor.commit()
        }
    }

    override fun serverHeartbeats(): Map<String, Long> =
        synchronized(lock) {
            readTimestampMap(KEY_SERVER_HEARTBEATS_JSON)
        }

    override fun serverWarnings(): Map<String, Long> =
        synchronized(lock) {
            readTimestampMap(KEY_SERVER_WARNINGS_JSON)
        }

    override fun baselineEpochMs(): Long = synchronized(lock) { prefs.getLong(KEY_BASELINE_MS, 0L) }

    private fun readTimestampMap(key: String): Map<String, Long> {
        val raw = prefs.getString(key, null) ?: return emptyMap()
        return try {
            val obj = JSONObject(raw)
            val result = linkedMapOf<String, Long>()
            val keys = obj.keys()
            while (keys.hasNext()) {
                val id = keys.next()
                val value = obj.optLong(id, 0L)
                if (id.isNotBlank() && value > 0L) {
                    result[id] = value
                }
            }
            result
        } catch (_: JSONException) {
            emptyMap()
        }
    }

    private fun writeTimestampMap(
        key: String,
        values: Map<String, Long>,
    ) {
        prefs.edit().putString(key, encodeTimestampMap(values)).commit()
    }

    private fun encodeTimestampMap(values: Map<String, Long>): String {
        val obj = JSONObject()
        values.forEach { (id, ts) -> obj.put(id, ts) }
        return obj.toString()
    }

    companion object {
        private const val PREFS_NAME = "ting_heartbeat"
        private const val KEY_BASELINE_MS = "baseline_epoch_ms"
        private const val KEY_SERVER_HEARTBEATS_JSON = "server_heartbeats_json"
        private const val KEY_SERVER_WARNINGS_JSON = "server_warnings_json"
    }
}

data class ServerHeartbeatStatus(
    val serverId: String,
    val lastHeartbeatEpochMs: Long,
    val isStale: Boolean,
)

sealed interface HeartbeatCheckResult {
    val serverId: String

    data class Ok(
        override val serverId: String,
    ) : HeartbeatCheckResult

    data class Cooldown(
        override val serverId: String,
    ) : HeartbeatCheckResult

    data class Stale(
        override val serverId: String,
        val hoursSinceLast: Long,
    ) : HeartbeatCheckResult
}

object HeartbeatWatchdog {
    private const val WORK_NAME = "ting_heartbeat_watchdog"
    private const val CHECK_INTERVAL_HOURS = 6L
    private const val MILLIS_PER_HOUR = 3_600_000L
    const val HEARTBEAT_TOPIC = "ting_heartbeat"
    const val DEFAULT_SERVER_ID = "ting-server"
    const val STALE_THRESHOLD_MS = 36L * MILLIS_PER_HOUR
    const val WARNING_COOLDOWN_MS = 24L * MILLIS_PER_HOUR

    fun statuses(
        store: HeartbeatStore,
        nowEpochMs: Long = System.currentTimeMillis(),
    ): List<ServerHeartbeatStatus> =
        store
            .serverHeartbeats()
            .entries
            .sortedBy { it.key }
            .map { (serverId, lastSeenMs) ->
                ServerHeartbeatStatus(
                    serverId = serverId,
                    lastHeartbeatEpochMs = lastSeenMs,
                    isStale = nowEpochMs - lastSeenMs >= STALE_THRESHOLD_MS,
                )
            }

    fun isBaselineStale(
        store: HeartbeatStore,
        nowEpochMs: Long = System.currentTimeMillis(),
    ): Boolean {
        store.ensureBaseline(nowEpochMs)
        return store.serverHeartbeats().isEmpty() && nowEpochMs - store.baselineEpochMs() >= STALE_THRESHOLD_MS
    }

    fun evaluate(
        store: HeartbeatStore,
        nowEpochMs: Long,
    ): List<HeartbeatCheckResult> {
        store.ensureBaseline(nowEpochMs)
        val heartbeats = store.serverHeartbeats()
        val warnings = store.serverWarnings()
        return if (heartbeats.isEmpty()) {
            listOf(
                evaluateSingle(
                    serverId = DEFAULT_SERVER_ID,
                    lastSeenMs = store.baselineEpochMs(),
                    lastWarningMs = warnings[DEFAULT_SERVER_ID] ?: 0L,
                    nowEpochMs = nowEpochMs,
                ),
            )
        } else {
            heartbeats.entries.sortedBy { it.key }.map { (serverId, lastSeenMs) ->
                evaluateSingle(
                    serverId = serverId,
                    lastSeenMs = lastSeenMs,
                    lastWarningMs = warnings[serverId] ?: 0L,
                    nowEpochMs = nowEpochMs,
                )
            }
        }
    }

    private fun evaluateSingle(
        serverId: String,
        lastSeenMs: Long,
        lastWarningMs: Long,
        nowEpochMs: Long,
    ): HeartbeatCheckResult {
        val elapsedMs = nowEpochMs - lastSeenMs
        return when {
            elapsedMs < STALE_THRESHOLD_MS -> HeartbeatCheckResult.Ok(serverId)
            lastWarningMs > 0L && nowEpochMs - lastWarningMs < WARNING_COOLDOWN_MS ->
                HeartbeatCheckResult.Cooldown(serverId)
            else -> HeartbeatCheckResult.Stale(serverId = serverId, hoursSinceLast = elapsedMs / MILLIS_PER_HOUR)
        }
    }

    fun checkAndNotify(
        store: HeartbeatStore,
        presenter: NotificationPresenter,
        nowEpochMs: Long = System.currentTimeMillis(),
    ): List<HeartbeatCheckResult> {
        val results = evaluate(store, nowEpochMs)
        results.filterIsInstance<HeartbeatCheckResult.Stale>().forEach { stale ->
            store.recordWarning(stale.serverId, nowEpochMs)
            presenter.presentHeartbeatWarning(stale.serverId, stale.hoursSinceLast)
        }
        return results
    }

    fun schedule(context: Context) {
        val constraints =
            Constraints
                .Builder()
                .setRequiredNetworkType(NetworkType.CONNECTED)
                .build()
        val request =
            PeriodicWorkRequestBuilder<HeartbeatWatchdogWorker>(CHECK_INTERVAL_HOURS, TimeUnit.HOURS)
                .setConstraints(constraints)
                .build()
        WorkManager.getInstance(context).enqueueUniquePeriodicWork(
            WORK_NAME,
            ExistingPeriodicWorkPolicy.KEEP,
            request,
        )
    }
}

class HeartbeatWatchdogWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {
    override suspend fun doWork(): Result {
        val app = applicationContext as? TingApplication
        if (app != null && app.configRepository.load() != null) {
            HeartbeatWatchdog.checkAndNotify(
                store = app.heartbeatStore,
                presenter = app.notificationPresenter,
            )
        }
        return Result.success()
    }
}
