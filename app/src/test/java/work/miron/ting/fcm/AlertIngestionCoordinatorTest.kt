package work.miron.ting.fcm

import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import work.miron.ting.config.QuietHoursConfig
import work.miron.ting.data.AlertEntity
import work.miron.ting.data.AlertPriority
import work.miron.ting.data.MutedSourceEntity
import work.miron.ting.data.TingDatabase
import java.time.Instant
import java.time.ZoneOffset

@RunWith(RobolectricTestRunner::class)
class AlertIngestionCoordinatorTest {
    private lateinit var db: TingDatabase
    private lateinit var fakePresenter: FakeNotificationPresenter
    private lateinit var fakeScheduler: TrackingSnoozeScheduler

    @Before
    fun setUp() {
        db = inMemoryTingDatabase()
        fakePresenter = FakeNotificationPresenter()
        fakeScheduler = TrackingSnoozeScheduler()
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun `ingests data payload into Room and presents matching priority notification`() =
        runTest {
            val coordinator =
                ingestionCoordinator(
                    alertDao = db.alertDao(),
                    notificationPresenter = fakePresenter,
                    clockEpochMs = { 1_700_000_000_000L },
                )

            val saved =
                coordinator.ingest(
                    mapOf(
                        "title" to "Disk full on neo2",
                        "body" to "/var/lib/docker is at 95%",
                        "priority" to "high",
                        "source" to "gatus",
                        "url" to "https://status.miron.work",
                    ),
                )

            val stored = db.alertDao().observeFilteredNewestFirst("", false, emptyList(), null).first()
            assertEquals(1, stored.size)
            assertEquals("Disk full on neo2", stored[0].title)
            assertEquals("/var/lib/docker is at 95%", stored[0].body)
            assertEquals(AlertPriority.HIGH, stored[0].alertPriority)
            assertEquals("gatus", stored[0].source)
            assertEquals("https://status.miron.work", stored[0].url)
            assertEquals(1_700_000_000_000L, stored[0].receivedAtEpochMs)

            assertEquals(listOf(saved), fakePresenter.presented)
        }

    @Test
    fun `stores info priority alert without presenting a notification`() =
        runTest {
            val coordinator =
                ingestionCoordinator(
                    alertDao = db.alertDao(),
                    notificationPresenter = fakePresenter,
                    clockEpochMs = { 1_700_000_000_000L },
                )

            val saved =
                coordinator.ingest(
                    mapOf(
                        "title" to "Backup complete",
                        "body" to "Nightly sync finished",
                        "priority" to "info",
                        "source" to "cron",
                    ),
                )

            val stored = db.alertDao().observeFilteredNewestFirst("", false, emptyList(), null).first()
            assertEquals(1, stored.size)
            assertEquals(AlertPriority.INFO, stored[0].alertPriority)
            assertEquals(emptyList<AlertEntity>(), fakePresenter.presented)
            assertEquals(saved, stored[0])
        }

    @Test
    fun `defaults unknown priority to normal and parses ISO timestamp`() =
        runTest {
            val coordinator =
                ingestionCoordinator(
                    alertDao = db.alertDao(),
                    notificationPresenter = fakePresenter,
                    clockEpochMs = { 999L },
                )

            val saved =
                coordinator.ingest(
                    mapOf(
                        "title" to "Backup finished",
                        "body" to "Snapshot complete",
                        "priority" to "bogus",
                        "timestamp" to "2026-01-01T00:00:00Z",
                    ),
                )

            assertEquals(AlertPriority.NORMAL, saved!!.alertPriority)
            assertEquals(999L, saved.receivedAtEpochMs)
            assertEquals(1_767_225_600_000L, saved.sentAtEpochMs)
        }

    @Test
    fun `suppresses notification when source is muted indefinitely but persists alert to Room`() =
        runTest {
            db.mutedSourceDao().upsert(MutedSourceEntity(source = "gatus", mutedUntilEpochMs = null))
            val coordinator =
                ingestionCoordinator(
                    alertDao = db.alertDao(),
                    notificationPresenter = fakePresenter,
                    mutedSourceDao = db.mutedSourceDao(),
                    clockEpochMs = { 1_700_000_000_000L },
                )

            val saved =
                coordinator.ingest(
                    mapOf(
                        "title" to "Noisy check",
                        "body" to "Flapping",
                        "priority" to "high",
                        "source" to "gatus",
                    ),
                )

            val stored = db.alertDao().observeFilteredNewestFirst("", false, emptyList(), null).first()
            assertEquals(listOf(saved), stored)
            assertEquals(emptyList<AlertEntity>(), fakePresenter.presented)
        }

    @Test
    fun `suppresses notification while timed mute is active and resumes presenting after mute expires`() =
        runTest {
            var now = 1_700_000_000_000L
            db.mutedSourceDao().upsert(
                MutedSourceEntity(source = "gatus", mutedUntilEpochMs = now + 3_600_000L),
            )
            val coordinator =
                ingestionCoordinator(
                    alertDao = db.alertDao(),
                    notificationPresenter = fakePresenter,
                    mutedSourceDao = db.mutedSourceDao(),
                    clockEpochMs = { now },
                )

            coordinator.ingest(mapOf("title" to "During mute", "source" to "gatus"))
            assertEquals(
                1,
                db
                    .alertDao()
                    .observeFilteredNewestFirst("", false, emptyList(), null)
                    .first()
                    .size,
            )
            assertEquals(emptyList<AlertEntity>(), fakePresenter.presented)

            // Advance past expiration
            now += 3_600_000L
            val afterExpiry = coordinator.ingest(mapOf("title" to "After mute", "source" to "gatus"))
            assertEquals(
                2,
                db
                    .alertDao()
                    .observeFilteredNewestFirst("", false, emptyList(), null)
                    .first()
                    .size,
            )
            assertEquals(listOf(afterExpiry), fakePresenter.presented)
            assertEquals(null, db.mutedSourceDao().getBySource("gatus"))
        }

    @Test
    fun `suppresses low and normal priority during overnight quiet hours wrapping midnight while persisting to Room`() =
        runTest {
            val quietRepo =
                InMemoryQuietHoursRepository(
                    QuietHoursConfig(
                        enabled = true,
                        startMinuteOfDay = 22 * 60,
                        endMinuteOfDay = 7 * 60,
                        allowUrgentBypass = false,
                    ),
                )
            var now = Instant.parse("2026-01-10T23:30:00Z").toEpochMilli()
            val coordinator =
                ingestionCoordinator(
                    alertDao = db.alertDao(),
                    notificationPresenter = fakePresenter,
                    quietHoursRepository = quietRepo,
                    zoneId = ZoneOffset.UTC,
                    clockEpochMs = { now },
                )

            coordinator.ingest(mapOf("title" to "Late low", "priority" to "low"))
            now = Instant.parse("2026-01-11T03:15:00Z").toEpochMilli()
            coordinator.ingest(mapOf("title" to "Night normal", "priority" to "normal"))
            assertEquals(
                2,
                db
                    .alertDao()
                    .observeFilteredNewestFirst("", false, emptyList(), null)
                    .first()
                    .size,
            )
            assertEquals(emptyList<AlertEntity>(), fakePresenter.presented)

            // End boundary (07:00) is exclusive -> should present
            now = Instant.parse("2026-01-11T07:00:00Z").toEpochMilli()
            val morning = coordinator.ingest(mapOf("title" to "Morning normal", "priority" to "normal"))
            assertEquals(listOf(morning), fakePresenter.presented)

            // Just before start (21:59) -> should present
            now = Instant.parse("2026-01-11T21:59:00Z").toEpochMilli()
            val evening = coordinator.ingest(mapOf("title" to "Evening normal", "priority" to "normal"))
            assertEquals(listOf(morning, evening), fakePresenter.presented)
        }

    @Test
    fun `keeps high priority suppressed during quiet hours even when urgent bypass is enabled`() =
        runTest {
            val quietRepo =
                InMemoryQuietHoursRepository(
                    QuietHoursConfig(
                        enabled = true,
                        startMinuteOfDay = 22 * 60,
                        endMinuteOfDay = 7 * 60,
                        allowUrgentBypass = false,
                    ),
                )
            val now = Instant.parse("2026-01-10T23:30:00Z").toEpochMilli()
            val coordinator =
                ingestionCoordinator(
                    alertDao = db.alertDao(),
                    notificationPresenter = fakePresenter,
                    quietHoursRepository = quietRepo,
                    zoneId = ZoneOffset.UTC,
                    clockEpochMs = { now },
                )

            coordinator.ingest(mapOf("title" to "Suppressed high", "priority" to "high"))
            assertEquals(
                1,
                db
                    .alertDao()
                    .observeFilteredNewestFirst("", false, emptyList(), null)
                    .first()
                    .size,
            )
            assertEquals(emptyList<AlertEntity>(), fakePresenter.presented)

            quietRepo.save(quietRepo.load().copy(allowUrgentBypass = true))
            coordinator.ingest(mapOf("title" to "High still quiet", "priority" to "high"))
            assertEquals(
                2,
                db
                    .alertDao()
                    .observeFilteredNewestFirst("", false, emptyList(), null)
                    .first()
                    .size,
            )
            assertEquals(emptyList<AlertEntity>(), fakePresenter.presented)
        }

    @Test
    fun `source mute still suppresses high priority alert even when quiet hours bypass is enabled`() =
        runTest {
            val quietRepo =
                InMemoryQuietHoursRepository(
                    QuietHoursConfig(
                        enabled = true,
                        startMinuteOfDay = 22 * 60,
                        endMinuteOfDay = 7 * 60,
                        allowUrgentBypass = true,
                    ),
                )
            db.mutedSourceDao().upsert(MutedSourceEntity(source = "gatus", mutedUntilEpochMs = null))
            val now = Instant.parse("2026-01-10T23:30:00Z").toEpochMilli()
            val coordinator =
                ingestionCoordinator(
                    alertDao = db.alertDao(),
                    notificationPresenter = fakePresenter,
                    mutedSourceDao = db.mutedSourceDao(),
                    quietHoursRepository = quietRepo,
                    zoneId = ZoneOffset.UTC,
                    clockEpochMs = { now },
                )

            coordinator.ingest(mapOf("title" to "Muted high", "priority" to "high", "source" to "gatus"))
            assertEquals(
                1,
                db
                    .alertDao()
                    .observeFilteredNewestFirst("", false, emptyList(), null)
                    .first()
                    .size,
            )
            assertEquals(emptyList<AlertEntity>(), fakePresenter.presented)
        }

    @Test
    fun `persists imageUrl immediately regardless of presenter outcome`() =
        runTest {
            val dbSnapshotBeforePresent = mutableListOf<AlertEntity>()
            val recordingPresenter =
                object : NotificationPresenter {
                    override fun ensureChannels() = Unit

                    override fun present(
                        alert: AlertEntity,
                        decision: NotificationDecision,
                    ) {
                        dbSnapshotBeforePresent.addAll(
                            kotlinx.coroutines.runBlocking {
                                db.alertDao().observeFilteredNewestFirst("", false, emptyList(), null).first()
                            },
                        )
                    }

                    override fun presentTestNotification() = Unit

                    override fun presentHeartbeatWarning(
                        serverId: String,
                        hoursSinceLast: Long,
                    ) = Unit

                    override fun cancel(alertId: Long) = Unit

                    override fun cancelAll() = Unit
                }

            val coordinator =
                ingestionCoordinator(
                    alertDao = db.alertDao(),
                    notificationPresenter = recordingPresenter,
                    clockEpochMs = { 1_700_000_000_000L },
                )

            val saved =
                coordinator.ingest(
                    mapOf(
                        "title" to "Front Door",
                        "body" to "Motion detected",
                        "image" to "  https://cam.example.com/snap.jpg  ",
                    ),
                )

            assertEquals("https://cam.example.com/snap.jpg", saved!!.imageUrl)
            assertEquals(1, dbSnapshotBeforePresent.size)
            assertEquals("https://cam.example.com/snap.jpg", dbSnapshotBeforePresent[0].imageUrl)
        }

    @Test
    fun `updates existing alert on matching dedupe key`() =
        runTest {
            var now = 1_700_000_000_000L
            val coordinator =
                ingestionCoordinator(
                    alertDao = db.alertDao(),
                    notificationPresenter = fakePresenter,
                    snoozeScheduler = fakeScheduler,
                    clockEpochMs = { now },
                )

            val initial =
                coordinator.ingest(
                    mapOf(
                        "title" to "Disk 90%",
                        "body" to "Warning on neo2",
                        "priority" to "normal",
                        "source" to "gatus",
                        "url" to "https://gatus.miron.work/1",
                        "dedupe_key" to "disk-neo2",
                    ),
                )!!
            db.alertDao().markRead(initial.id)
            db.alertDao().setSnoozedUntil(initial.id, now + 60_000L)

            now = 1_700_000_120_000L
            val updated =
                coordinator.ingest(
                    mapOf(
                        "title" to "Disk 98%",
                        "body" to "Critical on neo2",
                        "priority" to "high",
                        "source" to "gatus",
                        "url" to "https://gatus.miron.work/2",
                        "image" to "https://gatus.miron.work/graph.png",
                        "dedupe_key" to "disk-neo2",
                    ),
                )!!

            val all = db.alertDao().observeFilteredNewestFirst("", false, emptyList(), null).first()
            assertEquals(1, all.size)
            val stored = all[0]
            assertEquals(initial.id, stored.id)
            assertEquals(initial.id, updated.id)
            assertEquals("Disk 98%", stored.title)
            assertEquals("Critical on neo2", stored.body)
            assertEquals("high", stored.priority)
            assertEquals("https://gatus.miron.work/2", stored.url)
            assertEquals("https://gatus.miron.work/graph.png", stored.imageUrl)
            assertEquals(1_700_000_120_000L, stored.receivedAtEpochMs)
            assertFalse(stored.isRead)
            assertNull(stored.snoozedUntilEpochMs)
            assertEquals("disk-neo2", stored.dedupeKey)
            assertEquals(1, stored.updateCount)
            assertEquals(1_700_000_120_000L, stored.updatedAtEpochMs)

            assertEquals(listOf(initial.id), fakeScheduler.cancelled)
            assertEquals(listOf(initial, stored), fakePresenter.presented)
        }

    @Test
    fun `respects source mute when re-evaluating notification presentation on dedupe update`() =
        runTest {
            var now = 1_700_000_000_000L
            val coordinator =
                ingestionCoordinator(
                    alertDao = db.alertDao(),
                    notificationPresenter = fakePresenter,
                    mutedSourceDao = db.mutedSourceDao(),
                    clockEpochMs = { now },
                )

            val initial =
                coordinator.ingest(
                    mapOf(
                        "title" to "CPU 85%",
                        "source" to "gatus",
                        "dedupe_key" to "cpu-neo2",
                    ),
                )!!
            db.mutedSourceDao().upsert(MutedSourceEntity(source = "gatus", mutedUntilEpochMs = null))

            now += 60_000L
            coordinator.ingest(
                mapOf(
                    "title" to "CPU 99%",
                    "source" to "gatus",
                    "dedupe_key" to "cpu-neo2",
                ),
            )

            val all = db.alertDao().observeFilteredNewestFirst("", false, emptyList(), null).first()
            assertEquals(1, all.size)
            assertEquals("CPU 99%", all[0].title)
            assertEquals(1, all[0].updateCount)
            assertFalse(all[0].isRead)
            assertEquals(listOf(initial), fakePresenter.presented)
        }

    @Test
    fun `clear with matching dedupe key resolves alert and dismisses notification`() =
        runTest {
            var now = 1_700_000_000_000L
            val coordinator =
                ingestionCoordinator(
                    alertDao = db.alertDao(),
                    notificationPresenter = fakePresenter,
                    snoozeScheduler = fakeScheduler,
                    clockEpochMs = { now },
                )

            val initial =
                coordinator.ingest(
                    mapOf(
                        "title" to "Disk 95%",
                        "body" to "Warning",
                        "source" to "gatus",
                        "dedupe_key" to "disk-neo2",
                    ),
                )!!
            db.alertDao().setSnoozedUntil(initial.id, now + 300_000L)

            now = 1_700_000_180_000L
            val cleared =
                coordinator.ingest(
                    mapOf(
                        "dedupe_key" to "disk-neo2",
                        "clear" to "true",
                    ),
                )

            assertNotNull(cleared)
            val all = db.alertDao().observeFilteredNewestFirst("", false, emptyList(), null).first()
            assertEquals(1, all.size)
            val stored = all[0]
            assertEquals(initial.id, stored.id)
            assertTrue(stored.isRead)
            assertTrue(stored.isResolved)
            assertNull(stored.snoozedUntilEpochMs)
            assertEquals(1_700_000_180_000L, stored.updatedAtEpochMs)
            assertEquals(0, stored.updateCount)

            assertEquals(listOf(initial.id), fakePresenter.cancelled)
            assertEquals(listOf(initial.id), fakeScheduler.cancelled)
            assertEquals(listOf(initial), fakePresenter.presented)
        }

    @Test
    fun `clear=true with no matching dedupe_key is ignored without creating stray alert`() =
        runTest {
            val coordinator =
                ingestionCoordinator(
                    alertDao = db.alertDao(),
                    notificationPresenter = fakePresenter,
                    clockEpochMs = { 1_700_000_000_000L },
                )

            val result =
                coordinator.ingest(
                    mapOf(
                        "title" to "Resolved",
                        "dedupe_key" to "missing-key",
                        "clear" to "true",
                    ),
                )

            assertNull(result)
            assertEquals(
                0,
                db
                    .alertDao()
                    .observeFilteredNewestFirst("", false, emptyList(), null)
                    .first()
                    .size,
            )
            assertEquals(emptyList<AlertEntity>(), fakePresenter.presented)
            assertEquals(emptyList<Long>(), fakePresenter.cancelled)
            assertEquals(emptyList<Long>(), fakeScheduler.cancelled)
        }

    @Test
    fun `deduped update with clear=false marked read by user does not become resolved`() =
        runTest {
            var now = 1_700_000_000_000L
            val coordinator =
                ingestionCoordinator(
                    alertDao = db.alertDao(),
                    notificationPresenter = fakePresenter,
                    clockEpochMs = { now },
                )

            val initial =
                coordinator.ingest(
                    mapOf(
                        "title" to "CPU 85%",
                        "source" to "gatus",
                        "dedupe_key" to "cpu-neo2",
                    ),
                )!!
            now += 60_000L
            coordinator.ingest(
                mapOf(
                    "title" to "CPU 92%",
                    "source" to "gatus",
                    "dedupe_key" to "cpu-neo2",
                ),
            )

            db.alertDao().markRead(initial.id)
            val afterRead = db.alertDao().getById(initial.id)!!
            assertTrue(afterRead.isRead)
            assertFalse(afterRead.isResolved)
            assertEquals(1, afterRead.updateCount)
        }

    @Test
    fun `subsequent non-clear dedupe_key update re-opens a previously cleared alert`() =
        runTest {
            var now = 1_700_000_000_000L
            val coordinator =
                ingestionCoordinator(
                    alertDao = db.alertDao(),
                    notificationPresenter = fakePresenter,
                    clockEpochMs = { now },
                )

            val initial =
                coordinator.ingest(
                    mapOf(
                        "title" to "Disk 95%",
                        "source" to "gatus",
                        "dedupe_key" to "disk-neo2",
                    ),
                )!!

            now += 60_000L
            val cleared =
                coordinator.ingest(
                    mapOf(
                        "dedupe_key" to "disk-neo2",
                        "clear" to "true",
                    ),
                )!!
            assertTrue(cleared.isResolved)
            assertTrue(cleared.isRead)

            now += 60_000L
            val reopened =
                coordinator.ingest(
                    mapOf(
                        "title" to "Disk 98%",
                        "source" to "gatus",
                        "dedupe_key" to "disk-neo2",
                    ),
                )!!
            assertEquals(initial.id, reopened.id)
            assertFalse(reopened.isResolved)
            assertFalse(reopened.isRead)
            assertEquals(1, reopened.updateCount)
        }

    @Test
    fun `stores label from payload and defaults it to empty when absent or blank`() =
        runTest {
            val coordinator =
                ingestionCoordinator(
                    alertDao = db.alertDao(),
                    notificationPresenter = fakePresenter,
                    clockEpochMs = { 1_700_000_000_000L },
                )

            val labeled =
                coordinator.ingest(
                    mapOf(
                        "title" to "Labeled",
                        "label" to "  neo2  ",
                    ),
                )!!
            val absent = coordinator.ingest(mapOf("title" to "Absent"))!!
            val blank = coordinator.ingest(mapOf("title" to "Blank", "label" to "   "))!!

            assertEquals("neo2", labeled.label)
            assertEquals("", absent.label)
            assertEquals("", blank.label)
        }

    @Test
    fun `dedupe_key update refreshes the stored label`() =
        runTest {
            var now = 1_700_000_000_000L
            val coordinator =
                ingestionCoordinator(
                    alertDao = db.alertDao(),
                    notificationPresenter = fakePresenter,
                    clockEpochMs = { now },
                )

            val initial =
                coordinator.ingest(
                    mapOf(
                        "title" to "Disk 90%",
                        "label" to "neo2-old",
                        "dedupe_key" to "disk-neo2",
                    ),
                )!!
            assertEquals("neo2-old", initial.label)

            now += 60_000L
            coordinator.ingest(
                mapOf(
                    "title" to "Disk 98%",
                    "label" to "neo2-new",
                    "dedupe_key" to "disk-neo2",
                ),
            )

            val stored = db.alertDao().getById(initial.id)!!
            assertEquals("neo2-new", stored.label)
            assertEquals(1, stored.updateCount)
        }

    @Test
    fun `stores topic from FCM sender and updates it on dedupe, clear leaves it`() =
        runTest {
            var now = 1_700_000_000_000L
            val coordinator = ingestionCoordinator(db.alertDao(), fakePresenter, clockEpochMs = { now })

            val initial =
                coordinator.ingest(
                    mapOf("title" to "First", "dedupe_key" to "topic-key"),
                    from = "/topics/alerts",
                )!!
            assertEquals("alerts", initial.topic)

            now += 1_000L
            val updated =
                coordinator.ingest(
                    mapOf("title" to "Second", "dedupe_key" to "topic-key"),
                    from = "/topics/test",
                )!!
            assertEquals("test", updated.topic)

            now += 1_000L
            val cleared =
                coordinator.ingest(
                    mapOf("dedupe_key" to "topic-key", "clear" to "true"),
                    from = "/topics/other",
                )!!
            assertEquals("test", cleared.topic)
            assertTrue(cleared.isResolved)
        }

    @Test
    fun `ignores non-topic FCM sender`() =
        runTest {
            val coordinator = ingestionCoordinator(db.alertDao(), fakePresenter, clockEpochMs = { 1_700_000_000_000L })

            val saved = coordinator.ingest(mapOf("title" to "Direct"), from = "1234567890")!!

            assertEquals("", saved.topic)
        }

    @Test
    fun `parses urgent priority`() =
        runTest {
            val coordinator =
                ingestionCoordinator(
                    alertDao = db.alertDao(),
                    notificationPresenter = fakePresenter,
                    clockEpochMs = { 999L },
                )

            val saved = coordinator.ingest(mapOf("title" to "Critical", "priority" to "urgent"))

            assertEquals("urgent", saved!!.priority)
            assertEquals("urgent", saved.alertPriority.wireValue)
            assertEquals(listOf(saved), fakePresenter.presented)
        }

    @Test
    fun `allows urgent priority to bypass quiet hours only when bypass is enabled`() =
        runTest {
            val quietRepo =
                InMemoryQuietHoursRepository(
                    QuietHoursConfig(
                        enabled = true,
                        startMinuteOfDay = 22 * 60,
                        endMinuteOfDay = 7 * 60,
                        allowUrgentBypass = false,
                    ),
                )
            val now = Instant.parse("2026-01-10T23:30:00Z").toEpochMilli()
            val coordinator =
                ingestionCoordinator(
                    alertDao = db.alertDao(),
                    notificationPresenter = fakePresenter,
                    quietHoursRepository = quietRepo,
                    zoneId = ZoneOffset.UTC,
                    clockEpochMs = { now },
                )

            coordinator.ingest(mapOf("title" to "Suppressed urgent", "priority" to "urgent"))
            assertEquals(
                1,
                db
                    .alertDao()
                    .observeFilteredNewestFirst("", false, emptyList(), null)
                    .first()
                    .size,
            )
            assertEquals(emptyList<AlertEntity>(), fakePresenter.presented)

            quietRepo.save(quietRepo.load().copy(allowUrgentBypass = true))
            val bypassed = coordinator.ingest(mapOf("title" to "Bypassed urgent", "priority" to "urgent"))
            assertEquals(
                2,
                db
                    .alertDao()
                    .observeFilteredNewestFirst("", false, emptyList(), null)
                    .first()
                    .size,
            )
            assertEquals(listOf(bypassed), fakePresenter.presented)
        }

    @Test
    fun `stores sent instant from FCM metadata and ignores non-positive values`() =
        runTest {
            val clock = 1_700_000_100_000L
            val coordinator =
                ingestionCoordinator(
                    alertDao = db.alertDao(),
                    notificationPresenter = fakePresenter,
                    clockEpochMs = { clock },
                )

            val withSent =
                coordinator.ingest(
                    data = mapOf("title" to "From FCM"),
                    from = "/topics/alerts",
                    fcmSentAtEpochMs = 1_700_000_000_000L,
                )!!
            val withZero =
                coordinator.ingest(
                    data = mapOf("title" to "Zero sent"),
                    fcmSentAtEpochMs = 0L,
                )!!
            val withNegative =
                coordinator.ingest(
                    data = mapOf("title" to "Negative sent"),
                    fcmSentAtEpochMs = -42L,
                )!!
            val withAbsent =
                coordinator.ingest(
                    data = mapOf("title" to "Absent sent"),
                )!!

            assertEquals(1_700_000_000_000L, withSent.sentAtEpochMs)
            assertEquals(clock, withSent.receivedAtEpochMs)
            assertNull(withZero.sentAtEpochMs)
            assertNull(withNegative.sentAtEpochMs)
            assertNull(withAbsent.sentAtEpochMs)
        }

    @Test
    fun `timestamp payload overrides FCM metadata in epoch seconds epoch millis and ISO-8601`() =
        runTest {
            val clock = 1_770_000_000_000L
            val fcmSent = 1_769_000_000_000L
            val coordinator =
                ingestionCoordinator(
                    alertDao = db.alertDao(),
                    notificationPresenter = fakePresenter,
                    clockEpochMs = { clock },
                )

            val fromSeconds =
                coordinator.ingest(
                    data = mapOf("title" to "Seconds", "timestamp" to "1767225600"),
                    fcmSentAtEpochMs = fcmSent,
                )!!
            val fromMillis =
                coordinator.ingest(
                    data = mapOf("title" to "Millis", "timestamp" to "1767225600123"),
                    fcmSentAtEpochMs = fcmSent,
                )!!
            val fromIso =
                coordinator.ingest(
                    data = mapOf("title" to "ISO", "timestamp" to "2026-01-01T00:00:00Z"),
                    fcmSentAtEpochMs = fcmSent,
                )!!

            assertEquals(1_767_225_600_000L, fromSeconds.sentAtEpochMs)
            assertEquals(1_767_225_600_123L, fromMillis.sentAtEpochMs)
            assertEquals(1_767_225_600_000L, fromIso.sentAtEpochMs)
            assertEquals(clock, fromSeconds.receivedAtEpochMs)
            assertEquals(clock, fromMillis.receivedAtEpochMs)
            assertEquals(clock, fromIso.receivedAtEpochMs)
        }

    @Test
    fun `malformed timestamp falls back to FCM metadata rather than device clock`() =
        runTest {
            val clock = 1_770_000_000_000L
            val fcmSent = 1_769_000_000_000L
            val coordinator =
                ingestionCoordinator(
                    alertDao = db.alertDao(),
                    notificationPresenter = fakePresenter,
                    clockEpochMs = { clock },
                )

            val withMetadata =
                coordinator.ingest(
                    data = mapOf("title" to "Bad ts with fcm", "timestamp" to "not-a-timestamp"),
                    fcmSentAtEpochMs = fcmSent,
                )!!
            val withoutMetadata =
                coordinator.ingest(
                    data = mapOf("title" to "Bad ts no fcm", "timestamp" to "not-a-timestamp"),
                    fcmSentAtEpochMs = null,
                )!!

            assertEquals(fcmSent, withMetadata.sentAtEpochMs)
            assertEquals(clock, withMetadata.receivedAtEpochMs)
            assertNull(withoutMetadata.sentAtEpochMs)
            assertEquals(clock, withoutMetadata.receivedAtEpochMs)

            val zeroTs =
                coordinator.ingest(
                    data = mapOf("title" to "Zero ts", "timestamp" to "0"),
                    fcmSentAtEpochMs = fcmSent,
                )!!
            val negativeTs =
                coordinator.ingest(
                    data = mapOf("title" to "Negative ts", "timestamp" to "-5"),
                    fcmSentAtEpochMs = null,
                )!!
            assertEquals(fcmSent, zeroTs.sentAtEpochMs)
            assertNull(negativeTs.sentAtEpochMs)
        }

    @Test
    fun `receivedAtEpochMs is always device clock regardless of payload fields`() =
        runTest {
            val clock = 1_770_000_000_000L
            val coordinator =
                ingestionCoordinator(
                    alertDao = db.alertDao(),
                    notificationPresenter = fakePresenter,
                    clockEpochMs = { clock },
                )

            val saved =
                coordinator.ingest(
                    data =
                        mapOf(
                            "title" to "Spoofed fields",
                            "timestamp" to "1700000000",
                            "received_at" to "1600000000000",
                            "receivedAtEpochMs" to "1600000000000",
                            "sent_at" to "1500000000000",
                        ),
                    fcmSentAtEpochMs = 1_700_000_005_000L,
                )!!

            assertEquals(clock, saved.receivedAtEpochMs)
            assertEquals(1_700_000_000_000L, saved.sentAtEpochMs)
        }

    @Test
    fun `suppressed dedupe updates cancel stale notification`() =
        runTest {
            val cancelled = mutableListOf<Long>()
            val presenter =
                object : NotificationPresenter {
                    override fun ensureChannels() = Unit

                    override fun present(
                        alert: AlertEntity,
                        decision: NotificationDecision,
                    ) = Unit

                    override fun presentTestNotification() = Unit

                    override fun presentHeartbeatWarning(
                        serverId: String,
                        hoursSinceLast: Long,
                    ) = Unit

                    override fun cancel(alertId: Long) {
                        cancelled.add(alertId)
                    }

                    override fun cancelAll() = Unit
                }
            val policy = fakeNotificationPolicy(mutedSourceDao = db.mutedSourceDao())
            val transitions =
                AlertTransitionsCoordinator(
                    alertDao = db.alertDao(),
                    notificationPresenter = presenter,
                    snoozeScheduler = NoOpSnoozeScheduler,
                    notificationPolicy = policy,
                )
            val coordinator =
                AlertIngestionCoordinator(
                    alertDao = db.alertDao(),
                    alertTransitions = transitions,
                    notificationPresenter = presenter,
                    notificationPolicy = policy,
                    autoPruner =
                        work.miron.ting.data.AutoPruner(
                            preferencesRepository = InMemoryRetentionPreferencesRepository(),
                            alertTransitions = transitions,
                        ),
                    heartbeatStore = InMemoryHeartbeatStore(),
                )

            val first =
                coordinator.ingest(
                    mapOf("title" to "API Down", "priority" to "high", "source" to "gatus", "dedupe_key" to "k1"),
                )!!
            assertTrue(cancelled.isEmpty())

            // Downgrade to info suppresses posting and cancels stale notification.
            coordinator.ingest(
                mapOf("title" to "API Info", "priority" to "info", "source" to "gatus", "dedupe_key" to "k1"),
            )
            assertEquals(listOf(first.id), cancelled)

            // Muted source suppresses posting and cancels stale notification.
            db.mutedSourceDao().upsert(MutedSourceEntity(source = "gatus", mutedUntilEpochMs = null))
            coordinator.ingest(
                mapOf("title" to "API Down Again", "priority" to "high", "source" to "gatus", "dedupe_key" to "k1"),
            )
            assertEquals(listOf(first.id, first.id), cancelled)

            // Non-deduped suppressed insert does not trigger cancel.
            val beforeCount = cancelled.size
            coordinator.ingest(
                mapOf("title" to "New Info", "priority" to "info", "source" to "other"),
            )
            assertEquals(beforeCount, cancelled.size)
        }
}
