package work.miron.ting.fcm

import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import work.miron.ting.data.AutoPruner

@RunWith(RobolectricTestRunner::class)
class HeartbeatWatchdogTest {
    private val hourMs = 3_600_000L

    @Test
    fun baselinePreventsAlertBeforeFirstHeartbeat() {
        val store = InMemoryHeartbeatStore()
        val presenter = FakeNotificationPresenter()
        val start = 1_700_000_000_000L

        assertEquals(
            listOf(HeartbeatCheckResult.Ok(HeartbeatWatchdog.DEFAULT_SERVER_ID)),
            HeartbeatWatchdog.checkAndNotify(store, presenter, start),
        )
        assertEquals(start, store.baselineEpochMs())
        assertTrue(presenter.heartbeatWarnings.isEmpty())

        assertEquals(
            listOf(HeartbeatCheckResult.Ok(HeartbeatWatchdog.DEFAULT_SERVER_ID)),
            HeartbeatWatchdog.checkAndNotify(store, presenter, start + 35 * hourMs),
        )
        assertTrue(presenter.heartbeatWarnings.isEmpty())
    }

    @Test
    fun tracksMultipleServersIndependentlyAndRespectsCooldown() {
        val store = InMemoryHeartbeatStore()
        val presenter = FakeNotificationPresenter()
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
        assertEquals(listOf("neo2" to 36L), presenter.heartbeatWarnings)

        // 12h later: neo2 is in cooldown, nas is still fresh.
        val cooldownResults = HeartbeatWatchdog.checkAndNotify(store, presenter, start + 60 * hourMs)
        assertEquals(
            listOf(
                HeartbeatCheckResult.Ok("nas"),
                HeartbeatCheckResult.Cooldown("neo2"),
            ),
            cooldownResults,
        )
        assertEquals(listOf("neo2" to 36L), presenter.heartbeatWarnings)

        // 24h after warning: neo2 re-alerts, nas is 32h (still fresh).
        val realertResults = HeartbeatWatchdog.checkAndNotify(store, presenter, start + 72 * hourMs)
        assertEquals(
            listOf(
                HeartbeatCheckResult.Ok("nas"),
                HeartbeatCheckResult.Stale("neo2", 60L),
            ),
            realertResults,
        )
        assertEquals(listOf("neo2" to 36L, "neo2" to 60L), presenter.heartbeatWarnings)

        // Forgetting neo2 stops tracking it.
        store.forgetServer("neo2")
        assertEquals(listOf("nas"), HeartbeatWatchdog.statuses(store, start + 72 * hourMs).map { it.serverId })
    }

    @Test
    fun statusesIncludeSchemaMismatchServersWithoutHeartbeatSortedByServerId() {
        val store = InMemoryHeartbeatStore()
        val now = 1_700_000_000_000L
        store.recordHeartbeat("alpha", now - 1_000L)
        store.recordHeartbeat("nas", now - 1_000L)
        store.recordSchemaMismatch("nas", SchemaMismatch.UPDATE_SERVER, "missing", now)
        store.recordSchemaMismatch("neo2", SchemaMismatch.UPDATE_APP, "2", now)

        assertEquals(
            listOf(
                ServerHeartbeatStatus(
                    serverId = "alpha",
                    lastHeartbeatEpochMs = now - 1_000L,
                    isStale = false,
                    schemaStatus = null,
                ),
                ServerHeartbeatStatus(
                    serverId = "nas",
                    lastHeartbeatEpochMs = now - 1_000L,
                    isStale = false,
                    schemaStatus = SchemaMismatch.UPDATE_SERVER,
                ),
                ServerHeartbeatStatus(
                    serverId = "neo2",
                    lastHeartbeatEpochMs = 0L,
                    isStale = false,
                    schemaStatus = SchemaMismatch.UPDATE_APP,
                ),
            ),
            HeartbeatWatchdog.statuses(store, now),
        )
    }

    @Test
    fun `in-memory store tracks schema state, cooldowns, forget, and listeners`() {
        val store = InMemoryHeartbeatStore()
        var count = 0
        val listener: () -> Unit = { count++ }
        store.addListener(listener)

        store.recordHeartbeat("neo2", 10_000L)
        store.recordWarning("neo2", 20_000L)
        assertTrue(store.recordSchemaMismatch("neo2", SchemaMismatch.UPDATE_APP, "2", 30_000L))
        assertFalse(store.recordSchemaMismatch("neo2", SchemaMismatch.UPDATE_APP, "2", 40_000L))
        assertEquals(mapOf("neo2" to SchemaMismatch.UPDATE_APP), store.schemaMismatches())
        assertEquals(mapOf("neo2" to SchemaWarningCooldown("2", 30_000L)), store.schemaWarningCooldowns())

        store.clearSchemaMismatch("neo2")
        assertTrue(store.schemaMismatches().isEmpty())
        assertEquals(mapOf("neo2" to SchemaWarningCooldown("2", 30_000L)), store.schemaWarningCooldowns())
        assertEquals(mapOf("neo2" to 10_000L), store.serverHeartbeats())

        store.recordSchemaMismatch("neo2", SchemaMismatch.UPDATE_SERVER, "missing", 50_000L)
        store.forgetServer("neo2")
        assertTrue(store.schemaMismatches().isEmpty())
        assertTrue(store.schemaWarningCooldowns().isEmpty())
        assertTrue(store.serverHeartbeats().isEmpty())
        assertTrue(store.serverWarnings().isEmpty())
        assertEquals(7, count)

        store.removeListener(listener)
        store.recordHeartbeat("neo2", 60_000L)
        assertEquals(7, count)
    }

    @Test
    fun ingestionCoordinatorRecordsHeartbeatByServerIdWithoutStoringAlert() =
        runTest {
            val db = inMemoryTingDatabase()
            try {
                val store = InMemoryHeartbeatStore()
                val presenter = FakeNotificationPresenter()
                val now = 1_700_000_123_000L
                val transitions = transitionsCoordinator(db, presenter, TrackingSnoozeScheduler(), now)
                val coordinator =
                    AlertIngestionCoordinator(
                        alertDao = db.alertDao(),
                        alertTransitions = transitions,
                        notificationPresenter = presenter,
                        notificationPolicy = fakeNotificationPolicy(clockEpochMs = { now }),
                        autoPruner =
                            AutoPruner(
                                preferencesRepository = InMemoryRetentionPreferencesRepository(),
                                alertTransitions = transitions,
                            ),
                        heartbeatStore = store,
                        clockEpochMs = { now },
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
                assertTrue(presenter.heartbeatWarnings.isEmpty())
            } finally {
                db.close()
            }
        }
}
