package work.miron.ting.ui

import android.app.Application
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.LocalActivityResultRegistryOwner
import androidx.activity.result.ActivityResultRegistry
import androidx.activity.result.ActivityResultRegistryOwner
import androidx.activity.result.contract.ActivityResultContract
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.font.FontFamily
import androidx.core.app.ActivityOptionsCompat
import androidx.core.content.IntentCompat
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import java.io.File
import work.miron.ting.config.FirebaseConfig
import work.miron.ting.config.FirebaseConfigRepository
import work.miron.ting.config.FirebaseInitializer
import work.miron.ting.config.TopicSubscriptionState
import work.miron.ting.data.AlertEntity
import work.miron.ting.data.TingDatabase
import work.miron.ting.fcm.NotificationPresenter
import work.miron.ting.ui.theme.TingTheme

@RunWith(RobolectricTestRunner::class)
class TingAppUiTest {

    @get:Rule
    val composeRule = createComposeRule()

    private lateinit var db: TingDatabase
    private lateinit var configRepo: InMemoryConfigRepo
    private lateinit var initializer: FakeFirebaseInitializer
    private lateinit var presenter: FakeNotificationPresenter

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(context, TingDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        configRepo = InMemoryConfigRepo(
            FirebaseConfig("proj-1", "1:1:android:1", "key-1", "1")
        )
        initializer = FakeFirebaseInitializer()
        presenter = FakeNotificationPresenter()

        runBlocking {
            db.alertDao().insert(
                AlertEntity(
                    title = "Gatus Down",
                    body = "Service unreachable",
                    priority = "high",
                    source = "gatus",
                    url = "https://gatus.miron.work",
                    receivedAtEpochMs = 2_000L
                )
            )
            db.alertDao().insert(
                AlertEntity(
                    title = "Cron Complete",
                    body = "Nightly sync ok",
                    priority = "low",
                    source = "cron",
                    url = "",
                    receivedAtEpochMs = 1_000L
                )
            )
        }
    }

    @After
    fun tearDown() {
        db.close()
    }

    @OptIn(ExperimentalTestApi::class)
    @Test
    fun `filters by source opens detail and clears all alerts in light theme`() {
        verifyInboxDetailSettingsFlow(darkTheme = false)
    }

    @OptIn(ExperimentalTestApi::class)
    @Test
    fun `filters by source opens detail and clears all alerts in dark theme`() {
        verifyInboxDetailSettingsFlow(darkTheme = true)
    }

    @OptIn(ExperimentalTestApi::class)
    @Test
    fun `renders source labels and timestamps in monospace across inbox and detail`() {
        composeRule.setContent {
            TingTheme(darkTheme = false, dynamicColor = false) {
                TingAppRoot(
                    alertDao = db.alertDao(),
                    configRepository = configRepo,
                    firebaseInitializer = initializer
                )
            }
        }

        composeRule.waitUntilExactlyOneExists(hasText("Gatus Down"), timeoutMillis = 5_000)
        composeRule.onNodeWithTag("alert_source_1").assertMonospaceFont()
        composeRule.onNodeWithTag("alert_timestamp_1").assertMonospaceFont()

        composeRule.onNodeWithText("Gatus Down").performClick()
        composeRule.waitUntilExactlyOneExists(hasTestTag("detail_body"), timeoutMillis = 5_000)
        composeRule.onNodeWithTag("detail_source").assertMonospaceFont()
        composeRule.onNodeWithTag("detail_timestamp").assertMonospaceFont()
    }

    @OptIn(ExperimentalTestApi::class)
    private fun verifyInboxDetailSettingsFlow(darkTheme: Boolean) {
        composeRule.setContent {
            TingTheme(darkTheme = darkTheme, dynamicColor = false) {
                TingAppRoot(
                    alertDao = db.alertDao(),
                    configRepository = configRepo,
                    firebaseInitializer = initializer
                )
            }
        }

        composeRule.waitUntilExactlyOneExists(hasText("Gatus Down"), timeoutMillis = 5_000)
        composeRule.onNodeWithText("Gatus Down").assertIsDisplayed()
        composeRule.onNodeWithText("Cron Complete").assertIsDisplayed()

        // Filter to gatus
        composeRule.onNodeWithTag("source_chip_gatus").performClick()
        composeRule.waitUntilDoesNotExist(hasText("Cron Complete"), timeoutMillis = 5_000)
        composeRule.onNodeWithText("Gatus Down").assertIsDisplayed()

        // Reset filter to All
        composeRule.onNodeWithTag("source_chip_all").performClick()
        composeRule.waitUntilExactlyOneExists(hasText("Cron Complete"), timeoutMillis = 5_000)
        composeRule.onNodeWithText("Cron Complete").assertIsDisplayed()

        // Open detail for Gatus Down
        composeRule.onNodeWithText("Gatus Down").performClick()
        composeRule.waitUntilExactlyOneExists(hasTestTag("detail_body"), timeoutMillis = 5_000)
        composeRule.onNodeWithTag("detail_body").assertIsDisplayed()
        composeRule.onNodeWithTag("detail_open_url_button").assertIsDisplayed()
        composeRule.onNodeWithTag("detail_back_button").performClick()

        // Open Settings and verify project ID and topic
        composeRule.waitUntilExactlyOneExists(hasTestTag("settings_button"), timeoutMillis = 5_000)
        composeRule.onNodeWithTag("settings_button").performClick()
        composeRule.waitUntilExactlyOneExists(hasTestTag("settings_project_id"), timeoutMillis = 5_000)
        composeRule.onNodeWithTag("settings_project_id").assertIsDisplayed()
        composeRule.onNodeWithTag("settings_topic").assertIsDisplayed()
        composeRule.onNodeWithTag("settings_back_button").performClick()

        // Clear all via overflow menu with confirmation
        composeRule.waitUntilExactlyOneExists(hasTestTag("inbox_overflow_button"), timeoutMillis = 5_000)
        composeRule.onNodeWithTag("inbox_overflow_button").performClick()
        composeRule.onNodeWithTag("clear_all_button").performClick()
        composeRule.onNodeWithTag("confirm_clear_all_button").performClick()
        composeRule.waitUntilExactlyOneExists(hasTestTag("empty_inbox"), timeoutMillis = 5_000)
        composeRule.onNodeWithTag("empty_inbox").assertIsDisplayed()
        assertEquals(0, initializer.reinitCalls)
    }

    @OptIn(ExperimentalTestApi::class)
    @Test
    fun `shows subscription retry banner when topic subscription fails`() {
        initializer.state.value = TopicSubscriptionState.FAILED
        composeRule.setContent {
            TingTheme {
                TingAppRoot(
                    alertDao = db.alertDao(),
                    configRepository = configRepo,
                    firebaseInitializer = initializer
                )
            }
        }

        composeRule.waitUntilExactlyOneExists(hasTestTag("subscription_warning_banner"), timeoutMillis = 5_000)
        composeRule.onNodeWithText("Retry subscribe").performClick()
        assertEquals(1, initializer.retryCalls)
    }

    @OptIn(ExperimentalTestApi::class)
    @Test
    fun `detail screen displays priority source exact and relative timestamp full title and hides open url when blank`() {
        val fiveMinutesAgo = System.currentTimeMillis() - 5 * 60_000L
        val insertedId = runBlocking {
            db.alertDao().insert(
                AlertEntity(
                    title = "Backup Disk Almost Full on Proxmox Node",
                    body = "Pool tank reached 91% capacity",
                    priority = "normal",
                    source = "proxmox",
                    url = "",
                    receivedAtEpochMs = fiveMinutesAgo
                )
            )
        }

        composeRule.setContent {
            TingTheme {
                TingAppRoot(
                    alertDao = db.alertDao(),
                    configRepository = configRepo,
                    firebaseInitializer = initializer
                )
            }
        }

        composeRule.waitUntilExactlyOneExists(hasText("Backup Disk Almost Full on Proxmox Node"), timeoutMillis = 5_000)
        composeRule.onNodeWithTag("alert_item_$insertedId").performClick()

        composeRule.waitUntilExactlyOneExists(hasTestTag("detail_body"), timeoutMillis = 5_000)
        composeRule.onNodeWithTag("detail_title").assertIsDisplayed()
        composeRule.onNodeWithText("Backup Disk Almost Full on Proxmox Node").assertIsDisplayed()
        composeRule.onNodeWithTag("detail_priority_badge").assertIsDisplayed()
        composeRule.onNodeWithText("NORMAL").assertIsDisplayed()
        composeRule.onNodeWithTag("detail_source").assertMonospaceFont()
        composeRule.onNodeWithText("Source: proxmox").assertIsDisplayed()
        composeRule.onNodeWithTag("detail_timestamp").assertMonospaceFont()
        composeRule.onNodeWithTag("detail_relative_timestamp").assertMonospaceFont()
        composeRule.onNodeWithText("5m ago", substring = true).assertIsDisplayed()
        composeRule.onNodeWithText("Pool tank reached 91% capacity").assertIsDisplayed()
        composeRule.onNodeWithTag("detail_open_url_button").assertDoesNotExist()
    }

    @OptIn(ExperimentalTestApi::class)
    @Test
    fun `detail top bar copy share and delete actions work and delete returns to inbox`() {
        val context = ApplicationProvider.getApplicationContext<Application>()
        composeRule.setContent {
            TingTheme {
                TingAppRoot(
                    alertDao = db.alertDao(),
                    configRepository = configRepo,
                    firebaseInitializer = initializer,
                    notificationPresenter = presenter
                )
            }
        }

        composeRule.waitUntilExactlyOneExists(hasText("Gatus Down"), timeoutMillis = 5_000)
        composeRule.onNodeWithText("Gatus Down").performClick()
        composeRule.waitUntilExactlyOneExists(hasTestTag("detail_copy_button"), timeoutMillis = 5_000)

        // Copy alert to clipboard
        composeRule.onNodeWithTag("detail_copy_button").performClick()
        val clipboard = context.getSystemService(ClipboardManager::class.java)
        val copied = clipboard.primaryClip?.getItemAt(0)?.text?.toString().orEmpty()
        assertTrue(copied.contains("Gatus Down"))
        assertTrue(copied.contains("Service unreachable"))
        assertTrue(copied.contains("https://gatus.miron.work"))

        // Share alert via ACTION_SEND chooser
        composeRule.onNodeWithTag("detail_share_button").performClick()
        val startedIntent = Shadows.shadowOf(context).nextStartedActivity
        assertEquals(Intent.ACTION_CHOOSER, startedIntent?.action)
        val shareIntent = startedIntent?.let {
            IntentCompat.getParcelableExtra(it, Intent.EXTRA_INTENT, Intent::class.java)
        }
        assertEquals(Intent.ACTION_SEND, shareIntent?.action)
        assertTrue(shareIntent?.getStringExtra(Intent.EXTRA_TEXT)?.contains("Gatus Down") == true)

        // Delete alert returns to Inbox
        composeRule.onNodeWithTag("detail_delete_button").performClick()
        composeRule.waitUntilExactlyOneExists(hasTestTag("alerts_list"), timeoutMillis = 5_000)
        composeRule.onNodeWithText("Gatus Down").assertDoesNotExist()
    }

    @OptIn(ExperimentalTestApi::class)
    @Test
    fun `deep link navigates directly to detail and back returns to inbox`() {
        var deepLinkId by mutableStateOf<Long?>(1L)
        composeRule.setContent {
            TingTheme {
                TingAppRoot(
                    alertDao = db.alertDao(),
                    configRepository = configRepo,
                    firebaseInitializer = initializer,
                    notificationPresenter = presenter,
                    deepLinkAlertId = deepLinkId,
                    onDeepLinkConsumed = { deepLinkId = null }
                )
            }
        }

        composeRule.waitUntilExactlyOneExists(hasTestTag("detail_body"), timeoutMillis = 5_000)
        composeRule.onNodeWithText("Gatus Down").assertIsDisplayed()
        composeRule.onNodeWithText("Service unreachable").assertIsDisplayed()
        composeRule.waitUntil(timeoutMillis = 5_000) { presenter.cancelledIds.contains(1L) }

        composeRule.onNodeWithTag("detail_back_button").performClick()
        composeRule.waitUntilExactlyOneExists(hasTestTag("alerts_list"), timeoutMillis = 5_000)
        composeRule.waitUntilDoesNotExist(hasTestTag("unread_dot_1"), timeoutMillis = 5_000)
    }

    @OptIn(ExperimentalTestApi::class)
    @Test
    fun `resuming with new deep link navigates to new detail and back returns to inbox`() {
        var deepLinkId by mutableStateOf<Long?>(1L)
        composeRule.setContent {
            TingTheme {
                TingAppRoot(
                    alertDao = db.alertDao(),
                    configRepository = configRepo,
                    firebaseInitializer = initializer,
                    notificationPresenter = presenter,
                    deepLinkAlertId = deepLinkId,
                    onDeepLinkConsumed = { deepLinkId = null }
                )
            }
        }

        composeRule.waitUntilExactlyOneExists(hasText("Gatus Down"), timeoutMillis = 5_000)

        // Simulate onNewIntent with another alert ID while Detail 1 is open
        composeRule.runOnIdle {
            deepLinkId = 2L
        }

        composeRule.waitUntilExactlyOneExists(hasText("Cron Complete"), timeoutMillis = 5_000)
        composeRule.onNodeWithText("Nightly sync ok").assertIsDisplayed()

        // Back should return directly to Inbox, not Detail 1
        composeRule.onNodeWithTag("detail_back_button").performClick()
        composeRule.waitUntilExactlyOneExists(hasTestTag("alerts_list"), timeoutMillis = 5_000)
        composeRule.onNodeWithText("Gatus Down").assertIsDisplayed()
    }

    @OptIn(ExperimentalTestApi::class)
    @Test
    fun `deep link to missing alert id falls back silently to inbox`() {
        var deepLinkId by mutableStateOf<Long?>(999L)
        composeRule.setContent {
            TingTheme {
                TingAppRoot(
                    alertDao = db.alertDao(),
                    configRepository = configRepo,
                    firebaseInitializer = initializer,
                    notificationPresenter = presenter,
                    deepLinkAlertId = deepLinkId,
                    onDeepLinkConsumed = { deepLinkId = null }
                )
            }
        }

        composeRule.waitUntilExactlyOneExists(hasTestTag("alerts_list"), timeoutMillis = 5_000)
        composeRule.onNodeWithText("Gatus Down").assertIsDisplayed()
        composeRule.onNodeWithTag("detail_body").assertDoesNotExist()
        composeRule.onNodeWithText("Alert not found").assertDoesNotExist()
    }

    @OptIn(ExperimentalTestApi::class)
    @Test
    fun `settings displays active project id topic and subscription status with retry on failure`() {
        initializer.state.value = TopicSubscriptionState.SUBSCRIBED
        composeRule.setContent {
            TingTheme {
                TingAppRoot(
                    alertDao = db.alertDao(),
                    configRepository = configRepo,
                    firebaseInitializer = initializer
                )
            }
        }

        composeRule.waitUntilExactlyOneExists(hasTestTag("settings_button"), timeoutMillis = 5_000)
        composeRule.onNodeWithTag("settings_button").performClick()

        composeRule.waitUntilExactlyOneExists(hasTestTag("settings_project_id"), timeoutMillis = 5_000)
        composeRule.onNodeWithText("Project ID: proj-1").assertIsDisplayed()
        composeRule.onNodeWithText("Topic: alerts").assertIsDisplayed()
        composeRule.onNodeWithTag("settings_topic_status").assertIsDisplayed()
        composeRule.onNodeWithText("Topic status: Subscribed").assertIsDisplayed()

        initializer.state.value = TopicSubscriptionState.FAILED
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
                    alertDao = db.alertDao(),
                    configRepository = configRepo,
                    firebaseInitializer = initializer,
                    notificationPresenter = presenter
                )
            }
        }

        composeRule.waitUntilExactlyOneExists(hasTestTag("settings_button"), timeoutMillis = 5_000)
        composeRule.onNodeWithTag("settings_button").performClick()
        composeRule.waitUntilExactlyOneExists(hasTestTag("settings_toggle_manual_entry_button"), timeoutMillis = 5_000)
        composeRule.onNodeWithTag("settings_toggle_manual_entry_button").performClick()

        composeRule.onNodeWithText("Project ID").performTextReplacement("proj-2")
        composeRule.onNodeWithTag("settings_save_manual_button").performClick()

        composeRule.waitUntilExactlyOneExists(hasTestTag("swap_keep_alerts_button"), timeoutMillis = 5_000)
        composeRule.onNodeWithTag("swap_clear_alerts_button").assertIsDisplayed()
        assertEquals(1, initializer.reinitCalls)
        assertEquals("proj-2", configRepo.load()?.projectId)

        composeRule.onNodeWithTag("swap_keep_alerts_button").performClick()
        composeRule.waitUntilDoesNotExist(hasTestTag("swap_keep_alerts_button"), timeoutMillis = 5_000)
        composeRule.onNodeWithText("Project ID: proj-2").assertIsDisplayed()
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
                    alertDao = db.alertDao(),
                    configRepository = configRepo,
                    firebaseInitializer = initializer,
                    notificationPresenter = presenter
                )
            }
        }

        composeRule.waitUntilExactlyOneExists(hasTestTag("settings_button"), timeoutMillis = 5_000)
        composeRule.onNodeWithTag("settings_button").performClick()
        composeRule.waitUntilExactlyOneExists(hasTestTag("settings_toggle_manual_entry_button"), timeoutMillis = 5_000)
        composeRule.onNodeWithTag("settings_toggle_manual_entry_button").performClick()

        composeRule.onNodeWithText("Project ID").performTextReplacement("proj-3")
        composeRule.onNodeWithTag("settings_save_manual_button").performClick()

        composeRule.waitUntilExactlyOneExists(hasTestTag("swap_clear_alerts_button"), timeoutMillis = 5_000)
        composeRule.onNodeWithTag("swap_clear_alerts_button").performClick()

        composeRule.waitUntilDoesNotExist(hasTestTag("swap_clear_alerts_button"), timeoutMillis = 5_000)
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
                    alertDao = db.alertDao(),
                    configRepository = configRepo,
                    firebaseInitializer = initializer
                )
            }
        }

        composeRule.waitUntilExactlyOneExists(hasTestTag("settings_button"), timeoutMillis = 5_000)
        composeRule.onNodeWithTag("settings_button").performClick()
        composeRule.waitUntilExactlyOneExists(
            hasTestTag("settings_notification_channels_button"),
            timeoutMillis = 5_000
        )
        composeRule.onNodeWithTag("settings_notification_channels_button").performClick()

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
                    alertDao = db.alertDao(),
                    configRepository = configRepo,
                    firebaseInitializer = initializer,
                    notificationPresenter = presenter
                )
            }
        }

        composeRule.waitUntilExactlyOneExists(hasTestTag("settings_button"), timeoutMillis = 5_000)
        composeRule.onNodeWithTag("settings_button").performClick()
        composeRule.waitUntilExactlyOneExists(
            hasTestTag("settings_clear_inbox_button"),
            timeoutMillis = 5_000
        )

        // Cancel leaves alerts and tray intact
        composeRule.onNodeWithTag("settings_clear_inbox_button").performClick()
        composeRule.waitUntilExactlyOneExists(
            hasTestTag("settings_cancel_clear_inbox_button"),
            timeoutMillis = 5_000
        )
        composeRule.onNodeWithTag("settings_cancel_clear_inbox_button").performClick()
        composeRule.waitUntilDoesNotExist(
            hasTestTag("settings_cancel_clear_inbox_button"),
            timeoutMillis = 5_000
        )
        assertEquals(0, presenter.cancelAllCalls)

        // Confirm clears stored alerts and OS tray notifications
        composeRule.onNodeWithTag("settings_clear_inbox_button").performClick()
        composeRule.waitUntilExactlyOneExists(
            hasTestTag("settings_confirm_clear_inbox_button"),
            timeoutMillis = 5_000
        )
        composeRule.onNodeWithTag("settings_confirm_clear_inbox_button").performClick()
        composeRule.waitUntilDoesNotExist(
            hasTestTag("settings_confirm_clear_inbox_button"),
            timeoutMillis = 5_000
        )
        assertEquals(1, presenter.cancelAllCalls)

        composeRule.onNodeWithTag("settings_back_button").performClick()
        composeRule.waitUntilExactlyOneExists(hasTestTag("empty_inbox"), timeoutMillis = 5_000)
        composeRule.onNodeWithTag("empty_inbox").assertIsDisplayed()
    }

    @OptIn(ExperimentalTestApi::class)
    @Test
    fun `compact row shows link icon only when url is present and relative timestamp`() {
        composeRule.setContent {
            TingTheme {
                TingAppRoot(
                    alertDao = db.alertDao(),
                    configRepository = configRepo,
                    firebaseInitializer = initializer
                )
            }
        }

        composeRule.waitUntilExactlyOneExists(hasText("Gatus Down"), timeoutMillis = 5_000)
        composeRule.onNodeWithTag("alert_link_icon_1").assertIsDisplayed()
        composeRule.onAllNodesWithTag("alert_link_icon_2").assertCountEquals(0)
        composeRule.onNodeWithTag("alert_timestamp_1").assertIsDisplayed()
    }

    @OptIn(ExperimentalTestApi::class)
    @Test
    fun `hides source filter chips when no alerts have a source`() {
        runBlocking {
            db.alertDao().deleteAll()
            db.alertDao().insert(
                AlertEntity(
                    title = "Sourceless Alert",
                    body = "Body",
                    priority = "normal",
                    source = "",
                    url = "",
                    receivedAtEpochMs = 3_000L
                )
            )
        }

        composeRule.setContent {
            TingTheme {
                TingAppRoot(
                    alertDao = db.alertDao(),
                    configRepository = configRepo,
                    firebaseInitializer = initializer
                )
            }
        }

        composeRule.waitUntilExactlyOneExists(hasText("Sourceless Alert"), timeoutMillis = 5_000)
        composeRule.onAllNodesWithTag("source_chip_all").assertCountEquals(0)
    }

    @OptIn(ExperimentalTestApi::class)
    @Test
    fun `shows tailored empty states for no alerts yet and no alerts for selected source`() {
        composeRule.setContent {
            TingTheme {
                TingAppRoot(
                    alertDao = db.alertDao(),
                    configRepository = configRepo,
                    firebaseInitializer = initializer
                )
            }
        }

        // Filter to gatus, then delete the only gatus alert -> filtered empty state
        composeRule.waitUntilExactlyOneExists(hasText("Gatus Down"), timeoutMillis = 5_000)
        composeRule.onNodeWithTag("source_chip_gatus").performClick()
        composeRule.waitUntilDoesNotExist(hasText("Cron Complete"), timeoutMillis = 5_000)
        runBlocking { db.alertDao().deleteById(1L) }

        composeRule.waitUntilExactlyOneExists(hasTestTag("empty_filtered_inbox"), timeoutMillis = 5_000)
        composeRule.onNodeWithText("No alerts for gatus", substring = true).assertIsDisplayed()
        composeRule.onNodeWithTag("empty_state_clear_filter_button").performClick()

        // Back to All -> Cron Complete is visible; clear all -> global empty state with test POST prompt
        composeRule.waitUntilExactlyOneExists(hasText("Cron Complete"), timeoutMillis = 5_000)
        composeRule.onNodeWithTag("inbox_overflow_button").performClick()
        composeRule.onNodeWithTag("clear_all_button").performClick()
        composeRule.onNodeWithTag("confirm_clear_all_button").performClick()

        composeRule.waitUntilExactlyOneExists(hasTestTag("empty_inbox"), timeoutMillis = 5_000)
        composeRule.onNodeWithText("POST", substring = true).assertIsDisplayed()
    }

    @OptIn(ExperimentalTestApi::class)
    @Test
    fun `swipe to delete removes alert immediately and undo snackbar restores it`() {
        composeRule.setContent {
            TingTheme {
                TingAppRoot(
                    alertDao = db.alertDao(),
                    configRepository = configRepo,
                    firebaseInitializer = initializer,
                    notificationPresenter = presenter
                )
            }
        }

        composeRule.waitUntilExactlyOneExists(hasText("Gatus Down"), timeoutMillis = 5_000)
        composeRule.onNodeWithTag("alert_item_1").performTouchInput { swipeLeft() }

        composeRule.waitUntilDoesNotExist(hasText("Gatus Down"), timeoutMillis = 5_000)
        assertTrue(presenter.cancelledIds.contains(1L))

        composeRule.waitUntilExactlyOneExists(hasText("Undo"), timeoutMillis = 5_000)
        composeRule.onNodeWithText("Undo").performClick()

        composeRule.waitUntilExactlyOneExists(hasText("Gatus Down"), timeoutMillis = 5_000)
        composeRule.onNodeWithText("Gatus Down").assertIsDisplayed()
    }

    @OptIn(ExperimentalTestApi::class)
    @Test
    fun `preserves scroll position and shows jump to newest pill when new alert arrives while scrolled`() {
        runBlocking {
            db.alertDao().deleteAll()
            for (i in 1..25) {
                db.alertDao().insert(
                    AlertEntity(
                        title = "Alert $i",
                        body = "Body $i",
                        priority = "normal",
                        source = "gatus",
                        url = "",
                        receivedAtEpochMs = i * 1_000L
                    )
                )
            }
        }

        composeRule.setContent {
            TingTheme {
                TingAppRoot(
                    alertDao = db.alertDao(),
                    configRepository = configRepo,
                    firebaseInitializer = initializer
                )
            }
        }

        composeRule.waitUntilExactlyOneExists(hasText("Alert 25"), timeoutMillis = 5_000)
        composeRule.onNodeWithTag("alerts_list").performScrollToIndex(15)
        composeRule.waitUntilDoesNotExist(hasText("Alert 25"), timeoutMillis = 5_000)

        // Insert a brand-new alert at the top while scrolled down
        runBlocking {
            db.alertDao().insert(
                AlertEntity(
                    title = "Alert 26 Newest",
                    body = "Just arrived",
                    priority = "high",
                    source = "gatus",
                    url = "",
                    receivedAtEpochMs = 26_000L
                )
            )
        }

        composeRule.waitUntilExactlyOneExists(hasTestTag("jump_to_newest_pill"), timeoutMillis = 5_000)
        composeRule.onNodeWithTag("jump_to_newest_pill").assertIsDisplayed()
        // Scroll position was preserved so newest alert is not yet visible
        composeRule.onAllNodesWithTag("alert_item_26").assertCountEquals(0)

        composeRule.onNodeWithTag("jump_to_newest_pill").performClick()
        composeRule.waitUntilExactlyOneExists(hasText("Alert 26 Newest"), timeoutMillis = 5_000)
        composeRule.waitUntilDoesNotExist(hasTestTag("jump_to_newest_pill"), timeoutMillis = 5_000)
    }

    @OptIn(ExperimentalTestApi::class)
    @Test
    fun `deleting top alert while scrolled down does not show jump to newest pill`() {
        var topAlertId = 0L
        runBlocking {
            db.alertDao().deleteAll()
            for (i in 1..25) {
                val id = db.alertDao().insert(
                    AlertEntity(
                        title = "Alert $i",
                        body = "Body $i",
                        priority = "normal",
                        source = "gatus",
                        url = "",
                        receivedAtEpochMs = i * 1_000L
                    )
                )
                if (i == 25) {
                    topAlertId = id
                }
            }
        }

        composeRule.setContent {
            TingTheme {
                TingAppRoot(
                    alertDao = db.alertDao(),
                    configRepository = configRepo,
                    firebaseInitializer = initializer
                )
            }
        }

        composeRule.waitUntilExactlyOneExists(hasText("Alert 25"), timeoutMillis = 5_000)
        composeRule.onNodeWithTag("alerts_list").performScrollToIndex(15)
        composeRule.waitUntilDoesNotExist(hasText("Alert 25"), timeoutMillis = 5_000)

        runBlocking {
            db.alertDao().deleteById(topAlertId)
        }
        composeRule.waitForIdle()

        composeRule.onAllNodesWithTag("jump_to_newest_pill").assertCountEquals(0)
    }

    private fun SemanticsNodeInteraction.assertMonospaceFont() {
        val results = mutableListOf<TextLayoutResult>()
        val action = fetchSemanticsNode().config[SemanticsActions.GetTextLayoutResult].action
        requireNotNull(action) { "Node does not expose GetTextLayoutResult" }
        action.invoke(results)
        assertEquals(FontFamily.Monospace, results.first().layoutInput.style.fontFamily)
    }

    @OptIn(ExperimentalTestApi::class)
    @Test
    fun `tracks unread count marks read on detail open and supports mark all read with tray sync`() {
        composeRule.setContent {
            TingTheme {
                TingAppRoot(
                    alertDao = db.alertDao(),
                    configRepository = configRepo,
                    firebaseInitializer = initializer,
                    notificationPresenter = presenter
                )
            }
        }

        // Both seeded alerts start unread
        composeRule.waitUntilExactlyOneExists(hasTestTag("unread_count_pill"), timeoutMillis = 5_000)
        composeRule.onNodeWithTag("unread_count_pill").assertIsDisplayed()
        composeRule.onNodeWithText("2").assertIsDisplayed()
        composeRule.onNodeWithTag("unread_dot_1").assertIsDisplayed()
        composeRule.onNodeWithTag("unread_dot_2").assertIsDisplayed()

        // Opening Alert 1 marks it read and cancels its OS tray notification
        composeRule.onNodeWithText("Gatus Down").performClick()
        composeRule.waitUntilExactlyOneExists(hasTestTag("detail_body"), timeoutMillis = 5_000)
        composeRule.waitUntil(timeoutMillis = 5_000) { presenter.cancelledIds.contains(1L) }
        composeRule.onNodeWithTag("detail_back_button").performClick()

        composeRule.waitUntilDoesNotExist(hasTestTag("unread_dot_1"), timeoutMillis = 5_000)
        composeRule.onNodeWithTag("unread_dot_2").assertIsDisplayed()
        composeRule.onNodeWithText("1").assertIsDisplayed()

        // Mark all read clears remaining unread state and cancels all OS tray notifications
        composeRule.onNodeWithTag("mark_all_read_button").performClick()
        composeRule.waitUntilDoesNotExist(hasTestTag("unread_count_pill"), timeoutMillis = 5_000)
        composeRule.waitUntilDoesNotExist(hasTestTag("unread_dot_2"), timeoutMillis = 5_000)
        assertEquals(1, presenter.cancelAllCalls)
    }

    @OptIn(ExperimentalTestApi::class)
    @Test
    fun `cancels tray notification on detail delete and cancels all on clear all`() {
        composeRule.setContent {
            TingTheme {
                TingAppRoot(
                    alertDao = db.alertDao(),
                    configRepository = configRepo,
                    firebaseInitializer = initializer,
                    notificationPresenter = presenter
                )
            }
        }

        composeRule.waitUntilExactlyOneExists(hasText("Gatus Down"), timeoutMillis = 5_000)
        composeRule.onNodeWithText("Gatus Down").performClick()
        composeRule.waitUntilExactlyOneExists(hasTestTag("detail_delete_button"), timeoutMillis = 5_000)
        composeRule.onNodeWithTag("detail_delete_button").performClick()

        composeRule.waitUntilDoesNotExist(hasText("Gatus Down"), timeoutMillis = 5_000)
        assertEquals(true, presenter.cancelledIds.contains(1L))

        composeRule.onNodeWithTag("inbox_overflow_button").performClick()
        composeRule.onNodeWithTag("clear_all_button").performClick()
        composeRule.onNodeWithTag("confirm_clear_all_button").performClick()
        composeRule.waitUntilExactlyOneExists(hasTestTag("empty_inbox"), timeoutMillis = 5_000)
        assertEquals(1, presenter.cancelAllCalls)
    }

    @Test
    fun `first launch without config opens onboarding with hint and actions`() {
        configRepo.clear()
        composeRule.setContent {
            TingTheme {
                TingAppRoot(
                    alertDao = db.alertDao(),
                    configRepository = configRepo,
                    firebaseInitializer = initializer
                )
            }
        }

        composeRule.onNodeWithText("Bring Your Own Firebase").assertIsDisplayed()
        composeRule.onNodeWithText("work.miron.ting", substring = true).assertIsDisplayed()
        composeRule.onNodeWithText("SHA-1", substring = true).assertIsDisplayed()
        composeRule.onNodeWithTag("import_google_services_button").assertIsDisplayed()
        composeRule.onNodeWithTag("toggle_manual_entry_button").assertIsDisplayed()
        composeRule.onNodeWithText("Enter manually").assertIsDisplayed()
    }

    @OptIn(ExperimentalTestApi::class)
    @Test
    fun `onboarding manual entry validates required fields and requests permission before inbox`() {
        configRepo.clear()
        var permissionRequested = false
        composeRule.setContent {
            TingTheme {
                TingAppRoot(
                    alertDao = db.alertDao(),
                    configRepository = configRepo,
                    firebaseInitializer = initializer,
                    hasNotificationPermission = false,
                    onRequestNotificationPermission = { permissionRequested = true }
                )
            }
        }

        composeRule.onNodeWithTag("toggle_manual_entry_button").performClick()
        composeRule.onNodeWithTag("save_manual_config_button").performClick()
        composeRule.onNodeWithTag("onboarding_error").assertIsDisplayed()
        composeRule.onNodeWithText("All Firebase fields are required.").assertIsDisplayed()

        composeRule.onNodeWithText("Project ID").performTextInput("homelab-proj")
        composeRule.onNodeWithText("Application ID (mobilesdk_app_id)").performTextInput("1:999:android:abc")
        composeRule.onNodeWithText("API Key (current_key)").performTextInput("AIzaSyValidKey")
        composeRule.onNodeWithText("GCM Sender ID (project_number)").performTextInput("999")
        composeRule.onNodeWithTag("save_manual_config_button").performClick()

        composeRule.waitUntilExactlyOneExists(hasText("Gatus Down"), timeoutMillis = 5_000)
        assertTrue(permissionRequested)
        assertEquals(1, initializer.reinitCalls)
        assertEquals("homelab-proj", configRepo.load()?.projectId)
    }

    @OptIn(ExperimentalTestApi::class)
    @Test
    fun `onboarding import validates package name and enters inbox on valid json`() {
        configRepo.clear()
        val context = ApplicationProvider.getApplicationContext<Context>()
        val tempFile = File.createTempFile("google-services", ".json", context.cacheDir)
        tempFile.deleteOnExit()
        tempFile.writeText(
            """
            {
              "project_info": { "project_number": "123", "project_id": "wrong-proj" },
              "client": [{
                "client_info": {
                  "mobilesdk_app_id": "1:123:android:wrong",
                  "android_client_info": { "package_name": "com.example.wrong" }
                },
                "api_key": [{ "current_key": "key" }]
              }]
            }
            """.trimIndent()
        )
        val registryOwner = object : ActivityResultRegistryOwner {
            override val activityResultRegistry = object : ActivityResultRegistry() {
                override fun <I, O> onLaunch(
                    requestCode: Int,
                    contract: ActivityResultContract<I, O>,
                    input: I,
                    options: ActivityOptionsCompat?
                ) {
                    dispatchResult(requestCode, Uri.fromFile(tempFile))
                }
            }
        }
        var permissionRequested = false

        composeRule.setContent {
            CompositionLocalProvider(LocalActivityResultRegistryOwner provides registryOwner) {
                TingTheme {
                    TingAppRoot(
                        alertDao = db.alertDao(),
                        configRepository = configRepo,
                        firebaseInitializer = initializer,
                        hasNotificationPermission = false,
                        onRequestNotificationPermission = { permissionRequested = true }
                    )
                }
            }
        }

        composeRule.onNodeWithTag("import_google_services_button").performClick()
        composeRule.onNodeWithTag("onboarding_error").assertIsDisplayed()
        composeRule.onNodeWithText("No client entry found for package 'work.miron.ting'", substring = true)
            .assertIsDisplayed()

        tempFile.writeText(
            """
            {
              "project_info": { "project_number": "123456", "project_id": "my-homelab-ting" },
              "client": [{
                "client_info": {
                  "mobilesdk_app_id": "1:123456:android:abcdef",
                  "android_client_info": { "package_name": "work.miron.ting" }
                },
                "api_key": [{ "current_key": "AIzaSyValid" }]
              }]
            }
            """.trimIndent()
        )

        composeRule.onNodeWithTag("import_google_services_button").performClick()
        composeRule.waitUntilExactlyOneExists(hasText("Gatus Down"), timeoutMillis = 5_000)
        assertTrue(permissionRequested)
        assertEquals(1, initializer.reinitCalls)
        assertEquals("my-homelab-ting", configRepo.load()?.projectId)
    }

    @OptIn(ExperimentalTestApi::class)
    @Test
    fun `denying permission and failing subscription still opens inbox with recovery banners`() {
        configRepo.clear()
        initializer.state.value = TopicSubscriptionState.FAILED
        var permissionRequestCount = 0

        composeRule.setContent {
            TingTheme {
                TingAppRoot(
                    alertDao = db.alertDao(),
                    configRepository = configRepo,
                    firebaseInitializer = initializer,
                    hasNotificationPermission = false,
                    onRequestNotificationPermission = { permissionRequestCount++ }
                )
            }
        }

        composeRule.onNodeWithTag("toggle_manual_entry_button").performClick()
        composeRule.onNodeWithText("Project ID").performTextInput("homelab-proj")
        composeRule.onNodeWithText("Application ID (mobilesdk_app_id)").performTextInput("1:999:android:abc")
        composeRule.onNodeWithText("API Key (current_key)").performTextInput("AIzaSyValidKey")
        composeRule.onNodeWithText("GCM Sender ID (project_number)").performTextInput("999")
        composeRule.onNodeWithTag("save_manual_config_button").performClick()

        composeRule.waitUntilExactlyOneExists(hasTestTag("permission_warning_banner"), timeoutMillis = 5_000)
        composeRule.onNodeWithTag("subscription_warning_banner").assertIsDisplayed()
        assertEquals(1, permissionRequestCount)

        composeRule.onNodeWithText("Grant permission").performClick()
        assertEquals(2, permissionRequestCount)

        composeRule.onNodeWithText("Retry subscribe").performClick()
        assertEquals(1, initializer.retryCalls)
    }

    @OptIn(ExperimentalTestApi::class)
    @Test
    fun `detail screen displays priority source exact and relative timestamp full title and hides open url when blank`() {
        val fiveMinutesAgo = System.currentTimeMillis() - 5 * 60_000L
        val insertedId = runBlocking {
            db.alertDao().insert(
                AlertEntity(
                    title = "Backup Disk Almost Full on Proxmox Node",
                    body = "Pool tank reached 91% capacity",
                    priority = "normal",
                    source = "proxmox",
                    url = "",
                    receivedAtEpochMs = fiveMinutesAgo
                )
            )
        }

        composeRule.setContent {
            TingTheme {
                TingAppRoot(
                    alertDao = db.alertDao(),
                    configRepository = configRepo,
                    firebaseInitializer = initializer
                )
            }
        }

        composeRule.waitUntilExactlyOneExists(hasText("Backup Disk Almost Full on Proxmox Node"), timeoutMillis = 5_000)
        composeRule.onNodeWithTag("alert_item_$insertedId").performClick()

        composeRule.waitUntilExactlyOneExists(hasTestTag("detail_body"), timeoutMillis = 5_000)
        composeRule.onNodeWithTag("detail_title").assertIsDisplayed()
        composeRule.onNodeWithText("Backup Disk Almost Full on Proxmox Node").assertIsDisplayed()
        composeRule.onNodeWithTag("detail_priority_badge").assertIsDisplayed()
        composeRule.onNodeWithText("NORMAL").assertIsDisplayed()
        composeRule.onNodeWithTag("detail_source").assertMonospaceFont()
        composeRule.onNodeWithText("Source: proxmox").assertIsDisplayed()
        composeRule.onNodeWithTag("detail_timestamp").assertMonospaceFont()
        composeRule.onNodeWithTag("detail_relative_timestamp").assertMonospaceFont()
        composeRule.onNodeWithText("5m ago", substring = true).assertIsDisplayed()
        composeRule.onNodeWithText("Pool tank reached 91% capacity").assertIsDisplayed()
        composeRule.onNodeWithTag("detail_open_url_button").assertDoesNotExist()
    }

    @OptIn(ExperimentalTestApi::class)
    @Test
    fun `detail top bar copy share and delete actions work and delete returns to inbox`() {
        val context = ApplicationProvider.getApplicationContext<Application>()
        composeRule.setContent {
            TingTheme {
                TingAppRoot(
                    alertDao = db.alertDao(),
                    configRepository = configRepo,
                    firebaseInitializer = initializer,
                    notificationPresenter = presenter
                )
            }
        }

        composeRule.waitUntilExactlyOneExists(hasText("Gatus Down"), timeoutMillis = 5_000)
        composeRule.onNodeWithText("Gatus Down").performClick()
        composeRule.waitUntilExactlyOneExists(hasTestTag("detail_copy_button"), timeoutMillis = 5_000)

        // Copy alert to clipboard
        composeRule.onNodeWithTag("detail_copy_button").performClick()
        val clipboard = context.getSystemService(ClipboardManager::class.java)
        val copied = clipboard.primaryClip?.getItemAt(0)?.text?.toString().orEmpty()
        assertTrue(copied.contains("Gatus Down"))
        assertTrue(copied.contains("Service unreachable"))
        assertTrue(copied.contains("https://gatus.miron.work"))

        // Share alert via ACTION_SEND chooser
        composeRule.onNodeWithTag("detail_share_button").performClick()
        val startedIntent = Shadows.shadowOf(context).nextStartedActivity
        assertEquals(Intent.ACTION_CHOOSER, startedIntent?.action)
        val shareIntent = startedIntent?.let {
            IntentCompat.getParcelableExtra(it, Intent.EXTRA_INTENT, Intent::class.java)
        }
        assertEquals(Intent.ACTION_SEND, shareIntent?.action)
        assertTrue(shareIntent?.getStringExtra(Intent.EXTRA_TEXT)?.contains("Gatus Down") == true)

        // Delete alert returns to Inbox
        composeRule.onNodeWithTag("detail_delete_button").performClick()
        composeRule.waitUntilExactlyOneExists(hasTestTag("alerts_list"), timeoutMillis = 5_000)
        composeRule.onNodeWithText("Gatus Down").assertDoesNotExist()
    }

    @OptIn(ExperimentalTestApi::class)
    @Test
    fun `deep link navigates directly to detail and back returns to inbox`() {
        var deepLinkId by mutableStateOf<Long?>(1L)
        composeRule.setContent {
            TingTheme {
                TingAppRoot(
                    alertDao = db.alertDao(),
                    configRepository = configRepo,
                    firebaseInitializer = initializer,
                    notificationPresenter = presenter,
                    deepLinkAlertId = deepLinkId,
                    onDeepLinkConsumed = { deepLinkId = null }
                )
            }
        }

        composeRule.waitUntilExactlyOneExists(hasTestTag("detail_body"), timeoutMillis = 5_000)
        composeRule.onNodeWithText("Gatus Down").assertIsDisplayed()
        composeRule.onNodeWithText("Service unreachable").assertIsDisplayed()
        composeRule.waitUntil(timeoutMillis = 5_000) { presenter.cancelledIds.contains(1L) }

        composeRule.onNodeWithTag("detail_back_button").performClick()
        composeRule.waitUntilExactlyOneExists(hasTestTag("alerts_list"), timeoutMillis = 5_000)
        composeRule.waitUntilDoesNotExist(hasTestTag("unread_dot_1"), timeoutMillis = 5_000)
    }

    @OptIn(ExperimentalTestApi::class)
    @Test
    fun `resuming with new deep link navigates to new detail and back returns to inbox`() {
        var deepLinkId by mutableStateOf<Long?>(1L)
        composeRule.setContent {
            TingTheme {
                TingAppRoot(
                    alertDao = db.alertDao(),
                    configRepository = configRepo,
                    firebaseInitializer = initializer,
                    notificationPresenter = presenter,
                    deepLinkAlertId = deepLinkId,
                    onDeepLinkConsumed = { deepLinkId = null }
                )
            }
        }

        composeRule.waitUntilExactlyOneExists(hasText("Gatus Down"), timeoutMillis = 5_000)

        // Simulate onNewIntent with another alert ID while Detail 1 is open
        composeRule.runOnIdle {
            deepLinkId = 2L
        }

        composeRule.waitUntilExactlyOneExists(hasText("Cron Complete"), timeoutMillis = 5_000)
        composeRule.onNodeWithText("Nightly sync ok").assertIsDisplayed()

        // Back should return directly to Inbox, not Detail 1
        composeRule.onNodeWithTag("detail_back_button").performClick()
        composeRule.waitUntilExactlyOneExists(hasTestTag("alerts_list"), timeoutMillis = 5_000)
        composeRule.onNodeWithText("Gatus Down").assertIsDisplayed()
    }

    @OptIn(ExperimentalTestApi::class)
    @Test
    fun `deep link to missing alert id falls back silently to inbox`() {
        var deepLinkId by mutableStateOf<Long?>(999L)
        composeRule.setContent {
            TingTheme {
                TingAppRoot(
                    alertDao = db.alertDao(),
                    configRepository = configRepo,
                    firebaseInitializer = initializer,
                    notificationPresenter = presenter,
                    deepLinkAlertId = deepLinkId,
                    onDeepLinkConsumed = { deepLinkId = null }
                )
            }
        }

        composeRule.waitUntilExactlyOneExists(hasTestTag("alerts_list"), timeoutMillis = 5_000)
        composeRule.onNodeWithText("Gatus Down").assertIsDisplayed()
        composeRule.onNodeWithTag("detail_body").assertDoesNotExist()
        composeRule.onNodeWithText("Alert not found").assertDoesNotExist()
    }

    @OptIn(ExperimentalTestApi::class)
    @Test
    fun `settings displays active project id topic and subscription status with retry on failure`() {
        initializer.state.value = TopicSubscriptionState.SUBSCRIBED
        composeRule.setContent {
            TingTheme {
                TingAppRoot(
                    alertDao = db.alertDao(),
                    configRepository = configRepo,
                    firebaseInitializer = initializer
                )
            }
        }

        composeRule.waitUntilExactlyOneExists(hasTestTag("settings_button"), timeoutMillis = 5_000)
        composeRule.onNodeWithTag("settings_button").performClick()

        composeRule.waitUntilExactlyOneExists(hasTestTag("settings_project_id"), timeoutMillis = 5_000)
        composeRule.onNodeWithText("Project ID: proj-1").assertIsDisplayed()
        composeRule.onNodeWithText("Topic: alerts").assertIsDisplayed()
        composeRule.onNodeWithTag("settings_topic_status").assertIsDisplayed()
        composeRule.onNodeWithText("Topic status: Subscribed").assertIsDisplayed()

        initializer.state.value = TopicSubscriptionState.FAILED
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
                    alertDao = db.alertDao(),
                    configRepository = configRepo,
                    firebaseInitializer = initializer,
                    notificationPresenter = presenter
                )
            }
        }

        composeRule.waitUntilExactlyOneExists(hasTestTag("settings_button"), timeoutMillis = 5_000)
        composeRule.onNodeWithTag("settings_button").performClick()
        composeRule.waitUntilExactlyOneExists(hasTestTag("settings_toggle_manual_entry_button"), timeoutMillis = 5_000)
        composeRule.onNodeWithTag("settings_toggle_manual_entry_button").performClick()

        composeRule.onNodeWithText("Project ID").performTextReplacement("proj-2")
        composeRule.onNodeWithTag("settings_save_manual_button").performClick()

        composeRule.waitUntilExactlyOneExists(hasTestTag("swap_keep_alerts_button"), timeoutMillis = 5_000)
        composeRule.onNodeWithTag("swap_clear_alerts_button").assertIsDisplayed()
        assertEquals(1, initializer.reinitCalls)
        assertEquals("proj-2", configRepo.load()?.projectId)

        composeRule.onNodeWithTag("swap_keep_alerts_button").performClick()
        composeRule.waitUntilDoesNotExist(hasTestTag("swap_keep_alerts_button"), timeoutMillis = 5_000)
        composeRule.onNodeWithText("Project ID: proj-2").assertIsDisplayed()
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
                    alertDao = db.alertDao(),
                    configRepository = configRepo,
                    firebaseInitializer = initializer,
                    notificationPresenter = presenter
                )
            }
        }

        composeRule.waitUntilExactlyOneExists(hasTestTag("settings_button"), timeoutMillis = 5_000)
        composeRule.onNodeWithTag("settings_button").performClick()
        composeRule.waitUntilExactlyOneExists(hasTestTag("settings_toggle_manual_entry_button"), timeoutMillis = 5_000)
        composeRule.onNodeWithTag("settings_toggle_manual_entry_button").performClick()

        composeRule.onNodeWithText("Project ID").performTextReplacement("proj-3")
        composeRule.onNodeWithTag("settings_save_manual_button").performClick()

        composeRule.waitUntilExactlyOneExists(hasTestTag("swap_clear_alerts_button"), timeoutMillis = 5_000)
        composeRule.onNodeWithTag("swap_clear_alerts_button").performClick()

        composeRule.waitUntilDoesNotExist(hasTestTag("swap_clear_alerts_button"), timeoutMillis = 5_000)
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
                    alertDao = db.alertDao(),
                    configRepository = configRepo,
                    firebaseInitializer = initializer
                )
            }
        }

        composeRule.waitUntilExactlyOneExists(hasTestTag("settings_button"), timeoutMillis = 5_000)
        composeRule.onNodeWithTag("settings_button").performClick()
        composeRule.waitUntilExactlyOneExists(
            hasTestTag("settings_notification_channels_button"),
            timeoutMillis = 5_000
        )
        composeRule.onNodeWithTag("settings_notification_channels_button").performClick()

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
                    alertDao = db.alertDao(),
                    configRepository = configRepo,
                    firebaseInitializer = initializer,
                    notificationPresenter = presenter
                )
            }
        }

        composeRule.waitUntilExactlyOneExists(hasTestTag("settings_button"), timeoutMillis = 5_000)
        composeRule.onNodeWithTag("settings_button").performClick()
        composeRule.waitUntilExactlyOneExists(
            hasTestTag("settings_clear_inbox_button"),
            timeoutMillis = 5_000
        )

        // Cancel leaves alerts and tray intact
        composeRule.onNodeWithTag("settings_clear_inbox_button").performClick()
        composeRule.waitUntilExactlyOneExists(
            hasTestTag("settings_cancel_clear_inbox_button"),
            timeoutMillis = 5_000
        )
        composeRule.onNodeWithTag("settings_cancel_clear_inbox_button").performClick()
        composeRule.waitUntilDoesNotExist(
            hasTestTag("settings_cancel_clear_inbox_button"),
            timeoutMillis = 5_000
        )
        assertEquals(0, presenter.cancelAllCalls)

        // Confirm clears stored alerts and OS tray notifications
        composeRule.onNodeWithTag("settings_clear_inbox_button").performClick()
        composeRule.waitUntilExactlyOneExists(
            hasTestTag("settings_confirm_clear_inbox_button"),
            timeoutMillis = 5_000
        )
        composeRule.onNodeWithTag("settings_confirm_clear_inbox_button").performClick()
        composeRule.waitUntilDoesNotExist(
            hasTestTag("settings_confirm_clear_inbox_button"),
            timeoutMillis = 5_000
        )
        assertEquals(1, presenter.cancelAllCalls)

        composeRule.onNodeWithTag("settings_back_button").performClick()
        composeRule.waitUntilExactlyOneExists(hasTestTag("empty_inbox"), timeoutMillis = 5_000)
        composeRule.onNodeWithTag("empty_inbox").assertIsDisplayed()
    }

    @OptIn(ExperimentalTestApi::class)
    @Test
    fun `compact row shows link icon only when url is present and relative timestamp`() {
        composeRule.setContent {
            TingTheme {
                TingAppRoot(
                    alertDao = db.alertDao(),
                    configRepository = configRepo,
                    firebaseInitializer = initializer
                )
            }
        }

        composeRule.waitUntilExactlyOneExists(hasText("Gatus Down"), timeoutMillis = 5_000)
        composeRule.onNodeWithTag("alert_link_icon_1").assertIsDisplayed()
        composeRule.onAllNodesWithTag("alert_link_icon_2").assertCountEquals(0)
        composeRule.onNodeWithTag("alert_timestamp_1").assertIsDisplayed()
    }

    @OptIn(ExperimentalTestApi::class)
    @Test
    fun `hides source filter chips when no alerts have a source`() {
        runBlocking {
            db.alertDao().deleteAll()
            db.alertDao().insert(
                AlertEntity(
                    title = "Sourceless Alert",
                    body = "Body",
                    priority = "normal",
                    source = "",
                    url = "",
                    receivedAtEpochMs = 3_000L
                )
            )
        }

        composeRule.setContent {
            TingTheme {
                TingAppRoot(
                    alertDao = db.alertDao(),
                    configRepository = configRepo,
                    firebaseInitializer = initializer
                )
            }
        }

        composeRule.waitUntilExactlyOneExists(hasText("Sourceless Alert"), timeoutMillis = 5_000)
        composeRule.onAllNodesWithTag("source_chip_all").assertCountEquals(0)
    }

    @OptIn(ExperimentalTestApi::class)
    @Test
    fun `shows tailored empty states for no alerts yet and no alerts for selected source`() {
        composeRule.setContent {
            TingTheme {
                TingAppRoot(
                    alertDao = db.alertDao(),
                    configRepository = configRepo,
                    firebaseInitializer = initializer
                )
            }
        }

        // Filter to gatus, then delete the only gatus alert -> filtered empty state
        composeRule.waitUntilExactlyOneExists(hasText("Gatus Down"), timeoutMillis = 5_000)
        composeRule.onNodeWithTag("source_chip_gatus").performClick()
        composeRule.waitUntilDoesNotExist(hasText("Cron Complete"), timeoutMillis = 5_000)
        runBlocking { db.alertDao().deleteById(1L) }

        composeRule.waitUntilExactlyOneExists(hasTestTag("empty_filtered_inbox"), timeoutMillis = 5_000)
        composeRule.onNodeWithText("No alerts for gatus", substring = true).assertIsDisplayed()
        composeRule.onNodeWithTag("empty_state_clear_filter_button").performClick()

        // Back to All -> Cron Complete is visible; clear all -> global empty state with test POST prompt
        composeRule.waitUntilExactlyOneExists(hasText("Cron Complete"), timeoutMillis = 5_000)
        composeRule.onNodeWithTag("inbox_overflow_button").performClick()
        composeRule.onNodeWithTag("clear_all_button").performClick()
        composeRule.onNodeWithTag("confirm_clear_all_button").performClick()

        composeRule.waitUntilExactlyOneExists(hasTestTag("empty_inbox"), timeoutMillis = 5_000)
        composeRule.onNodeWithText("POST", substring = true).assertIsDisplayed()
    }

    @OptIn(ExperimentalTestApi::class)
    @Test
    fun `swipe to delete removes alert immediately and undo snackbar restores it`() {
        composeRule.setContent {
            TingTheme {
                TingAppRoot(
                    alertDao = db.alertDao(),
                    configRepository = configRepo,
                    firebaseInitializer = initializer,
                    notificationPresenter = presenter
                )
            }
        }

        composeRule.waitUntilExactlyOneExists(hasText("Gatus Down"), timeoutMillis = 5_000)
        composeRule.onNodeWithTag("alert_item_1").performTouchInput { swipeLeft() }

        composeRule.waitUntilDoesNotExist(hasText("Gatus Down"), timeoutMillis = 5_000)
        assertTrue(presenter.cancelledIds.contains(1L))

        composeRule.waitUntilExactlyOneExists(hasText("Undo"), timeoutMillis = 5_000)
        composeRule.onNodeWithText("Undo").performClick()

        composeRule.waitUntilExactlyOneExists(hasText("Gatus Down"), timeoutMillis = 5_000)
        composeRule.onNodeWithText("Gatus Down").assertIsDisplayed()
    }

    @OptIn(ExperimentalTestApi::class)
    @Test
    fun `preserves scroll position and shows jump to newest pill when new alert arrives while scrolled`() {
        runBlocking {
            db.alertDao().deleteAll()
            for (i in 1..25) {
                db.alertDao().insert(
                    AlertEntity(
                        title = "Alert $i",
                        body = "Body $i",
                        priority = "normal",
                        source = "gatus",
                        url = "",
                        receivedAtEpochMs = i * 1_000L
                    )
                )
            }
        }

        composeRule.setContent {
            TingTheme {
                TingAppRoot(
                    alertDao = db.alertDao(),
                    configRepository = configRepo,
                    firebaseInitializer = initializer
                )
            }
        }

        composeRule.waitUntilExactlyOneExists(hasText("Alert 25"), timeoutMillis = 5_000)
        composeRule.onNodeWithTag("alerts_list").performScrollToIndex(15)
        composeRule.waitUntilDoesNotExist(hasText("Alert 25"), timeoutMillis = 5_000)

        // Insert a brand-new alert at the top while scrolled down
        runBlocking {
            db.alertDao().insert(
                AlertEntity(
                    title = "Alert 26 Newest",
                    body = "Just arrived",
                    priority = "high",
                    source = "gatus",
                    url = "",
                    receivedAtEpochMs = 26_000L
                )
            )
        }

        composeRule.waitUntilExactlyOneExists(hasTestTag("jump_to_newest_pill"), timeoutMillis = 5_000)
        composeRule.onNodeWithTag("jump_to_newest_pill").assertIsDisplayed()
        // Scroll position was preserved so newest alert is not yet visible
        composeRule.onAllNodesWithTag("alert_item_26").assertCountEquals(0)

        composeRule.onNodeWithTag("jump_to_newest_pill").performClick()
        composeRule.waitUntilExactlyOneExists(hasText("Alert 26 Newest"), timeoutMillis = 5_000)
        composeRule.waitUntilDoesNotExist(hasTestTag("jump_to_newest_pill"), timeoutMillis = 5_000)
    }

    private class InMemoryConfigRepo(private var config: FirebaseConfig?) : FirebaseConfigRepository {
        override fun load(): FirebaseConfig? = config
        override fun save(config: FirebaseConfig) {
            this.config = config
        }
        override fun clear() {
            config = null
        }
    }

    private class FakeFirebaseInitializer : FirebaseInitializer {
        val state = MutableStateFlow(TopicSubscriptionState.SUBSCRIBED)
        override val subscriptionState: StateFlow<TopicSubscriptionState> = state
        var reinitCalls = 0
        var retryCalls = 0
        override fun initialize(config: FirebaseConfig) {}
        override fun reinitialize(config: FirebaseConfig) {
            reinitCalls++
        }
        override fun retryTopicSubscription() {
            retryCalls++
        }
    }

    private class FakeNotificationPresenter : NotificationPresenter {
        val cancelledIds = mutableListOf<Long>()
        var cancelAllCalls = 0
        override fun ensureChannels() {}
        override fun present(alert: AlertEntity) {}
        override fun cancel(alertId: Long) {
            cancelledIds.add(alertId)
        }
        override fun cancelAll() {
            cancelAllCalls++
        }
    }
}
