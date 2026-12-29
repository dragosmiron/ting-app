package work.miron.ting.fcm

import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import work.miron.ting.data.TingDatabase

@RunWith(RobolectricTestRunner::class)
class SchemaIngestionTest {
    private lateinit var db: TingDatabase
    private lateinit var presenter: FakeNotificationPresenter
    private lateinit var store: InMemoryHeartbeatStore

    @Before
    fun setUp() {
        db = inMemoryTingDatabase()
        presenter = FakeNotificationPresenter()
        store = InMemoryHeartbeatStore()
    }

    @After
    fun tearDown() {
        db.close()
    }

    private fun coordinator(now: () -> Long): AlertIngestionCoordinator =
        ingestionCoordinator(
            alertDao = db.alertDao(),
            notificationPresenter = presenter,
            clockEpochMs = now,
            heartbeatStore = store,
        )

    @Test
    fun `alert with missing schema_version is stored presented and warns update server`() =
        runTest {
            val now = 1_700_000_000_000L
            val saved =
                coordinator { now }.ingest(
                    mapOf("title" to "Disk full", "priority" to "high", "source" to "gatus"),
                )

            assertNotNull(saved)
            assertEquals(listOf(saved), presenter.presented)
            val alerts = db.alertDao().observeFilteredNewestFirst("", false, emptyList(), null).first()
            assertEquals(1, alerts.size)
            assertEquals(mapOf("ting-server" to SchemaMismatch.UPDATE_SERVER), store.schemaMismatches())
            assertEquals(
                listOf(Triple("ting-server", SchemaMismatch.UPDATE_SERVER, "missing")),
                presenter.schemaMismatchWarnings,
            )
            assertTrue(store.serverHeartbeats().isEmpty())
        }

    @Test
    fun `alert with schema_version above current warns update app and still ingests`() =
        runTest {
            val now = 1_700_000_000_000L
            val saved =
                coordinator { now }.ingest(
                    mapOf(
                        "title" to "New wire format",
                        "priority" to "high",
                        "schema_version" to "2",
                        "server_id" to "  neo2  ",
                    ),
                )

            assertNotNull(saved)
            assertEquals(listOf(saved), presenter.presented)
            assertEquals(mapOf("neo2" to SchemaMismatch.UPDATE_APP), store.schemaMismatches())
            assertEquals(
                listOf(Triple("neo2", SchemaMismatch.UPDATE_APP, "2")),
                presenter.schemaMismatchWarnings,
            )
            assertTrue(store.serverHeartbeats().isEmpty())
        }

    @Test
    fun `clear payload with missing schema_version still resolves and warns update server`() =
        runTest {
            var now = 1_700_000_000_000L
            val coordinator = coordinator { now }
            val initial =
                coordinator.ingest(
                    mapOf(
                        "title" to "Disk full",
                        "source" to "gatus",
                        "dedupe_key" to "disk-neo2",
                        "schema_version" to "1",
                    ),
                )!!
            now += 60_000L
            val cleared =
                coordinator.ingest(
                    mapOf("dedupe_key" to "disk-neo2", "clear" to "true"),
                )

            assertNotNull(cleared)
            assertTrue(cleared!!.isResolved)
            assertEquals(initial.id, cleared.id)
            assertEquals(mapOf("ting-server" to SchemaMismatch.UPDATE_SERVER), store.schemaMismatches())
            assertEquals(
                listOf(Triple("ting-server", SchemaMismatch.UPDATE_SERVER, "missing")),
                presenter.schemaMismatchWarnings,
            )
        }

    @Test
    fun `compatible schema_version clears mismatch but retains cooldown so flapping does not re-warn`() =
        runTest {
            var now = 1_700_000_000_000L
            val start = now
            val hourMs = 3_600_000L
            val coordinator = coordinator { now }
            coordinator.ingest(
                mapOf("title" to "Old", "schema_version" to "5", "server_id" to "neo2"),
            )
            assertEquals(mapOf("neo2" to SchemaMismatch.UPDATE_APP), store.schemaMismatches())
            assertEquals(mapOf("neo2" to SchemaWarningCooldown("5", start)), store.schemaWarningCooldowns())
            assertEquals(1, presenter.schemaMismatchWarnings.size)

            now += 60_000L
            coordinator.ingest(
                mapOf("title" to "Fixed", "schema_version" to "1", "server_id" to "neo2"),
            )
            assertTrue(store.schemaMismatches().isEmpty())
            assertEquals(mapOf("neo2" to SchemaWarningCooldown("5", start)), store.schemaWarningCooldowns())
            assertEquals(1, presenter.schemaMismatchWarnings.size)
            assertEquals(listOf(AndroidNotificationPresenter.schemaMismatchIdFor("neo2")), presenter.cancelled)

            // Same version key after compatible within 24h: mismatch returns but warning stays suppressed.
            now += 60_000L
            coordinator.ingest(
                mapOf("title" to "Flap", "schema_version" to "5", "server_id" to "neo2"),
            )
            assertEquals(mapOf("neo2" to SchemaMismatch.UPDATE_APP), store.schemaMismatches())
            assertEquals(1, presenter.schemaMismatchWarnings.size)
            assertEquals(mapOf("neo2" to SchemaWarningCooldown("5", start)), store.schemaWarningCooldowns())

            // Changed version key warns immediately.
            now += 60_000L
            coordinator.ingest(
                mapOf("title" to "Flap 2", "schema_version" to "6", "server_id" to "neo2"),
            )
            assertEquals(2, presenter.schemaMismatchWarnings.size)
            assertEquals(SchemaWarningCooldown("6", now), store.schemaWarningCooldowns()["neo2"])

            // After 24h from the last warning, the same version key warns again.
            now += 24 * hourMs
            coordinator.ingest(
                mapOf("title" to "Flap 3", "schema_version" to "6", "server_id" to "neo2"),
            )
            assertEquals(3, presenter.schemaMismatchWarnings.size)
            assertEquals(SchemaWarningCooldown("6", now), store.schemaWarningCooldowns()["neo2"])
        }

    @Test
    fun `heartbeat evaluates schema and records heartbeat without storing alert`() =
        runTest {
            val now = 1_700_000_000_000L
            val result =
                coordinator { now }.ingest(
                    mapOf(
                        "heartbeat" to "true",
                        "server_id" to "neo2",
                        "schema_version" to "1",
                    ),
                )

            assertNull(result)
            assertEquals(mapOf("neo2" to now), store.serverHeartbeats())
            assertTrue(store.schemaMismatches().isEmpty())
            assertTrue(presenter.schemaMismatchWarnings.isEmpty())
            val alerts = db.alertDao().observeFilteredNewestFirst("", false, emptyList(), null).first()
            assertTrue(alerts.isEmpty())
        }

    @Test
    fun `heartbeat with missing schema_version warns update server and still records heartbeat`() =
        runTest {
            val now = 1_700_000_000_000L
            val result = coordinator { now }.ingest(mapOf("heartbeat" to "true", "server_id" to "neo2"))

            assertNull(result)
            assertEquals(mapOf("neo2" to now), store.serverHeartbeats())
            assertEquals(mapOf("neo2" to SchemaMismatch.UPDATE_SERVER), store.schemaMismatches())
            assertEquals(
                listOf(Triple("neo2", SchemaMismatch.UPDATE_SERVER, "missing")),
                presenter.schemaMismatchWarnings,
            )
        }

    @Test
    fun `repeated mismatch is suppressed within 24h and renotifies after 24h or version key change`() =
        runTest {
            var now = 1_700_000_000_000L
            val coordinator = coordinator { now }
            val hourMs = 3_600_000L

            coordinator.ingest(mapOf("title" to "A", "schema_version" to "2", "server_id" to "neo2"))
            assertEquals(1, presenter.schemaMismatchWarnings.size)

            now += 60_000L
            coordinator.ingest(mapOf("title" to "B", "schema_version" to "2", "server_id" to "neo2"))
            assertEquals(1, presenter.schemaMismatchWarnings.size)

            now += 60_000L
            coordinator.ingest(mapOf("title" to "C", "schema_version" to "3", "server_id" to "neo2"))
            assertEquals(2, presenter.schemaMismatchWarnings.size)
            assertEquals(
                Triple("neo2", SchemaMismatch.UPDATE_APP, "3"),
                presenter.schemaMismatchWarnings.last(),
            )
            assertEquals(1, store.schemaWarningCooldowns().size)
            assertEquals(SchemaWarningCooldown("3", now), store.schemaWarningCooldowns()["neo2"])

            now += hourMs
            coordinator.ingest(mapOf("title" to "D", "schema_version" to "3", "server_id" to "neo2"))
            assertEquals(2, presenter.schemaMismatchWarnings.size)

            now += 24 * hourMs
            coordinator.ingest(mapOf("title" to "E", "schema_version" to "3", "server_id" to "neo2"))
            assertEquals(3, presenter.schemaMismatchWarnings.size)
            assertEquals(SchemaWarningCooldown("3", now), store.schemaWarningCooldowns()["neo2"])
        }

    @Test
    fun `tracks schema mismatches and cooldowns independently per server`() =
        runTest {
            val now = 1_700_000_000_000L
            val coordinator = coordinator { now }

            coordinator.ingest(mapOf("title" to "A", "schema_version" to "2", "server_id" to "neo2"))
            coordinator.ingest(mapOf("title" to "B", "server_id" to "nas"))

            assertEquals(
                mapOf("neo2" to SchemaMismatch.UPDATE_APP, "nas" to SchemaMismatch.UPDATE_SERVER),
                store.schemaMismatches(),
            )
            assertEquals(setOf("neo2", "nas"), store.schemaWarningCooldowns().keys)
            assertEquals(2, presenter.schemaMismatchWarnings.size)
        }

    @Test
    fun `server_id falls back to default for alerts missing or blank server_id`() =
        runTest {
            val now = 1_700_000_000_000L
            val coordinator = coordinator { now }

            coordinator.ingest(mapOf("title" to "Absent"))
            assertEquals(mapOf("ting-server" to SchemaMismatch.UPDATE_SERVER), store.schemaMismatches())

            coordinator.ingest(mapOf("title" to "Blank", "server_id" to "   "))
            assertEquals(mapOf("ting-server" to SchemaMismatch.UPDATE_SERVER), store.schemaMismatches())
            assertEquals(1, store.schemaWarningCooldowns().size)
        }
}
