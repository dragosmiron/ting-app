package work.miron.ting.ui

import android.app.Application
import android.app.NotificationManager
import android.content.Context
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.LocalActivityResultRegistryOwner
import androidx.activity.result.ActivityResultRegistry
import androidx.activity.result.ActivityResultRegistryOwner
import androidx.activity.result.contract.ActivityResultContract
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import androidx.core.app.ActivityOptionsCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import work.miron.ting.config.InMemoryTingPreferencesRepository
import work.miron.ting.config.QuietHoursConfig
import work.miron.ting.config.QuietHoursRepository
import work.miron.ting.config.TingPreferences
import work.miron.ting.config.TopicSubscriptionState
import work.miron.ting.data.AlertEntity
import work.miron.ting.ui.theme.TingTheme
import java.io.File

@Suppress("LargeClass")
@RunWith(RobolectricTestRunner::class)
class SettingsScreenTest : TingAppUiTestBase() {
    @OptIn(ExperimentalTestApi::class)
    @Test
    fun `settings displays active project id topic and subscription status with retry on failure`() {
        val topicsManager = FakeTopicsManager(initialOverallState = TopicSubscriptionState.SUBSCRIBED)
        composeRule.setContent {
            TingTheme {
                TingAppRoot(
                    preferencesRepository = InMemoryTingPreferencesRepository(),
                    topicsManager = topicsManager,
                    alertDao = db.alertDao(),
                    configRepository = configRepo,
                    firebaseInitializer = initializer,
                )
            }
        }

        composeRule.waitUntilExactlyOneExists(hasTestTag("settings_button"), timeoutMillis = 5_000)
        composeRule.onNodeWithTag("settings_button").performClick()

        composeRule.waitUntilExactlyOneExists(hasTestTag("settings_project_id"), timeoutMillis = 5_000)
        composeRule.onNodeWithText("Project ID: proj-1").assertIsDisplayed()
        composeRule.onNodeWithText("Topics: alerts").assertIsDisplayed()
        composeRule.onNodeWithTag("settings_topic_status").assertIsDisplayed()
        composeRule.onNodeWithText("Topic status: Subscribed").assertIsDisplayed()

        topicsManager.stateFlow.value =
            topicsManager.stateFlow.value.copy(overallState = TopicSubscriptionState.FAILED)
        composeRule.waitUntilExactlyOneExists(hasText("Topic status: Failed"), timeoutMillis = 5_000)
        composeRule.onNodeWithTag("settings_retry_subscribe_button").performClick()
        assertEquals(1, initializer.retryCalls)
    }

    @OptIn(ExperimentalTestApi::class)
    @Test
    fun `replace firebase config prompts to keep existing alerts and preserves inbox when kept`() {
        composeRule.setContent {
            TingTheme {
                TingAppRoot(
                    preferencesRepository = InMemoryTingPreferencesRepository(),
                    alertDao = db.alertDao(),
                    configRepository = configRepo,
                    firebaseInitializer = initializer,
                    notificationPresenter = presenter,
                )
            }
        }

        composeRule.waitUntilExactlyOneExists(hasTestTag("settings_button"), timeoutMillis = 5_000)
        composeRule.onNodeWithTag("settings_button").performClick()
        composeRule.waitUntilExactlyOneExists(hasTestTag("settings_toggle_manual_entry_button"), timeoutMillis = 5_000)
        composeRule.onNodeWithTag("settings_toggle_manual_entry_button").performClick()

        composeRule.onNodeWithText("Project ID").performScrollTo().performTextReplacement("proj-2")
        composeRule.onNodeWithTag("settings_save_manual_button").performScrollTo().performClick()

        composeRule.waitUntilExactlyOneExists(hasTestTag("swap_keep_alerts_button"), timeoutMillis = 5_000)
        composeRule.onNodeWithTag("swap_clear_alerts_button").assertIsDisplayed()
        assertEquals(1, initializer.reinitCalls)
        assertEquals("proj-2", configRepo.load()?.projectId)

        composeRule.onNodeWithTag("swap_keep_alerts_button").performClick()
        composeRule.waitUntilDoesNotExist(hasTestTag("swap_keep_alerts_button"), timeoutMillis = 5_000)
        composeRule.onNodeWithText("Project ID: proj-2").performScrollTo().assertIsDisplayed()
        assertEquals(0, presenter.cancelAllCalls)

        composeRule.onNodeWithTag("settings_back_button").performClick()
        composeRule.waitUntilExactlyOneExists(hasText("Gatus Down"), timeoutMillis = 5_000)
        composeRule.onNodeWithText("Gatus Down").assertIsDisplayed()
        composeRule.onNodeWithText("Cron Complete").assertIsDisplayed()
    }

    @OptIn(ExperimentalTestApi::class)
    @Test
    fun `replace firebase config prompts to clear existing alerts and clears inbox and tray when cleared`() {
        composeRule.setContent {
            TingTheme {
                TingAppRoot(
                    preferencesRepository = InMemoryTingPreferencesRepository(),
                    alertDao = db.alertDao(),
                    configRepository = configRepo,
                    firebaseInitializer = initializer,
                    notificationPresenter = presenter,
                )
            }
        }

        composeRule.waitUntilExactlyOneExists(hasTestTag("settings_button"), timeoutMillis = 5_000)
        composeRule.onNodeWithTag("settings_button").performClick()
        composeRule.waitUntilExactlyOneExists(hasTestTag("settings_toggle_manual_entry_button"), timeoutMillis = 5_000)
        composeRule.onNodeWithTag("settings_toggle_manual_entry_button").performClick()

        composeRule.onNodeWithText("Project ID").performScrollTo().performTextReplacement("proj-3")
        composeRule.onNodeWithTag("settings_save_manual_button").performScrollTo().performClick()

        composeRule.waitUntilExactlyOneExists(hasTestTag("swap_clear_alerts_button"), timeoutMillis = 5_000)
        composeRule.onNodeWithTag("swap_clear_alerts_button").performClick()

        composeRule.waitUntilDoesNotExist(hasTestTag("swap_clear_alerts_button"), timeoutMillis = 5_000)
        composeRule.waitUntil(timeoutMillis = 5_000) { presenter.cancelAllCalls == 1 }
        assertEquals(1, initializer.reinitCalls)
        assertEquals("proj-3", configRepo.load()?.projectId)
        assertEquals(1, presenter.cancelAllCalls)

        composeRule.onNodeWithTag("settings_back_button").performClick()
        composeRule.waitUntilExactlyOneExists(hasTestTag("empty_inbox"), timeoutMillis = 5_000)
        composeRule.onNodeWithTag("empty_inbox").assertIsDisplayed()
    }

    @OptIn(ExperimentalTestApi::class)
    @Test
    fun `settings notification channels button launches system notification settings`() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        composeRule.setContent {
            TingTheme {
                TingAppRoot(
                    preferencesRepository = InMemoryTingPreferencesRepository(),
                    alertDao = db.alertDao(),
                    configRepository = configRepo,
                    firebaseInitializer = initializer,
                )
            }
        }

        composeRule.waitUntilExactlyOneExists(hasTestTag("settings_button"), timeoutMillis = 5_000)
        composeRule.onNodeWithTag("settings_button").performClick()
        composeRule.waitUntilExactlyOneExists(
            hasTestTag("settings_notification_channels_button"),
            timeoutMillis = 5_000,
        )
        composeRule.onNodeWithTag("settings_notification_channels_button").performScrollTo().performClick()

        val startedIntent = Shadows.shadowOf(app).nextStartedActivity
        assertNotNull(startedIntent)
        assertEquals(Settings.ACTION_APP_NOTIFICATION_SETTINGS, startedIntent.action)
        assertEquals(app.packageName, startedIntent.getStringExtra(Settings.EXTRA_APP_PACKAGE))
    }

    @OptIn(ExperimentalTestApi::class)
    @Test
    fun `settings clear inbox prompts for confirmation and clears alerts and tray notifications`() {
        composeRule.setContent {
            TingTheme {
                TingAppRoot(
                    preferencesRepository = InMemoryTingPreferencesRepository(),
                    alertDao = db.alertDao(),
                    configRepository = configRepo,
                    firebaseInitializer = initializer,
                    notificationPresenter = presenter,
                )
            }
        }

        composeRule.waitUntilExactlyOneExists(hasTestTag("settings_button"), timeoutMillis = 5_000)
        composeRule.onNodeWithTag("settings_button").performClick()
        composeRule.waitUntilExactlyOneExists(
            hasTestTag("settings_clear_inbox_button"),
            timeoutMillis = 5_000,
        )

        // Cancel leaves alerts and tray intact
        composeRule.onNodeWithTag("settings_clear_inbox_button").performScrollTo().performClick()
        composeRule.waitUntilExactlyOneExists(
            hasTestTag("settings_cancel_clear_inbox_button"),
            timeoutMillis = 5_000,
        )
        composeRule.onNodeWithTag("settings_cancel_clear_inbox_button").performClick()
        composeRule.waitUntilDoesNotExist(
            hasTestTag("settings_cancel_clear_inbox_button"),
            timeoutMillis = 5_000,
        )
        assertEquals(0, presenter.cancelAllCalls)

        // Confirm clears stored alerts and OS tray notifications
        composeRule.onNodeWithTag("settings_clear_inbox_button").performScrollTo().performClick()
        composeRule.waitUntilExactlyOneExists(
            hasTestTag("settings_confirm_clear_inbox_button"),
            timeoutMillis = 5_000,
        )
        composeRule.onNodeWithTag("settings_confirm_clear_inbox_button").performClick()
        composeRule.waitUntilDoesNotExist(
            hasTestTag("settings_confirm_clear_inbox_button"),
            timeoutMillis = 5_000,
        )
        composeRule.waitUntil(timeoutMillis = 5_000) { presenter.cancelAllCalls == 1 }
        assertEquals(1, presenter.cancelAllCalls)

        composeRule.onNodeWithTag("settings_back_button").performClick()
        composeRule.waitUntilExactlyOneExists(hasTestTag("empty_inbox"), timeoutMillis = 5_000)
        composeRule.onNodeWithTag("empty_inbox").assertIsDisplayed()
    }

    @OptIn(ExperimentalTestApi::class)
    @Test
    fun `mutes source from inbox and unmutes from settings`() {
        val quietRepo = InMemoryQuietHoursRepository()

        composeRule.setContent {
            TingTheme {
                TingAppRoot(
                    preferencesRepository = InMemoryTingPreferencesRepository(),
                    alertDao = db.alertDao(),
                    configRepository = configRepo,
                    firebaseInitializer = initializer,
                    mutedSourceDao = db.mutedSourceDao(),
                    quietHoursRepository = quietRepo,
                )
            }
        }

        composeRule.waitUntilExactlyOneExists(hasText("Gatus Down"), timeoutMillis = 5_000)
        composeRule.onNodeWithTag("source_chip_gatus").performClick()
        composeRule.onNodeWithTag("mute_source_button").performClick()

        composeRule.waitUntilExactlyOneExists(hasTestTag("mute_duration_1h"), timeoutMillis = 5_000)
        composeRule.onNodeWithTag("mute_duration_8h").assertIsDisplayed()
        composeRule.onNodeWithTag("mute_duration_indefinite").assertIsDisplayed()
        composeRule.onNodeWithTag("mute_duration_1h").performClick()

        composeRule.waitUntilExactlyOneExists(hasTestTag("unmute_source_button"), timeoutMillis = 5_000)
        runBlocking {
            assertNotNull(db.mutedSourceDao().getBySource("gatus"))
        }

        composeRule.onNodeWithTag("settings_button").performClick()
        composeRule.waitUntilExactlyOneExists(hasTestTag("settings_muted_sources_section"), timeoutMillis = 5_000)
        composeRule.onNodeWithTag("settings_unmute_gatus").performScrollTo().performClick()

        composeRule.waitUntilExactlyOneExists(hasTestTag("settings_no_muted_sources"), timeoutMillis = 5_000)
        runBlocking {
            assertEquals(null, db.mutedSourceDao().getBySource("gatus"))
        }
    }

    @OptIn(ExperimentalTestApi::class)
    @Test
    fun `configures quiet hours schedule and high priority bypass in settings`() {
        val quietRepo = InMemoryQuietHoursRepository()

        composeRule.setContent {
            TingTheme {
                TingAppRoot(
                    preferencesRepository = InMemoryTingPreferencesRepository(),
                    alertDao = db.alertDao(),
                    configRepository = configRepo,
                    firebaseInitializer = initializer,
                    mutedSourceDao = db.mutedSourceDao(),
                    quietHoursRepository = quietRepo,
                )
            }
        }

        composeRule.waitUntilExactlyOneExists(hasText("Gatus Down"), timeoutMillis = 5_000)
        composeRule.onNodeWithTag("settings_button").performClick()
        composeRule.waitUntilExactlyOneExists(hasTestTag("settings_quiet_hours_section"), timeoutMillis = 5_000)

        composeRule.onNodeWithTag("settings_quiet_hours_switch").performScrollTo().performClick()
        assertTrue(quietRepo.load().enabled)

        composeRule.onNodeWithTag("settings_quiet_hours_start_button").performScrollTo().performClick()
        composeRule.onNodeWithTag("quiet_hours_time_input").performTextReplacement("23:15")
        composeRule.onNodeWithTag("quiet_hours_time_confirm").performClick()
        assertEquals(23 * 60 + 15, quietRepo.load().startMinuteOfDay)

        composeRule.onNodeWithTag("settings_quiet_hours_end_button").performScrollTo().performClick()
        composeRule.onNodeWithTag("quiet_hours_time_input").performTextReplacement("06:45")
        composeRule.onNodeWithTag("quiet_hours_time_confirm").performClick()
        assertEquals(6 * 60 + 45, quietRepo.load().endMinuteOfDay)

        composeRule.onNodeWithTag("settings_quiet_hours_bypass_switch").performScrollTo().performClick()
        assertEquals(false, quietRepo.load().allowUrgentBypass)
    }

    @OptIn(ExperimentalTestApi::class)
    @Test
    fun `settings auto-prune retention prunes read alerts only and preserves unread alerts`() {
        val nowMs = System.currentTimeMillis()
        val tenDaysAgo = nowMs - 10L * 24 * 60 * 60 * 1000
        runBlocking {
            db.alertDao().deleteAll()
            db.alertDao().insert(
                AlertEntity(
                    title = "Old Read Alert",
                    body = "Already seen",
                    priority = "normal",
                    source = "cron",
                    url = "",
                    receivedAtEpochMs = tenDaysAgo,
                    isRead = true,
                ),
            )
            db.alertDao().insert(
                AlertEntity(
                    title = "Old Unread Alert",
                    body = "Still needs attention",
                    priority = "high",
                    source = "gatus",
                    url = "",
                    receivedAtEpochMs = tenDaysAgo,
                    isRead = false,
                ),
            )
            db.alertDao().insert(
                AlertEntity(
                    title = "Recent Read Alert",
                    body = "Just read",
                    priority = "low",
                    source = "cron",
                    url = "",
                    receivedAtEpochMs = nowMs - 1_000L,
                    isRead = true,
                ),
            )
        }

        val retentionRepo = InMemoryRetentionRepo()

        composeRule.setContent {
            TingTheme {
                TingAppRoot(
                    preferencesRepository = InMemoryTingPreferencesRepository(),
                    alertDao = db.alertDao(),
                    configRepository = configRepo,
                    firebaseInitializer = initializer,
                    retentionPreferencesRepository = retentionRepo,
                )
            }
        }

        composeRule.waitUntilExactlyOneExists(hasText("Recent Read Alert"), timeoutMillis = 5_000)
        composeRule.onNodeWithTag("settings_button").performClick()
        composeRule.waitUntilExactlyOneExists(hasTestTag("settings_autoprune_switch"), timeoutMillis = 5_000)

        composeRule.onNodeWithTag("settings_autoprune_switch").performScrollTo().performClick()
        composeRule.onNodeWithTag("settings_autoprune_max_age_input").performScrollTo().performTextReplacement("7")
        composeRule.onNodeWithTag("settings_autoprune_max_count_input").performScrollTo().performTextReplacement("50")
        composeRule.onNodeWithTag("settings_autoprune_save_button").performScrollTo().performClick()

        composeRule.waitUntilExactlyOneExists(hasTestTag("settings_autoprune_status"), timeoutMillis = 5_000)
        assertEquals(true, retentionRepo.load().enabled)
        assertEquals(7, retentionRepo.load().maxAgeDays)
        assertEquals(50, retentionRepo.load().maxCount)

        composeRule.onNodeWithTag("settings_back_button").performClick()
        composeRule.waitUntilExactlyOneExists(hasText("Old Unread Alert"), timeoutMillis = 5_000)
        composeRule.onNodeWithText("Recent Read Alert").assertIsDisplayed()
        composeRule.onNodeWithText("Old Read Alert").assertDoesNotExist()
    }

    @OptIn(ExperimentalTestApi::class)
    @Test
    fun `settings retention shows fixed 30 day archive deletion notice without input field`() {
        val retentionRepo = InMemoryRetentionRepo()

        composeRule.setContent {
            TingTheme {
                TingAppRoot(
                    preferencesRepository = InMemoryTingPreferencesRepository(),
                    alertDao = db.alertDao(),
                    configRepository = configRepo,
                    firebaseInitializer = initializer,
                    retentionPreferencesRepository = retentionRepo,
                )
            }
        }

        composeRule.waitUntilExactlyOneExists(hasTestTag("settings_button"), timeoutMillis = 5_000)
        composeRule.onNodeWithTag("settings_button").performClick()
        composeRule.waitUntilExactlyOneExists(hasTestTag("settings_autoprune_switch"), timeoutMillis = 5_000)

        composeRule.onNodeWithTag("settings_archive_retention_notice").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("settings_autoprune_archive_max_age_input").assertDoesNotExist()
        composeRule.onNodeWithTag("settings_autoprune_switch").performScrollTo().performClick()
        composeRule.onNodeWithTag("settings_autoprune_max_age_input").performScrollTo().performTextReplacement("5")
        composeRule.onNodeWithTag("settings_autoprune_save_button").performScrollTo().performClick()

        composeRule.waitUntilExactlyOneExists(hasTestTag("settings_autoprune_status"), timeoutMillis = 5_000)
        assertEquals(5, retentionRepo.load().maxAgeDays)
    }

    @OptIn(ExperimentalTestApi::class)
    @Test
    fun `settings multi-topic validates input persists adds and removes topics`() {
        val prefsRepo = InMemoryTingPreferencesRepository()
        val topicsManager = FakeTopicsManager(initialTopics = listOf("alerts"))
        composeRule.setContent {
            TingTheme {
                TingAppRoot(
                    alertDao = db.alertDao(),
                    configRepository = configRepo,
                    firebaseInitializer = initializer,
                    preferencesRepository = prefsRepo,
                    topicsManager = topicsManager,
                )
            }
        }

        composeRule.waitUntilExactlyOneExists(hasTestTag("settings_button"), timeoutMillis = 5_000)
        composeRule.onNodeWithTag("settings_button").performClick()
        composeRule.waitUntilExactlyOneExists(hasTestTag("settings_topic"), timeoutMillis = 5_000)
        composeRule.onNodeWithTag("settings_topic").assertIsDisplayed()
        composeRule.onNodeWithText("Topics: alerts").assertIsDisplayed()
        composeRule.onNodeWithTag("settings_topic_item_alerts").performScrollTo().assertIsDisplayed()

        // Invalid topic name is rejected
        composeRule.onNodeWithTag("settings_topic_input").performScrollTo().performTextReplacement("bad topic")
        composeRule.onNodeWithTag("settings_add_topic_button").performScrollTo().performClick()
        composeRule.onNodeWithTag("settings_topic_error").assertIsDisplayed()
        assertTrue(topicsManager.addedTopics.isEmpty())
        assertEquals(listOf("alerts"), topicsManager.state.value.subscribedTopics)

        // Duplicate topic name is rejected
        composeRule.onNodeWithTag("settings_topic_input").performScrollTo().performTextReplacement("alerts")
        composeRule.onNodeWithTag("settings_add_topic_button").performScrollTo().performClick()
        composeRule.onNodeWithTag("settings_topic_error").assertIsDisplayed()
        assertTrue(topicsManager.addedTopics.isEmpty())

        // Adding a valid topic delegates to TopicsManager
        composeRule.onNodeWithTag("settings_topic_input").performScrollTo().performTextReplacement("homelab-prod")
        composeRule.onNodeWithTag("settings_add_topic_button").performScrollTo().performClick()

        composeRule.waitUntilExactlyOneExists(hasText("Topics: alerts, homelab-prod"), timeoutMillis = 5_000)
        composeRule.onNodeWithTag("settings_topic_status_message").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("settings_topic_item_homelab-prod").performScrollTo().assertIsDisplayed()
        assertEquals(listOf("alerts", "homelab-prod"), topicsManager.state.value.subscribedTopics)
        assertEquals(listOf("homelab-prod"), topicsManager.addedTopics)

        // Removing a topic delegates to TopicsManager
        composeRule.onNodeWithTag("settings_remove_topic_alerts").performScrollTo().performClick()
        composeRule.waitUntilExactlyOneExists(hasText("Topics: homelab-prod"), timeoutMillis = 5_000)
        assertEquals(listOf("homelab-prod"), topicsManager.state.value.subscribedTopics)
        assertEquals(listOf("alerts"), topicsManager.removedTopics)
    }

    @OptIn(ExperimentalTestApi::class)
    @Test
    fun `settings displays per-topic partial failure status and retries on click`() {
        val prefsRepo =
            InMemoryTingPreferencesRepository(
                TingPreferences(subscribedTopics = listOf("alerts", "proxmox")),
            )
        val topicsManager =
            FakeTopicsManager(
                initialTopics = listOf("alerts", "proxmox"),
                initialOverallState = TopicSubscriptionState.FAILED,
                initialTopicStates =
                    mapOf(
                        "alerts" to TopicSubscriptionState.SUBSCRIBED,
                        "proxmox" to TopicSubscriptionState.FAILED,
                    ),
            )

        composeRule.setContent {
            TingTheme {
                TingAppRoot(
                    alertDao = db.alertDao(),
                    configRepository = configRepo,
                    firebaseInitializer = initializer,
                    preferencesRepository = prefsRepo,
                    topicsManager = topicsManager,
                )
            }
        }

        composeRule.waitUntilExactlyOneExists(hasTestTag("settings_button"), timeoutMillis = 5_000)
        composeRule.onNodeWithTag("settings_button").performClick()
        composeRule.waitUntilExactlyOneExists(hasTestTag("settings_topic_status"), timeoutMillis = 5_000)

        composeRule.onNodeWithText("Topic status: Failed").assertIsDisplayed()
        composeRule.onNodeWithTag("settings_topic_status_alerts").performScrollTo()
        composeRule.onNodeWithTag("settings_topic_status_alerts").assertTextEquals("Subscribed")
        composeRule.onNodeWithTag("settings_topic_status_proxmox").performScrollTo()
        composeRule.onNodeWithTag("settings_topic_status_proxmox").assertTextEquals("Failed")

        composeRule.onNodeWithTag("settings_retry_subscribe_button").performScrollTo().performClick()
        assertEquals(1, initializer.retryCalls)
    }

    @OptIn(ExperimentalTestApi::class)
    @Test
    fun `settings shows unrecorded topic as Pending when other topics have recorded states`() {
        val prefsRepo =
            InMemoryTingPreferencesRepository(
                TingPreferences(subscribedTopics = listOf("alerts", "proxmox")),
            )
        val topicsManager =
            FakeTopicsManager(
                initialTopics = listOf("alerts", "proxmox"),
                initialOverallState = TopicSubscriptionState.FAILED,
                initialTopicStates = mapOf("alerts" to TopicSubscriptionState.FAILED),
            )

        composeRule.setContent {
            TingTheme {
                TingAppRoot(
                    alertDao = db.alertDao(),
                    configRepository = configRepo,
                    firebaseInitializer = initializer,
                    preferencesRepository = prefsRepo,
                    topicsManager = topicsManager,
                )
            }
        }

        composeRule.waitUntilExactlyOneExists(hasTestTag("settings_button"), timeoutMillis = 5_000)
        composeRule.onNodeWithTag("settings_button").performClick()
        composeRule.waitUntilExactlyOneExists(hasTestTag("settings_topic_status"), timeoutMillis = 5_000)

        composeRule.onNodeWithTag("settings_topic_status_alerts").performScrollTo()
        composeRule.onNodeWithTag("settings_topic_status_alerts").assertTextEquals("Failed")
        composeRule.onNodeWithTag("settings_topic_status_proxmox").performScrollTo()
        composeRule.onNodeWithTag("settings_topic_status_proxmox").assertTextEquals("Pending")
    }

    @OptIn(ExperimentalTestApi::class)
    @Test
    fun `settings lock screen redaction toggle persists and send test notification triggers presenter`() {
        val prefsRepo = InMemoryTingPreferencesRepository()
        composeRule.setContent {
            TingTheme {
                TingAppRoot(
                    alertDao = db.alertDao(),
                    configRepository = configRepo,
                    firebaseInitializer = initializer,
                    notificationPresenter = presenter,
                    preferencesRepository = prefsRepo,
                )
            }
        }

        composeRule.waitUntilExactlyOneExists(hasTestTag("settings_button"), timeoutMillis = 5_000)
        composeRule.onNodeWithTag("settings_button").performClick()
        composeRule.waitUntilExactlyOneExists(
            hasTestTag("settings_redact_lock_screen_switch"),
            timeoutMillis = 5_000,
        )

        composeRule.onNodeWithTag("settings_redact_lock_screen_switch").performScrollTo().performClick()
        assertTrue(prefsRepo.load().redactLockScreen)

        composeRule.onNodeWithTag("settings_insistent_urgent_switch").performScrollTo().performClick()
        assertTrue(prefsRepo.load().insistentUrgent)

        composeRule.onNodeWithTag("settings_send_test_notification_button").performScrollTo().performClick()
        assertEquals(1, presenter.testNotificationCalls)
        composeRule.onNodeWithTag("settings_test_notification_status").assertIsDisplayed()
    }

    @OptIn(ExperimentalTestApi::class)
    @Test
    fun `settings shows compact setup and health checklist reflecting permission and subscription state`() {
        val topicsManager = FakeTopicsManager(initialOverallState = TopicSubscriptionState.FAILED)
        composeRule.setContent {
            TingTheme {
                TingAppRoot(
                    preferencesRepository = InMemoryTingPreferencesRepository(),
                    topicsManager = topicsManager,
                    alertDao = db.alertDao(),
                    configRepository = configRepo,
                    firebaseInitializer = initializer,
                    hasNotificationPermission = false,
                    hasExactAlarmPermission = false,
                )
            }
        }

        composeRule.waitUntilExactlyOneExists(hasTestTag("settings_button"), timeoutMillis = 5_000)
        composeRule.onNodeWithTag("settings_button").performClick()
        composeRule.waitUntilExactlyOneExists(hasTestTag("setup_health_checklist"), timeoutMillis = 5_000)

        composeRule.onNodeWithTag("setup_health_checklist").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("health_item_firebase_config").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("health_item_post_notifications").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("health_item_topic_subscription").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("health_item_exact_alarm").performScrollTo().assertIsDisplayed()
    }

    @OptIn(ExperimentalTestApi::class)
    @Test
    fun settingsExportAlertsAsJsonAndCsvWritesValidFiles() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val exportFile = File(context.cacheDir, "exported-alerts.out").apply { delete() }
        val registryOwner =
            object : ActivityResultRegistryOwner {
                override val activityResultRegistry =
                    object : ActivityResultRegistry() {
                        override fun <I, O> onLaunch(
                            requestCode: Int,
                            contract: ActivityResultContract<I, O>,
                            input: I,
                            options: ActivityOptionsCompat?,
                        ) {
                            dispatchResult(requestCode, Uri.fromFile(exportFile))
                        }
                    }
            }

        composeRule.setContent {
            CompositionLocalProvider(LocalActivityResultRegistryOwner provides registryOwner) {
                TingTheme {
                    TingAppRoot(
                        preferencesRepository = InMemoryTingPreferencesRepository(),
                        alertDao = db.alertDao(),
                        configRepository = configRepo,
                        firebaseInitializer = initializer,
                    )
                }
            }
        }

        composeRule.waitUntilExactlyOneExists(hasTestTag("settings_button"), timeoutMillis = 5_000)
        composeRule.onNodeWithTag("settings_button").performClick()

        composeRule.waitUntilExactlyOneExists(hasTestTag("settings_export_alerts_json_button"), timeoutMillis = 5_000)
        composeRule.onNodeWithTag("settings_export_alerts_json_button").performScrollTo().performClick()

        composeRule.waitUntilExactlyOneExists(hasTestTag("settings_export_backup_status"), timeoutMillis = 5_000)
        val jsonContent = exportFile.readText()
        assertTrue(jsonContent.contains("\"Gatus Down\""))
        assertTrue(jsonContent.contains("\"Cron Complete\""))

        composeRule.onNodeWithTag("settings_export_alerts_csv_button").performScrollTo().performClick()
        composeRule.waitUntil(timeoutMillis = 5_000) {
            exportFile.readText().startsWith("id,title,body,priority,source,url,image_url,received_at_epoch_ms,is_read")
        }
        val csvContent = exportFile.readText()
        assertTrue(csvContent.contains("Gatus Down"))
        assertTrue(csvContent.contains("Cron Complete"))
    }

    @OptIn(ExperimentalTestApi::class)
    @Test
    fun settingsBackupExcludesFirebaseConfigByDefaultAndValidatesRestore() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val backupFile = File(context.cacheDir, "ting-backup.json").apply { delete() }
        val prefsRepo = InMemoryTingPreferencesRepository()
        val topicsManager = FakeTopicsManager(initialTopics = prefsRepo.load().subscribedTopics)
        val retentionRepo =
            object : work.miron.ting.config.RetentionPreferencesRepository {
                var current =
                    work.miron.ting.config
                        .RetentionPreferences(enabled = true, maxAgeDays = 14, maxCount = 200)

                override fun load() = current

                override fun save(preferences: work.miron.ting.config.RetentionPreferences) {
                    current = preferences
                }
            }
        val quietRepo =
            object : QuietHoursRepository {
                private val cfgState =
                    MutableStateFlow(
                        QuietHoursConfig(
                            enabled = true,
                            startMinuteOfDay = 22 * 60,
                            endMinuteOfDay = 7 * 60,
                        ),
                    )
                override val config: StateFlow<QuietHoursConfig> = cfgState

                override fun load() = cfgState.value

                override fun save(config: QuietHoursConfig) {
                    cfgState.value = config
                }
            }
        runBlocking {
            db.mutedSourceDao().upsert(
                work.miron.ting.data
                    .MutedSourceEntity("cron", null),
            )
        }

        val registryOwner =
            object : ActivityResultRegistryOwner {
                override val activityResultRegistry =
                    object : ActivityResultRegistry() {
                        override fun <I, O> onLaunch(
                            requestCode: Int,
                            contract: ActivityResultContract<I, O>,
                            input: I,
                            options: ActivityOptionsCompat?,
                        ) {
                            dispatchResult(requestCode, Uri.fromFile(backupFile))
                        }
                    }
            }

        composeRule.setContent {
            CompositionLocalProvider(LocalActivityResultRegistryOwner provides registryOwner) {
                TingTheme {
                    TingAppRoot(
                        alertDao = db.alertDao(),
                        configRepository = configRepo,
                        firebaseInitializer = initializer,
                        preferencesRepository = prefsRepo,
                        topicsManager = topicsManager,
                        retentionPreferencesRepository = retentionRepo,
                        mutedSourceDao = db.mutedSourceDao(),
                        quietHoursRepository = quietRepo,
                    )
                }
            }
        }

        composeRule.waitUntilExactlyOneExists(hasTestTag("settings_button"), timeoutMillis = 5_000)
        composeRule.onNodeWithTag("settings_button").performClick()

        // Default export excludes Firebase Config
        composeRule.waitUntilExactlyOneExists(hasTestTag("settings_export_backup_button"), timeoutMillis = 5_000)
        composeRule.onNodeWithTag("settings_export_backup_button").performScrollTo().performClick()
        composeRule.waitUntilExactlyOneExists(hasTestTag("settings_export_backup_status"), timeoutMillis = 5_000)
        val defaultBackup = backupFile.readText()
        assertTrue(!defaultBackup.contains("firebaseConfig"))
        assertTrue(!defaultBackup.contains("key-1"))

        // Opt-in export includes Firebase Config
        composeRule.onNodeWithTag("settings_backup_include_firebase_switch").performScrollTo().performClick()
        composeRule.onNodeWithTag("settings_export_backup_button").performScrollTo().performClick()
        composeRule.waitUntil(timeoutMillis = 5_000) {
            backupFile.readText().contains("firebaseConfig")
        }
        assertTrue(backupFile.readText().contains("key-1"))

        // Invalid backup file reports clear error
        backupFile.writeText("""{"version":99}""")
        composeRule.onNodeWithTag("settings_restore_backup_button").performScrollTo().performClick()
        composeRule.waitUntilExactlyOneExists(hasTestTag("settings_export_backup_error"), timeoutMillis = 5_000)

        // Valid backup file restores preferences and muted sources
        backupFile.writeText(
            """
            {
              "version": 1,
              "topicName": "restored-topic",
              "redactLockScreen": true,
              "urgentBypassesDnd": false,
              "retention": { "enabled": false, "maxAgeDays": null, "maxCount": null },
              "quietHours": { "enabled": false, "startMinuteOfDay": 1200, "endMinuteOfDay": 360, "allowUrgentBypass": false },
              "mutedSources": [ { "source": "gatus", "mutedUntilEpochMs": null } ]
            }
            """.trimIndent(),
        )
        composeRule.onNodeWithTag("settings_restore_backup_button").performScrollTo().performClick()
        composeRule.waitUntilExactlyOneExists(hasTestTag("settings_export_backup_status"), timeoutMillis = 5_000)
        assertEquals(listOf(listOf("restored-topic")), topicsManager.replacedTopics)
        assertTrue(prefsRepo.load().redactLockScreen)
        assertFalse(prefsRepo.load().urgentBypassesDnd)
        assertEquals(false, retentionRepo.load().enabled)
        assertEquals(1200, quietRepo.load().startMinuteOfDay)
        runBlocking {
            assertEquals(
                listOf("gatus"),
                db
                    .mutedSourceDao()
                    .observeAll()
                    .first()
                    .map { it.source },
            )
        }
    }

    @OptIn(ExperimentalTestApi::class)
    @Test
    fun `urgent bypasses DND switch tracks policy access on resume and persists toggle`() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val shadowNm = Shadows.shadowOf(app.getSystemService(NotificationManager::class.java))
        shadowNm.setNotificationPolicyAccessGranted(false)
        val prefsRepo = InMemoryTingPreferencesRepository()
        val lifecycleOwner =
            object : androidx.lifecycle.LifecycleOwner {
                val registry = LifecycleRegistry(this).apply { currentState = Lifecycle.State.RESUMED }
                override val lifecycle: Lifecycle get() = registry
            }

        composeRule.setContent {
            CompositionLocalProvider(LocalLifecycleOwner provides lifecycleOwner) {
                TingTheme {
                    TingAppRoot(
                        preferencesRepository = prefsRepo,
                        alertDao = db.alertDao(),
                        configRepository = configRepo,
                        firebaseInitializer = initializer,
                    )
                }
            }
        }

        composeRule.waitUntilExactlyOneExists(hasTestTag("settings_button"), timeoutMillis = 5_000)
        composeRule.onNodeWithTag("settings_button").performClick()
        composeRule.waitUntilExactlyOneExists(hasTestTag("settings_urgent_bypasses_dnd_switch"), timeoutMillis = 5_000)
        composeRule
            .onNodeWithTag("settings_urgent_bypasses_dnd_switch")
            .performScrollTo()
            .assertIsNotEnabled()

        composeRule.runOnUiThread {
            lifecycleOwner.registry.currentState = Lifecycle.State.STARTED
            shadowNm.setNotificationPolicyAccessGranted(true)
            lifecycleOwner.registry.currentState = Lifecycle.State.RESUMED
        }

        composeRule
            .onNodeWithTag("settings_urgent_bypasses_dnd_switch")
            .performScrollTo()
            .assertIsEnabled()
            .performClick()
        assertFalse(prefsRepo.load().urgentBypassesDnd)
    }
}
