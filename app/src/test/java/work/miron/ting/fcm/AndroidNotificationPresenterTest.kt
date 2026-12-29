package work.miron.ting.fcm

import android.app.Application
import android.app.Notification
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.app.NotificationCompat
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import work.miron.ting.MainActivity
import work.miron.ting.data.AlertEntity

@RunWith(RobolectricTestRunner::class)
class AndroidNotificationPresenterTest {
    @Test
    fun `posts public notification when lock screen redaction is disabled`() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        Shadows.shadowOf(app).grantPermissions(android.Manifest.permission.POST_NOTIFICATIONS)
        val manager = app.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val shadowManager = Shadows.shadowOf(manager)

        val presenter = AndroidNotificationPresenter(app, redactLockScreenProvider = { false })
        presenter.present(
            AlertEntity(
                id = 42L,
                title = "Secret Host Down",
                body = "10.0.10.5 unreachable",
                priority = "high",
                source = "gatus",
                url = "",
                receivedAtEpochMs = 1_000L,
            ),
        )

        val posted = shadowManager.getNotification(42)
        assertNotNull(posted)
        assertEquals(Notification.VISIBILITY_PUBLIC, posted.visibility)
        assertNull(posted.publicVersion)
    }

    @Test
    fun `posts VISIBILITY_PRIVATE with generic public fallback when lock screen redaction is enabled`() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        Shadows.shadowOf(app).grantPermissions(android.Manifest.permission.POST_NOTIFICATIONS)
        val manager = app.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val shadowManager = Shadows.shadowOf(manager)

        val presenter = AndroidNotificationPresenter(app, redactLockScreenProvider = { true })
        presenter.present(
            AlertEntity(
                id = 43L,
                title = "Secret Host Down",
                body = "10.0.10.5 unreachable",
                priority = "high",
                source = "gatus",
                url = "",
                receivedAtEpochMs = 1_000L,
            ),
        )

        val posted = shadowManager.getNotification(43)
        assertNotNull(posted)
        assertEquals(Notification.VISIBILITY_PRIVATE, posted.visibility)
        val publicVersion = posted.publicVersion
        assertNotNull(publicVersion)
        assertEquals("ting", publicVersion!!.extras.getString(Notification.EXTRA_TITLE))
        assertEquals("New alert received", publicVersion.extras.getString(Notification.EXTRA_TEXT))
    }

    @Test
    fun `presentTestNotification posts local notification without server call`() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        Shadows.shadowOf(app).grantPermissions(android.Manifest.permission.POST_NOTIFICATIONS)
        val manager = app.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val shadowManager = Shadows.shadowOf(manager)

        val presenter = AndroidNotificationPresenter(app, redactLockScreenProvider = { true })
        presenter.presentTestNotification()

        val all = shadowManager.allNotifications
        assertTrue(all.isNotEmpty())
        val posted = all.last()
        assertEquals(Notification.VISIBILITY_PRIVATE, posted.visibility)
        assertNotNull(posted.publicVersion)
    }

    @Test
    fun `attaches Mark Read and Snooze actions and omits Open URL when url is blank`() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        Shadows.shadowOf(app).grantPermissions(android.Manifest.permission.POST_NOTIFICATIONS)
        val manager = app.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val shadowManager = Shadows.shadowOf(manager)

        val presenter = AndroidNotificationPresenter(app)
        presenter.present(
            AlertEntity(
                id = 51L,
                title = "Disk Full",
                body = "/var/log at 98%",
                priority = "normal",
                source = "cron",
                url = "",
                receivedAtEpochMs = 1_000L,
            ),
        )

        val posted = shadowManager.getNotification(51)
        assertNotNull(posted)
        val actions = posted.actions ?: emptyArray()
        assertEquals(listOf("Mark read", "Snooze 1h"), actions.map { it.title.toString() })

        val markReadIntent = Shadows.shadowOf(actions[0].actionIntent).savedIntent
        assertEquals(NotificationActionReceiver.ACTION_MARK_READ, markReadIntent.action)
        assertEquals(51L, markReadIntent.getLongExtra(NotificationActionReceiver.EXTRA_ALERT_ID, -1L))

        val snoozeIntent = Shadows.shadowOf(actions[1].actionIntent).savedIntent
        assertEquals(NotificationActionReceiver.ACTION_SNOOZE, snoozeIntent.action)
        assertEquals(51L, snoozeIntent.getLongExtra(NotificationActionReceiver.EXTRA_ALERT_ID, -1L))
    }

    @Test
    fun `attaches Open URL action when url is present`() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        Shadows.shadowOf(app).grantPermissions(android.Manifest.permission.POST_NOTIFICATIONS)
        val manager = app.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val shadowManager = Shadows.shadowOf(manager)

        val presenter = AndroidNotificationPresenter(app)
        presenter.present(
            AlertEntity(
                id = 52L,
                title = "Build Failed",
                body = "CI pipeline failed",
                priority = "high",
                source = "gatus",
                url = "https://ci.homelab.local/job/42",
                receivedAtEpochMs = 1_000L,
            ),
        )

        val posted = shadowManager.getNotification(52)
        assertNotNull(posted)
        val actions = posted.actions ?: emptyArray()
        assertEquals(listOf("Mark read", "Snooze 1h", "Open URL"), actions.map { it.title.toString() })

        val openUrlIntent = Shadows.shadowOf(actions[2].actionIntent).savedIntent
        assertEquals(Intent.ACTION_VIEW, openUrlIntent.action)
        assertEquals(Uri.parse("https://ci.homelab.local/job/42"), openUrlIntent.data)
    }

    @Test
    fun `groups notifications by source with summary notification and defaults empty source to Alerts`() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        Shadows.shadowOf(app).grantPermissions(android.Manifest.permission.POST_NOTIFICATIONS)
        val manager = app.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val shadowManager = Shadows.shadowOf(manager)

        val presenter = AndroidNotificationPresenter(app)
        presenter.present(
            AlertEntity(
                id = 60L,
                title = "Service Down",
                body = "caddy down",
                priority = "high",
                source = "gatus",
                url = "",
                receivedAtEpochMs = 1_000L,
            ),
        )
        presenter.present(
            AlertEntity(
                id = 61L,
                title = "Unscoped Alert",
                body = "no source",
                priority = "normal",
                source = "",
                url = "",
                receivedAtEpochMs = 2_000L,
            ),
        )

        val gatusChild = shadowManager.getNotification(60)
        assertNotNull(gatusChild)
        assertEquals(AndroidNotificationPresenter.groupKeyFor("gatus"), gatusChild.group)
        assertEquals(0, gatusChild.flags and Notification.FLAG_GROUP_SUMMARY)

        val gatusSummary =
            shadowManager.getNotification(
                AndroidNotificationPresenter.summaryIdFor(AndroidNotificationPresenter.groupKeyFor("gatus")),
            )
        assertNotNull(gatusSummary)
        assertEquals(AndroidNotificationPresenter.groupKeyFor("gatus"), gatusSummary.group)
        assertTrue((gatusSummary.flags and Notification.FLAG_GROUP_SUMMARY) != 0)
        assertEquals("gatus", gatusSummary.extras.getString(Notification.EXTRA_TITLE))

        val alertsChild = shadowManager.getNotification(61)
        assertNotNull(alertsChild)
        assertEquals(AndroidNotificationPresenter.groupKeyFor(""), alertsChild.group)

        val alertsSummary =
            shadowManager.getNotification(
                AndroidNotificationPresenter.summaryIdFor(AndroidNotificationPresenter.groupKeyFor("")),
            )
        assertNotNull(alertsSummary)
        assertEquals(AndroidNotificationPresenter.groupKeyFor(""), alertsSummary.group)
        assertTrue((alertsSummary.flags and Notification.FLAG_GROUP_SUMMARY) != 0)
        assertEquals("Alerts", alertsSummary.extras.getString(Notification.EXTRA_TITLE))
    }

    @Test
    fun `renders FLAG_INSISTENT only when the decided notification is insistent`() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        Shadows.shadowOf(app).grantPermissions(android.Manifest.permission.POST_NOTIFICATIONS)
        val manager = app.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val shadowManager = Shadows.shadowOf(manager)

        val presenter = AndroidNotificationPresenter(app)
        val urgentAlert =
            AlertEntity(
                id = 73L,
                title = "Urgent",
                body = "Sumps running",
                priority = "urgent",
                source = "nut",
                url = "",
                receivedAtEpochMs = 4_000L,
            )
        presenter.present(
            urgentAlert,
            NotificationPolicy.decisionForPost(urgentAlert, insistent = true),
        )
        val insistentPosted = shadowManager.getNotification(73)
        assertNotNull(insistentPosted)
        assertTrue((insistentPosted.flags and Notification.FLAG_INSISTENT) != 0)

        val quietUrgentAlert =
            AlertEntity(
                id = 74L,
                title = "Urgent Quiet",
                body = "Sumps running",
                priority = "urgent",
                source = "nut",
                url = "",
                receivedAtEpochMs = 5_000L,
            )
        presenter.present(
            quietUrgentAlert,
            NotificationPolicy.decisionForPost(quietUrgentAlert, insistent = false),
        )
        val quietPosted = shadowManager.getNotification(74)
        assertNotNull(quietPosted)
        assertFalse((quietPosted.flags and Notification.FLAG_INSISTENT) != 0)
    }

    @Test
    fun `content intent and shade actions do not collide across alert IDs`() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        Shadows.shadowOf(app).grantPermissions(android.Manifest.permission.POST_NOTIFICATIONS)
        val manager = app.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val shadowManager = Shadows.shadowOf(manager)

        val presenter = AndroidNotificationPresenter(app)
        presenter.present(
            AlertEntity(
                id = 1L,
                title = "Alert 1",
                body = "Body 1",
                priority = "normal",
                source = "gatus",
                url = "",
                receivedAtEpochMs = 1_000L,
            ),
        )
        presenter.present(
            AlertEntity(
                id = 5L,
                title = "Alert 5",
                body = "Body 5",
                priority = "normal",
                source = "gatus",
                url = "",
                receivedAtEpochMs = 2_000L,
            ),
        )

        val alert1 = shadowManager.getNotification(1)
        val alert5 = shadowManager.getNotification(5)
        assertNotNull(alert1)
        assertNotNull(alert5)

        val markReadShadow = Shadows.shadowOf(alert1.actions.first { it.title == "Mark read" }.actionIntent)
        assertTrue(markReadShadow.isBroadcastIntent)
        assertEquals(NotificationActionReceiver.ACTION_MARK_READ, markReadShadow.savedIntent.action)
        assertEquals(1L, markReadShadow.savedIntent.getLongExtra(NotificationActionReceiver.EXTRA_ALERT_ID, -1L))

        val alert5ContentShadow = Shadows.shadowOf(alert5.contentIntent)
        assertTrue(alert5ContentShadow.isActivityIntent)
    }

    @Test
    fun `open url shade action is omitted for non-http schemes`() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        Shadows.shadowOf(app).grantPermissions(android.Manifest.permission.POST_NOTIFICATIONS)
        val manager = app.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val shadowManager = Shadows.shadowOf(manager)

        val presenter = AndroidNotificationPresenter(app)
        presenter.present(
            AlertEntity(
                id = 80L,
                title = "Unsafe URL",
                body = "Body",
                priority = "normal",
                source = "gatus",
                url = "javascript:alert(1)",
                receivedAtEpochMs = 1_000L,
            ),
        )
        presenter.present(
            AlertEntity(
                id = 81L,
                title = "Local File URL",
                body = "Body",
                priority = "normal",
                source = "gatus",
                url = "file:///etc/passwd",
                receivedAtEpochMs = 2_000L,
            ),
        )

        val notif80 = shadowManager.getNotification(80)
        val notif81 = shadowManager.getNotification(81)
        assertNotNull(notif80)
        assertNotNull(notif81)
        assertFalse(notif80.actions.any { it.title == "Open URL" })
        assertFalse(notif81.actions.any { it.title == "Open URL" })
    }

    @Test
    fun `registers dedicated urgent channel and posts urgent alerts to it`() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        Shadows.shadowOf(app).grantPermissions(android.Manifest.permission.POST_NOTIFICATIONS)
        val manager = app.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val shadowManager = Shadows.shadowOf(manager)

        var policyAccessQueried = false
        val presenter =
            AndroidNotificationPresenter(
                app,
                notificationPolicyAccessProvider = {
                    policyAccessQueried = true
                    true
                },
            )
        presenter.ensureChannels()
        assertTrue(policyAccessQueried)

        val urgentChannel = manager.getNotificationChannel("ting_alerts_urgent")
        assertNotNull(urgentChannel)
        assertEquals(NotificationManager.IMPORTANCE_HIGH, urgentChannel.importance)
        assertTrue(urgentChannel.shouldVibrate())
        assertNotNull(urgentChannel.vibrationPattern)
        assertTrue(urgentChannel.description?.contains("urgent", ignoreCase = true) == true)

        presenter.present(
            AlertEntity(
                id = 90L,
                title = "Critical",
                body = "Pipe burst",
                priority = "urgent",
                source = "home",
                url = "",
                receivedAtEpochMs = 1_000L,
            ),
        )
        presenter.present(
            AlertEntity(
                id = 91L,
                title = "High",
                body = "Disk full",
                priority = "high",
                source = "gatus",
                url = "",
                receivedAtEpochMs = 2_000L,
            ),
        )

        val urgentPosted = shadowManager.getNotification(90)
        assertNotNull(urgentPosted)
        assertEquals("ting_alerts_urgent", urgentPosted.channelId)
        val highPosted = shadowManager.getNotification(91)
        assertNotNull(highPosted)
        assertEquals(NotificationChannels.CHANNEL_HIGH, highPosted.channelId)
    }

    @Test
    fun `urgent channel enables DND bypass when policy access is granted`() {
        val channel = AndroidNotificationPresenter.urgentChannel(notificationPolicyAccessGranted = true)

        assertTrue(channel.canBypassDnd())
    }

    @Test
    fun `urgent channel omits DND bypass without notification policy access`() {
        val channel = AndroidNotificationPresenter.urgentChannel(notificationPolicyAccessGranted = false)

        assertFalse(channel.canBypassDnd())
    }

    @Test
    fun `urgent no-DND channel omits DND bypass`() {
        val channel =
            AndroidNotificationPresenter.urgentChannel(
                notificationPolicyAccessGranted = false,
                channelId = NotificationChannels.CHANNEL_URGENT_NO_DND,
            )

        assertEquals(NotificationChannels.CHANNEL_URGENT_NO_DND, channel.id)
        assertFalse(channel.canBypassDnd())
    }

    @Test
    fun `ensureChannels registers both urgent DND and no-DND channels`() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val manager = app.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        Shadows.shadowOf(manager).setNotificationPolicyAccessGranted(true)

        val presenter =
            AndroidNotificationPresenter(
                app,
                notificationPolicyAccessProvider = { true },
                urgentDndBypassProvider = { false },
            )
        presenter.ensureChannels()

        val urgentChannel = manager.getNotificationChannel("ting_alerts_urgent")
        val urgentNoDndChannel = manager.getNotificationChannel(NotificationChannels.CHANNEL_URGENT_NO_DND)
        assertNotNull(urgentChannel)
        assertNotNull(urgentNoDndChannel)
        assertTrue(urgentChannel.canBypassDnd())
        assertFalse(urgentNoDndChannel.canBypassDnd())
    }

    @Test
    fun `present routes urgent alerts to matching DND channel when urgentDndBypassProvider flips`() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        Shadows.shadowOf(app).grantPermissions(android.Manifest.permission.POST_NOTIFICATIONS)
        val shadowManager = Shadows.shadowOf(app.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager)
        var bypassEnabled = true
        val presenter =
            AndroidNotificationPresenter(
                app,
                notificationPolicyAccessProvider = { true },
                urgentDndBypassProvider = { bypassEnabled },
            )
        val urgentAlert =
            AlertEntity(
                id = 92L,
                title = "Urgent",
                body = "Flip test",
                priority = "urgent",
                source = "gatus",
                url = "",
                receivedAtEpochMs = 1_000L,
            )

        presenter.present(urgentAlert)
        assertEquals(NotificationChannels.CHANNEL_URGENT, shadowManager.getNotification(92).channelId)

        bypassEnabled = false
        presenter.present(urgentAlert.copy(id = 93L))
        assertEquals(NotificationChannels.CHANNEL_URGENT_NO_DND, shadowManager.getNotification(93).channelId)

        bypassEnabled = true
        presenter.present(urgentAlert.copy(id = 94L))
        assertEquals(NotificationChannels.CHANNEL_URGENT, shadowManager.getNotification(94).channelId)
    }

    @Test
    fun `notification actions appear only for positive alert ids`() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        Shadows.shadowOf(app).grantPermissions(android.Manifest.permission.POST_NOTIFICATIONS)
        val presenter = AndroidNotificationPresenter(context = app)
        val nm = app.getSystemService(NotificationManager::class.java)
        val shadowNm = Shadows.shadowOf(nm)

        presenter.present(
            alert =
                AlertEntity(
                    id = 42L,
                    title = "Real alert",
                    body = "Disk full",
                    priority = "high",
                    source = "gatus",
                    url = "",
                    receivedAtEpochMs = 1_000L,
                ),
            decision =
                NotificationDecision(
                    postsToShade = true,
                    channelId = NotificationChannels.CHANNEL_HIGH,
                    compatPriority = NotificationCompat.PRIORITY_HIGH,
                ),
        )
        val realNotif: Notification = shadowNm.getNotification(42)
        assertEquals(listOf("Mark read", "Snooze 1h"), realNotif.actions?.map { it.title?.toString() })

        presenter.presentTestNotification()
        val testNotif: Notification =
            shadowNm.getNotification(AndroidNotificationPresenter.TEST_NOTIFICATION_ID.toInt())
        assertTrue(testNotif.actions.isNullOrEmpty())

        val hbId = AndroidNotificationPresenter.heartbeatWarningIdFor("neo2")
        presenter.presentHeartbeatWarning("neo2", 48L)
        val hbNotif: Notification = shadowNm.getNotification(hbId.toInt())
        assertTrue(hbNotif.actions.isNullOrEmpty())
    }

    @Test
    fun `schema mismatch notification uses dedicated id channel and opens settings without alert id`() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        Shadows.shadowOf(app).grantPermissions(android.Manifest.permission.POST_NOTIFICATIONS)
        val manager = app.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val shadowManager = Shadows.shadowOf(manager)

        val presenter = AndroidNotificationPresenter(app)
        presenter.presentSchemaMismatch("neo2", SchemaMismatch.UPDATE_APP, "2")

        val schemaId = AndroidNotificationPresenter.schemaMismatchIdFor("neo2")
        val posted = shadowManager.getNotification(schemaId.toInt())
        assertNotNull(posted)
        assertEquals(AndroidNotificationPresenter.CHANNEL_SYSTEM_HEALTH, posted.channelId)
        assertTrue(posted.actions.isNullOrEmpty())
        assertNull(shadowManager.getNotification(AndroidNotificationPresenter.heartbeatWarningIdFor("neo2").toInt()))

        val intent = Shadows.shadowOf(posted.contentIntent).savedIntent
        assertTrue(intent.getBooleanExtra(MainActivity.EXTRA_OPEN_SETTINGS, false))
        assertFalse(intent.hasExtra(MainActivity.EXTRA_ALERT_ID))
    }

    @Test
    fun `schema mismatch wording tells user whether to update app or server`() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        Shadows.shadowOf(app).grantPermissions(android.Manifest.permission.POST_NOTIFICATIONS)
        val manager = app.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val shadowManager = Shadows.shadowOf(manager)

        val presenter = AndroidNotificationPresenter(app)
        presenter.presentSchemaMismatch("neo2", SchemaMismatch.UPDATE_APP, "2")
        val updateAppId = AndroidNotificationPresenter.schemaMismatchIdFor("neo2").toInt()
        val updateApp = shadowManager.getNotification(updateAppId)
        assertNotNull(updateApp)
        val appTitle = updateApp.extras.getString(Notification.EXTRA_TITLE)
        val appBody = updateApp.extras.getString(Notification.EXTRA_TEXT)
        val appText = "$appTitle $appBody"
        assertTrue(appText.contains("neo2"))
        assertTrue(appText.contains("ting-app"))
        assertFalse(appText.contains("Update ting-server"))

        presenter.presentSchemaMismatch("nas", SchemaMismatch.UPDATE_SERVER, "missing")
        val updateServerId = AndroidNotificationPresenter.schemaMismatchIdFor("nas").toInt()
        val updateServer = shadowManager.getNotification(updateServerId)
        assertNotNull(updateServer)
        val serverText =
            "${updateServer.extras.getString(Notification.EXTRA_TITLE)} " +
                updateServer.extras.getString(Notification.EXTRA_TEXT)
        assertTrue(serverText.contains("nas"))
        assertTrue(serverText.contains("ting-server"))
        assertFalse(serverText.contains("Update ting-app"))
    }

    @Test
    fun `schema mismatch id range is disjoint from heartbeat warnings summaries and test id`() {
        val heartbeatMin = -20_000_000L - 0x00FFFFFFL
        val summaryMin = -1_000_000L - 0x00FFFFFFL
        val serverIds = listOf("neo2", "nas", "ting-server", "", "a-very-long-server-id-12345")

        serverIds.forEach { serverId ->
            val schemaId = AndroidNotificationPresenter.schemaMismatchIdFor(serverId)
            assertTrue(schemaId < 0L)
            assertTrue("Expected $schemaId below heartbeat range $heartbeatMin", schemaId < heartbeatMin)
            val heartbeatId = AndroidNotificationPresenter.heartbeatWarningIdFor(serverId)
            assertTrue(heartbeatId < summaryMin)
            assertTrue(heartbeatId >= heartbeatMin)
            assertTrue(schemaId < heartbeatMin)
            assertTrue(schemaId != heartbeatId)
            assertTrue(schemaId != AndroidNotificationPresenter.summaryIdFor(serverId).toLong())
            assertTrue(schemaId != AndroidNotificationPresenter.TEST_NOTIFICATION_ID)
        }
    }

    @Test
    fun `heartbeat warning id range does not overlap group summary id range`() {
        val summaryMax = -1_000_000L
        val summaryMin = -1_000_000L - 0x00FFFFFFL
        val hbMax = -20_000_000L
        val hbMin = -20_000_000L - 0x00FFFFFFL

        assertTrue(summaryMax < 0L)
        assertTrue(hbMax < 0L)
        assertTrue(hbMax < summaryMin)
        assertTrue(hbMin < hbMax)
        assertTrue(AndroidNotificationPresenter.TEST_NOTIFICATION_ID > summaryMax)
        assertTrue(AndroidNotificationPresenter.TEST_NOTIFICATION_ID < 0L)
    }

    @Test
    fun `keeps launcher notification badges enabled on all channels`() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val manager = app.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

        val presenter =
            AndroidNotificationPresenter(
                app,
                notificationPolicyAccessProvider = { true },
            )
        presenter.ensureChannels()

        val channelIds =
            listOf(
                NotificationChannels.CHANNEL_LOW,
                NotificationChannels.CHANNEL_NORMAL,
                NotificationChannels.CHANNEL_HIGH,
                NotificationChannels.CHANNEL_URGENT,
                NotificationChannels.CHANNEL_URGENT_NO_DND,
                AndroidNotificationPresenter.CHANNEL_SYSTEM_HEALTH,
            )
        channelIds.forEach { channelId ->
            val channel = manager.getNotificationChannel(channelId)
            assertNotNull("Expected channel $channelId", channel)
            assertTrue("Expected badge enabled on $channelId", channel.canShowBadge())
        }
    }
}
