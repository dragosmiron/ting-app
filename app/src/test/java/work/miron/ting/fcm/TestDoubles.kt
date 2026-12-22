package work.miron.ting.fcm

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import work.miron.ting.config.QuietHoursConfig
import work.miron.ting.config.QuietHoursRepository
import work.miron.ting.data.AlertDao
import work.miron.ting.data.AlertEntity
import work.miron.ting.data.AutoPruner
import work.miron.ting.data.MutedSourceDao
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

internal fun NotificationPresenter.present(alert: AlertEntity) {
    present(alert, NotificationPolicy.decisionForPost(alert))
}

internal class FakeNotificationPresenter : NotificationPresenter {
    val presented = mutableListOf<AlertEntity>()
    val cancelled = mutableListOf<Long>()
    val heartbeatWarnings = mutableListOf<Pair<String, Long>>()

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
    notificationPolicy: NotificationPolicy = NotificationPolicy(clockEpochMs = { nowEpochMs }, zoneId = ZoneOffset.UTC),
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
    mutedSourceDao: MutedSourceDao? = null,
    quietHoursRepository: QuietHoursRepository? = null,
    zoneId: ZoneId = ZoneId.systemDefault(),
    clockEpochMs: () -> Long = { System.currentTimeMillis() },
    autoPruner: AutoPruner? = null,
    snoozeScheduler: SnoozeScheduler = NoOpSnoozeScheduler,
): AlertIngestionCoordinator {
    val policy =
        NotificationPolicy(
            mutedSourceDao = mutedSourceDao,
            quietHoursRepository = quietHoursRepository,
            zoneId = zoneId,
            clockEpochMs = clockEpochMs,
        )
    return AlertIngestionCoordinator(
        alertDao = alertDao,
        alertTransitions =
            AlertTransitionsCoordinator(
                alertDao = alertDao,
                notificationPresenter = notificationPresenter,
                snoozeScheduler = snoozeScheduler,
                clockEpochMs = clockEpochMs,
                zoneId = zoneId,
                notificationPolicy = policy,
            ),
        notificationPresenter = notificationPresenter,
        notificationPolicy = policy,
        clockEpochMs = clockEpochMs,
        autoPruner = autoPruner,
    )
}
