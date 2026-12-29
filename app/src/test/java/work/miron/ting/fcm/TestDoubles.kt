package work.miron.ting.fcm

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import work.miron.ting.config.QuietHoursConfig
import work.miron.ting.config.QuietHoursRepository
import work.miron.ting.config.RetentionPreferences
import work.miron.ting.config.RetentionPreferencesRepository
import work.miron.ting.data.AlertDao
import work.miron.ting.data.AlertEntity
import work.miron.ting.data.AutoPruner
import work.miron.ting.data.MutedSourceDao
import work.miron.ting.data.MutedSourceEntity
import work.miron.ting.data.TingDatabase
import java.time.ZoneId
import java.time.ZoneOffset

internal class InMemoryQuietHoursRepository(
    initial: QuietHoursConfig = QuietHoursConfig(),
) : QuietHoursRepository {
    private val state = MutableStateFlow(initial)
    override val config: StateFlow<QuietHoursConfig> = state

    override fun load(): QuietHoursConfig = state.value

    override fun save(config: QuietHoursConfig) {
        state.value = config
    }
}

internal class FakeMutedSourceDao : MutedSourceDao {
    private val entries = MutableStateFlow<Map<String, MutedSourceEntity>>(emptyMap())

    override fun observeAll(): Flow<List<MutedSourceEntity>> = entries.map { map -> map.values.sortedBy { it.source } }

    override suspend fun getBySource(source: String): MutedSourceEntity? = entries.value[source]

    override suspend fun upsert(mutedSource: MutedSourceEntity) {
        entries.value = entries.value + (mutedSource.source to mutedSource)
    }

    override suspend fun deleteBySource(source: String) {
        entries.value = entries.value - source
    }

    override suspend fun deleteAll() {
        entries.value = emptyMap()
    }
}

internal class InMemoryRetentionPreferencesRepository(
    initial: RetentionPreferences = RetentionPreferences(),
) : RetentionPreferencesRepository {
    private var current: RetentionPreferences = initial

    override fun load(): RetentionPreferences = current

    override fun save(preferences: RetentionPreferences) {
        current = preferences
    }
}

internal class InMemoryHeartbeatStore : HeartbeatStore {
    private val heartbeats = linkedMapOf<String, Long>()
    private val warnings = linkedMapOf<String, Long>()
    private val mismatches = linkedMapOf<String, SchemaMismatch>()
    private val cooldowns = linkedMapOf<String, SchemaWarningCooldown>()
    private val listeners = mutableListOf<() -> Unit>()
    private var baseline = 0L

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
        if (baseline == 0L) baseline = nowEpochMs
    }

    override fun recordHeartbeat(
        serverId: String,
        nowEpochMs: Long,
    ) {
        heartbeats[serverId] = nowEpochMs
        notifyListeners()
    }

    override fun recordWarning(
        serverId: String,
        nowEpochMs: Long,
    ) {
        warnings[serverId] = nowEpochMs
        notifyListeners()
    }

    override fun recordSchemaMismatch(
        serverId: String,
        mismatch: SchemaMismatch,
        versionKey: String,
        nowEpochMs: Long,
    ): Boolean {
        mismatches[serverId] = mismatch
        val shouldWarn = shouldWarnSchemaMismatch(cooldowns[serverId], versionKey, nowEpochMs)
        if (shouldWarn) {
            cooldowns[serverId] = SchemaWarningCooldown(versionKey, nowEpochMs)
        }
        notifyListeners()
        return shouldWarn
    }

    override fun clearSchemaMismatch(serverId: String) {
        val removedMismatch = mismatches.remove(serverId) != null
        val removedCooldown = cooldowns.remove(serverId) != null
        if (removedMismatch || removedCooldown) notifyListeners()
    }

    override fun forgetServer(serverId: String) {
        heartbeats.remove(serverId)
        warnings.remove(serverId)
        mismatches.remove(serverId)
        cooldowns.remove(serverId)
        notifyListeners()
    }

    override fun serverHeartbeats(): Map<String, Long> = heartbeats.toMap()

    override fun serverWarnings(): Map<String, Long> = warnings.toMap()

    override fun schemaMismatches(): Map<String, SchemaMismatch> = mismatches.toMap()

    override fun schemaWarningCooldowns(): Map<String, SchemaWarningCooldown> = cooldowns.toMap()

    override fun baselineEpochMs(): Long = baseline
}

internal fun fakeNotificationPolicy(
    mutedSourceDao: MutedSourceDao = FakeMutedSourceDao(),
    quietHoursRepository: QuietHoursRepository = InMemoryQuietHoursRepository(),
    zoneId: ZoneId = ZoneOffset.UTC,
    clockEpochMs: () -> Long = { System.currentTimeMillis() },
    insistentUrgentProvider: () -> Boolean = { false },
): NotificationPolicy =
    NotificationPolicy(
        mutedSourceDao = mutedSourceDao,
        quietHoursRepository = quietHoursRepository,
        zoneId = zoneId,
        clockEpochMs = clockEpochMs,
        insistentUrgentProvider = insistentUrgentProvider,
    )

internal fun NotificationPresenter.present(alert: AlertEntity) {
    present(alert, NotificationPolicy.decisionForPost(alert))
}

internal class FakeNotificationPresenter : NotificationPresenter {
    val presented = mutableListOf<AlertEntity>()
    val cancelled = mutableListOf<Long>()
    val heartbeatWarnings = mutableListOf<Pair<String, Long>>()
    val schemaMismatchWarnings = mutableListOf<Triple<String, SchemaMismatch, String>>()

    override fun ensureChannels() = Unit

    override fun present(
        alert: AlertEntity,
        decision: NotificationDecision,
    ) {
        presented.add(alert)
    }

    override fun presentHeartbeatWarning(
        serverId: String,
        hoursSinceLast: Long,
    ) {
        heartbeatWarnings.add(serverId to hoursSinceLast)
    }

    override fun presentSchemaMismatch(
        serverId: String,
        mismatch: SchemaMismatch,
        observedVersionKey: String,
    ) {
        schemaMismatchWarnings.add(Triple(serverId, mismatch, observedVersionKey))
    }

    override fun presentTestNotification() = Unit

    override fun cancel(alertId: Long) {
        cancelled.add(alertId)
    }

    override fun cancelAll() = Unit
}

internal class TrackingNotificationPresenter : NotificationPresenter {
    val presented = mutableListOf<AlertEntity>()
    val active = linkedSetOf<Long>()
    val cancelled = mutableListOf<Long>()
    var cancelAllCount = 0

    override fun ensureChannels() = Unit

    override fun present(
        alert: AlertEntity,
        decision: NotificationDecision,
    ) {
        if (alert.archived) return
        presented.add(alert)
        active.add(alert.id)
    }

    override fun presentTestNotification() = Unit

    override fun presentHeartbeatWarning(
        serverId: String,
        hoursSinceLast: Long,
    ) = Unit

    override fun cancel(alertId: Long) {
        cancelled.add(alertId)
        active.remove(alertId)
    }

    override fun cancelAll() {
        cancelAllCount++
        active.clear()
    }
}

internal class TrackingSnoozeScheduler : SnoozeScheduler {
    val pending = mutableMapOf<Long, Long>()
    val scheduled = mutableListOf<Pair<Long, Long>>()
    val cancelled = mutableListOf<Long>()

    override fun schedule(
        alertId: Long,
        triggerAtEpochMs: Long,
    ) {
        pending[alertId] = triggerAtEpochMs
        scheduled.add(alertId to triggerAtEpochMs)
    }

    override fun cancel(alertId: Long) {
        pending.remove(alertId)
        cancelled.add(alertId)
    }
}

internal fun inMemoryTingDatabase(): TingDatabase =
    Room
        .inMemoryDatabaseBuilder(
            ApplicationProvider.getApplicationContext<Context>(),
            TingDatabase::class.java,
        ).allowMainThreadQueries()
        .build()

internal fun transitionsCoordinator(
    db: TingDatabase,
    notificationPresenter: NotificationPresenter,
    snoozeScheduler: SnoozeScheduler,
    nowEpochMs: Long,
    notificationPolicy: NotificationPolicy =
        fakeNotificationPolicy(
            mutedSourceDao = db.mutedSourceDao(),
            clockEpochMs = { nowEpochMs },
            zoneId = ZoneOffset.UTC,
        ),
): AlertTransitionsCoordinator =
    AlertTransitionsCoordinator(
        alertDao = db.alertDao(),
        notificationPresenter = notificationPresenter,
        snoozeScheduler = snoozeScheduler,
        clockEpochMs = { nowEpochMs },
        zoneId = ZoneOffset.UTC,
        notificationPolicy = notificationPolicy,
    )

@Suppress("LongParameterList")
internal fun ingestionCoordinator(
    alertDao: AlertDao,
    notificationPresenter: NotificationPresenter,
    mutedSourceDao: MutedSourceDao = FakeMutedSourceDao(),
    quietHoursRepository: QuietHoursRepository = InMemoryQuietHoursRepository(),
    zoneId: ZoneId = ZoneId.systemDefault(),
    clockEpochMs: () -> Long = { System.currentTimeMillis() },
    autoPruner: AutoPruner? = null,
    heartbeatStore: HeartbeatStore = InMemoryHeartbeatStore(),
    snoozeScheduler: SnoozeScheduler = NoOpSnoozeScheduler,
): AlertIngestionCoordinator {
    val policy =
        NotificationPolicy(
            mutedSourceDao = mutedSourceDao,
            quietHoursRepository = quietHoursRepository,
            zoneId = zoneId,
            clockEpochMs = clockEpochMs,
        )
    val transitions =
        AlertTransitionsCoordinator(
            alertDao = alertDao,
            notificationPresenter = notificationPresenter,
            snoozeScheduler = snoozeScheduler,
            clockEpochMs = clockEpochMs,
            zoneId = zoneId,
            notificationPolicy = policy,
        )
    return AlertIngestionCoordinator(
        alertDao = alertDao,
        alertTransitions = transitions,
        notificationPresenter = notificationPresenter,
        notificationPolicy = policy,
        autoPruner =
            autoPruner
                ?: AutoPruner(
                    preferencesRepository = InMemoryRetentionPreferencesRepository(),
                    alertTransitions = transitions,
                ),
        heartbeatStore = heartbeatStore,
        clockEpochMs = clockEpochMs,
    )
}
