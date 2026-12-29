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
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.TimeUnit

@Suppress("TooManyFunctions")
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

    /**
     * Persists the mismatch for [serverId] and returns whether the local warning notification
     * should fire (missing cooldown, 24h elapsed, or [versionKey] changed).
     */
    fun recordSchemaMismatch(
        serverId: String,
        mismatch: SchemaMismatch,
        versionKey: String,
        nowEpochMs: Long = System.currentTimeMillis(),
    ): Boolean

    fun clearSchemaMismatch(serverId: String)

    fun forgetServer(serverId: String)

    fun serverHeartbeats(): Map<String, Long>

    fun serverWarnings(): Map<String, Long>

    fun schemaMismatches(): Map<String, SchemaMismatch>

    fun schemaWarningCooldowns(): Map<String, SchemaWarningCooldown>

    fun baselineEpochMs(): Long

    fun addListener(listener: () -> Unit)

    fun removeListener(listener: () -> Unit)
}

@Suppress("TooManyFunctions")
class SharedPreferencesHeartbeatStore(
    private val prefs: SharedPreferences,
) : HeartbeatStore {
    constructor(context: Context) : this(
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE),
    )

    private val lock = Any()
    private val listeners = CopyOnWriteArrayList<() -> Unit>()

    override fun addListener(listener: () -> Unit) {
        listeners.add(listener)
    }

    override fun removeListener(listener: () -> Unit) {
        listeners.remove(listener)
    }

    private fun notifyListeners() {
        listeners.forEach { it() }
    }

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
        recordTimestamp(KEY_SERVER_HEARTBEATS_JSON, serverId, nowEpochMs)
        notifyListeners()
    }

    override fun recordWarning(
        serverId: String,
        nowEpochMs: Long,
    ) {
        recordTimestamp(KEY_SERVER_WARNINGS_JSON, serverId, nowEpochMs)
        notifyListeners()
    }

    override fun recordSchemaMismatch(
        serverId: String,
        mismatch: SchemaMismatch,
        versionKey: String,
        nowEpochMs: Long,
    ): Boolean {
        val shouldWarn =
            synchronized(lock) {
                val mismatches = readMismatchMap().toMutableMap()
                mismatches[serverId] = mismatch
                val cooldowns = readCooldownMap().toMutableMap()
                val warn = shouldWarnSchemaMismatch(cooldowns[serverId], versionKey, nowEpochMs)
                if (warn) {
                    cooldowns[serverId] = SchemaWarningCooldown(versionKey, nowEpochMs)
                }
                prefs
                    .edit()
                    .putString(KEY_SCHEMA_MISMATCHES_JSON, encodeMismatchMap(mismatches))
                    .putString(KEY_SCHEMA_COOLDOWNS_JSON, encodeCooldownMap(cooldowns))
                    .commit()
                warn
            }
        notifyListeners()
        return shouldWarn
    }

    override fun clearSchemaMismatch(serverId: String) {
        val changed =
            synchronized(lock) {
                val mismatches = readMismatchMap().toMutableMap()
                val cooldowns = readCooldownMap().toMutableMap()
                val removedMismatch = mismatches.remove(serverId) != null
                val removedCooldown = cooldowns.remove(serverId) != null
                val removed = removedMismatch || removedCooldown
                if (removed) {
                    prefs
                        .edit()
                        .putString(KEY_SCHEMA_MISMATCHES_JSON, encodeMismatchMap(mismatches))
                        .putString(KEY_SCHEMA_COOLDOWNS_JSON, encodeCooldownMap(cooldowns))
                        .commit()
                }
                removed
            }
        if (changed) notifyListeners()
    }

    private fun recordTimestamp(
        key: String,
        serverId: String,
        nowEpochMs: Long,
    ) {
        synchronized(lock) {
            val updated = readTimestampMap(key).toMutableMap()
            updated[serverId] = nowEpochMs
            prefs.edit().putString(key, encodeTimestampMap(updated)).commit()
        }
    }

    override fun forgetServer(serverId: String) {
        synchronized(lock) {
            val heartbeats = readTimestampMap(KEY_SERVER_HEARTBEATS_JSON).toMutableMap()
            val warnings = readTimestampMap(KEY_SERVER_WARNINGS_JSON).toMutableMap()
            val mismatches = readMismatchMap().toMutableMap()
            val cooldowns = readCooldownMap().toMutableMap()
            heartbeats.remove(serverId)
            warnings.remove(serverId)
            mismatches.remove(serverId)
            cooldowns.remove(serverId)
            val editor =
                prefs
                    .edit()
                    .putString(KEY_SERVER_HEARTBEATS_JSON, encodeTimestampMap(heartbeats))
                    .putString(KEY_SERVER_WARNINGS_JSON, encodeTimestampMap(warnings))
                    .putString(KEY_SCHEMA_MISMATCHES_JSON, encodeMismatchMap(mismatches))
                    .putString(KEY_SCHEMA_COOLDOWNS_JSON, encodeCooldownMap(cooldowns))
            if (heartbeats.isEmpty()) {
                editor.remove(KEY_BASELINE_MS)
            }
            editor.commit()
        }
        notifyListeners()
    }

    override fun serverHeartbeats(): Map<String, Long> =
        synchronized(lock) {
            readTimestampMap(KEY_SERVER_HEARTBEATS_JSON)
        }

    override fun serverWarnings(): Map<String, Long> =
        synchronized(lock) {
            readTimestampMap(KEY_SERVER_WARNINGS_JSON)
        }

    override fun schemaMismatches(): Map<String, SchemaMismatch> =
        synchronized(lock) {
            readMismatchMap()
        }

    override fun schemaWarningCooldowns(): Map<String, SchemaWarningCooldown> =
        synchronized(lock) {
            readCooldownMap()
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

    private fun readMismatchMap(): Map<String, SchemaMismatch> {
        val raw = prefs.getString(KEY_SCHEMA_MISMATCHES_JSON, null) ?: return emptyMap()
        return try {
            val obj = JSONObject(raw)
            val result = linkedMapOf<String, SchemaMismatch>()
            val keys = obj.keys()
            while (keys.hasNext()) {
                val id = keys.next()
                val name = obj.optString(id)
                val mismatch = SchemaMismatch.entries.firstOrNull { it.name == name }
                if (id.isNotBlank() && mismatch != null) {
                    result[id] = mismatch
                }
            }
            result
        } catch (_: JSONException) {
            emptyMap()
        }
    }

    private fun readCooldownMap(): Map<String, SchemaWarningCooldown> {
        val raw = prefs.getString(KEY_SCHEMA_COOLDOWNS_JSON, null) ?: return emptyMap()
        return try {
            val obj = JSONObject(raw)
            val result = linkedMapOf<String, SchemaWarningCooldown>()
            val keys = obj.keys()
            while (keys.hasNext()) {
                val id = keys.next()
                val entry = obj.optJSONObject(id) ?: continue
                val versionKey = entry.optString(KEY_COOLDOWN_VERSION)
                val lastWarnedMs = entry.optLong(KEY_COOLDOWN_LAST_WARNED, 0L)
                if (id.isNotBlank() && versionKey.isNotEmpty() && lastWarnedMs > 0L) {
                    result[id] = SchemaWarningCooldown(versionKey, lastWarnedMs)
                }
            }
            result
        } catch (_: JSONException) {
            emptyMap()
        }
    }

    companion object {
        private const val PREFS_NAME = "ting_heartbeat"
        private const val KEY_BASELINE_MS = "baseline_epoch_ms"
        private const val KEY_SERVER_HEARTBEATS_JSON = "server_heartbeats_json"
        private const val KEY_SERVER_WARNINGS_JSON = "server_warnings_json"
        private const val KEY_SCHEMA_MISMATCHES_JSON = "schema_mismatches_json"
        private const val KEY_SCHEMA_COOLDOWNS_JSON = "schema_warning_cooldowns_json"
    }
}

private const val KEY_COOLDOWN_VERSION = "versionKey"
private const val KEY_COOLDOWN_LAST_WARNED = "lastWarnedMs"

private fun encodeTimestampMap(values: Map<String, Long>): String {
    val obj = JSONObject()
    values.forEach { (id, ts) -> obj.put(id, ts) }
    return obj.toString()
}

private fun encodeMismatchMap(values: Map<String, SchemaMismatch>): String {
    val obj = JSONObject()
    values.forEach { (id, mismatch) -> obj.put(id, mismatch.name) }
    return obj.toString()
}

private fun encodeCooldownMap(values: Map<String, SchemaWarningCooldown>): String {
    val obj = JSONObject()
    values.forEach { (id, entry) ->
        obj.put(
            id,
            JSONObject()
                .put(KEY_COOLDOWN_VERSION, entry.versionKey)
                .put(KEY_COOLDOWN_LAST_WARNED, entry.lastWarnedMs),
        )
    }
    return obj.toString()
}

data class ServerHeartbeatStatus(
    val serverId: String,
    val lastHeartbeatEpochMs: Long,
    val isStale: Boolean,
    val schemaStatus: SchemaMismatch? = null,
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
    const val HEARTBEAT_TOPIC = "ting_heartbeat"
    const val DEFAULT_SERVER_ID = "ting-server"
    val STALE_THRESHOLD_MS = TimeUnit.HOURS.toMillis(36L)
    val WARNING_COOLDOWN_MS = TimeUnit.HOURS.toMillis(24L)

    fun statuses(
        store: HeartbeatStore,
        nowEpochMs: Long = System.currentTimeMillis(),
    ): List<ServerHeartbeatStatus> {
        val heartbeats = store.serverHeartbeats()
        val mismatches = store.schemaMismatches()
        return (heartbeats.keys + mismatches.keys)
            .toSortedSet()
            .map { serverId ->
                val lastSeenMs = heartbeats[serverId] ?: 0L
                ServerHeartbeatStatus(
                    serverId = serverId,
                    lastHeartbeatEpochMs = lastSeenMs,
                    isStale = lastSeenMs > 0L && nowEpochMs - lastSeenMs >= STALE_THRESHOLD_MS,
                    schemaStatus = mismatches[serverId],
                )
            }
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
            else ->
                HeartbeatCheckResult.Stale(
                    serverId = serverId,
                    hoursSinceLast = TimeUnit.MILLISECONDS.toHours(elapsedMs),
                )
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
