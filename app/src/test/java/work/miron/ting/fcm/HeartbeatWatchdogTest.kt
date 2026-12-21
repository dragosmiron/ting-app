package work.miron.ting.fcm

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import work.miron.ting.data.TingDatabase

private class InMemoryHeartbeatStore : HeartbeatStore {
    private val heartbeats = linkedMapOf<String, Long>()
    private val warnings = linkedMapOf<String, Long>()
    private var baseline = 0L

    override fun ensureBaseline(nowEpochMs: Long) {
        if (baseline == 0L) baseline = nowEpochMs
    }

    override fun recordHeartbeat(
        serverId: String,
        nowEpochMs: Long,
    ) {
        heartbeats[serverId] = nowEpochMs
    }

    override fun recordWarning(
        serverId: String,
        nowEpochMs: Long,
    ) {
        warnings[serverId] = nowEpochMs
    }

    override fun forgetServer(serverId: String) {
        heartbeats.remove(serverId)
        warnings.remove(serverId)
    }

    override fun serverHeartbeats(): Map<String, Long> = heartbeats.toMap()

    override fun serverWarnings(): Map<String, Long> = warnings.toMap()

    override fun baselineEpochMs(): Long = baseline
}

private class RecordingHeartbeatPresenter : NotificationPresenter {
    val warnings = mutableListOf<Pair<String, Long>>()

    override fun ensureChannels() = Unit

    override fun present(
        alert: work.miron.ting.data.AlertEntity,
        decision: NotificationDecision,
    ) = Unit

    override fun presentHeartbeatWarning(
        serverId: String,
        hoursSinceLast: Long,
    ) {
        warnings.add(serverId to hoursSinceLast)
    }

    override fun cancel(alertId: Long) = Unit

    override fun cancelAll() = Unit
}

@RunWith(RobolectricTestRunner::class)
class HeartbeatWatchdogTest {
    private val hourMs = 3_600_000L

    @Test
    fun baselinePreventsAlertBeforeFirstHeartbeat() {
        val store = InMemoryHeartbeatStore()
        val presenter = RecordingHeartbeatPresenter()
        val start = 1_700_000_000_000L

        assertEquals(
            listOf(HeartbeatCheckResult.Ok(HeartbeatWatchdog.DEFAULT_SERVER_ID)),
            HeartbeatWatchdog.checkAndNotify(store, presenter, start),
        )
        assertEquals(start, store.baselineEpochMs())
        assertTrue(presenter.warnings.isEmpty())

        assertEquals(
            listOf(HeartbeatCheckResult.Ok(HeartbeatWatchdog.DEFAULT_SERVER_ID)),
            HeartbeatWatchdog.checkAndNotify(store, presenter, start + 35 * hourMs),
        )
        assertTrue(presenter.warnings.isEmpty())
    }

    @Test
    fun tracksMultipleServersIndependentlyAndRespectsCooldown() {
        val store = InMemoryHeartbeatStore()
        val presenter = RecordingHeartbeatPresenter()
        val start = 1_700_000_000_000L

        store.ensureBaseline(start)
        store.recordHeartbeat("neo2", start + 12 * hourMs)
        store.recordHeartbeat("nas", start + 40 * hourMs)

        // At +48h: neo2 is 36h stale, nas is 8h fresh.
        val results = HeartbeatWatchdog.checkAndNotify(store, presenter, start + 48 * hourMs)
        assertEquals(
            listOf(
                HeartbeatCheckResult.Ok("nas"),
                HeartbeatCheckResult.Stale("neo2", 36L),
            ),
            results,
        )
        assertEquals(listOf("neo2" to 36L), presenter.warnings)

        // 12h later: neo2 is in cooldown, nas is still fresh.
        val cooldownResults = HeartbeatWatchdog.checkAndNotify(store, presenter, start + 60 * hourMs)
        assertEquals(
            listOf(
                HeartbeatCheckResult.Ok("nas"),
                HeartbeatCheckResult.Cooldown("neo2"),
            ),
            cooldownResults,
        )
        assertEquals(listOf("neo2" to 36L), presenter.warnings)

        // 24h after warning: neo2 re-alerts, nas is 32h (still fresh).
        val realertResults = HeartbeatWatchdog.checkAndNotify(store, presenter, start + 72 * hourMs)
        assertEquals(
            listOf(
                HeartbeatCheckResult.Ok("nas"),
                HeartbeatCheckResult.Stale("neo2", 60L),
            ),
            realertResults,
        )
        assertEquals(listOf("neo2" to 36L, "neo2" to 60L), presenter.warnings)

        // Forgetting neo2 stops tracking it.
        store.forgetServer("neo2")
        assertEquals(listOf("nas"), HeartbeatWatchdog.statuses(store, start + 72 * hourMs).map { it.serverId })
    }

    @Test
    fun ingestionCoordinatorRecordsHeartbeatByServerIdWithoutStoringAlert() =
        runTest {
            val db =
                Room
                    .inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), TingDatabase::class.java)
                    .allowMainThreadQueries()
                    .build()
            try {
                val store = InMemoryHeartbeatStore()
                val presenter = RecordingHeartbeatPresenter()
                val now = 1_700_000_123_000L
                val coordinator =
                    AlertIngestionCoordinator(
                        alertDao = db.alertDao(),
                        alertTransitions = transitionsCoordinator(db, presenter, TrackingSnoozeScheduler(), now),
                        notificationPresenter = presenter,
                        notificationPolicy = NotificationPolicy(clockEpochMs = { now }),
                        clockEpochMs = { now },
                        heartbeatStore = store,
                    )

                val result =
                    coordinator.ingest(
                        mapOf(
                            "title" to "Heartbeat",
                            "body" to "Ting server heartbeat",
                            "priority" to "info",
                            "source" to "ting-server/heartbeat",
                            "server_id" to "neo2",
                            "heartbeat" to "true",
                        ),
                    )

                assertNull(result)
                assertEquals(mapOf("neo2" to now), store.serverHeartbeats())
                assertTrue(
                    db
                        .alertDao()
                        .observeFilteredNewestFirst("", false, emptyList(), null)
                        .first()
                        .isEmpty(),
                )
                assertTrue(presenter.warnings.isEmpty())
            } finally {
                db.close()
            }
        }
}
