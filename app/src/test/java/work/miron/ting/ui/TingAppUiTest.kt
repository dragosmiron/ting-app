package work.miron.ting.ui

import android.app.Application
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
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
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasParent
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.test.swipeRight
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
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
import org.junit.rules.ExternalResource
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import work.miron.ting.config.FirebaseConfig
import work.miron.ting.config.FirebaseConfigRepository
import work.miron.ting.config.FirebaseInitializer
import work.miron.ting.config.InMemoryTingPreferencesRepository
import work.miron.ting.config.QuietHoursConfig
import work.miron.ting.config.QuietHoursRepository
import work.miron.ting.config.TingPreferences
import work.miron.ting.config.TopicSubscriptionState
import work.miron.ting.data.AlertEntity
import work.miron.ting.data.TingDatabase
import work.miron.ting.fcm.NotificationPresenter
import work.miron.ting.fcm.SnoozeScheduler
import work.miron.ting.ui.theme.TingTheme
import java.io.File

@RunWith(RobolectricTestRunner::class)
class TingAppUiTest {
    private val composeRule = createComposeRule()

    @get:Rule
    val ruleChain: RuleChain =
        RuleChain
            .outerRule(
                object : ExternalResource() {
                    override fun after() {
                        if (::db.isInitialized) {
                            db.close()
                        }
                    }
                },
            ).around(composeRule)

    private lateinit var db: TingDatabase
    private lateinit var configRepo: InMemoryConfigRepo
    private lateinit var initializer: FakeFirebaseInitializer
    private lateinit var presenter: FakeNotificationPresenter

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        db =
            Room
                .inMemoryDatabaseBuilder(context, TingDatabase::class.java)
                .allowMainThreadQueries()
                .build()
        configRepo =
            InMemoryConfigRepo(
                FirebaseConfig("proj-1", "1:1:android:1", "key-1", "1"),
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
                    receivedAtEpochMs = 2_000L,
                ),
            )
            db.alertDao().insert(
                AlertEntity(
                    title = "Cron Complete",
                    body = "Nightly sync ok",
                    priority = "low",
                    source = "cron",
                    url = "",
                    receivedAtEpochMs = 1_000L,
                ),
            )
        }
    }

    @After
    fun tearDown() {
        composeRule.waitForIdle()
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
                    firebaseInitializer = initializer,
                )
            }
        }

        composeRule.waitUntilExactlyOneExists(hasText("Gatus Down"), timeoutMillis = 5_000)
        composeRule.onNodeWithTag("alert_source_1", useUnmergedTree = true).assertMonospaceFont()
        composeRule.onNodeWithTag("alert_timestamp_1", useUnmergedTree = true).assertMonospaceFont()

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
                    firebaseInitializer = initializer,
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
                    firebaseInitializer = initializer,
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
        val insertedId =
            runBlocking {
                db.alertDao().insert(
                    AlertEntity(
                        title = "Backup Disk Almost Full on Proxmox Node",
                        body = "Pool tank reached 91% capacity",
                        priority = "normal",
                        source = "proxmox",
                        url = "",
                        receivedAtEpochMs = fiveMinutesAgo,
                    ),
                )
            }

        composeRule.setContent {
            TingTheme {
                TingAppRoot(
                    alertDao = db.alertDao(),
                    configRepository = configRepo,
                    firebaseInitializer = initializer,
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
    fun `detail screen shows label metadata at bottom and inbox omits it`() {
        val insertedId =
            runBlocking {
                db.alertDao().insert(
                    AlertEntity(
                        title = "Labeled Alert",
                        body = "Body",
                        priority = "normal",
                        source = "gatus",
                        url = "",
                        receivedAtEpochMs = 3_000L,
                        label = "neo2",
                    ),
                )
            }

        composeRule.setContent {
            TingTheme {
                TingAppRoot(
                    alertDao = db.alertDao(),
                    configRepository = configRepo,
                    firebaseInitializer = initializer,
                )
            }
        }

        composeRule.waitUntilExactlyOneExists(hasText("Labeled Alert"), timeoutMillis = 5_000)
        composeRule.onNodeWithTag("detail_label").assertDoesNotExist()
        composeRule.onNodeWithText("neo2").assertDoesNotExist()

        composeRule.onNodeWithTag("alert_item_$insertedId").performClick()
        composeRule.waitUntilExactlyOneExists(hasTestTag("detail_body"), timeoutMillis = 5_000)
        composeRule
            .onNodeWithTag("detail_label")
            .performScrollTo()
            .assertIsDisplayed()
            .assertTextEquals("Label: neo2")
    }

    @OptIn(ExperimentalTestApi::class)
    @Test
    fun `detail screen omits label metadata when label is blank`() {
        composeRule.setContent {
            TingTheme {
                TingAppRoot(
                    alertDao = db.alertDao(),
                    configRepository = configRepo,
                    firebaseInitializer = initializer,
                )
            }
        }

        composeRule.waitUntilExactlyOneExists(hasText("Gatus Down"), timeoutMillis = 5_000)
        composeRule.onNodeWithText("Gatus Down").performClick()
        composeRule.waitUntilExactlyOneExists(hasTestTag("detail_body"), timeoutMillis = 5_000)
        composeRule.onNodeWithTag("detail_label").assertDoesNotExist()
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
                    notificationPresenter = presenter,
                )
            }
        }

        composeRule.waitUntilExactlyOneExists(hasText("Gatus Down"), timeoutMillis = 5_000)
        composeRule.onNodeWithText("Gatus Down").performClick()
        composeRule.waitUntilExactlyOneExists(hasTestTag("detail_copy_button"), timeoutMillis = 5_000)

        // Copy alert to clipboard
        composeRule.onNodeWithTag("detail_copy_button").performClick()
        val clipboard = context.getSystemService(ClipboardManager::class.java)
        val copied =
            clipboard.primaryClip
                ?.getItemAt(0)
                ?.text
                ?.toString()
                .orEmpty()
        assertTrue(copied.contains("Gatus Down"))
        assertTrue(copied.contains("Service unreachable"))
        assertTrue(copied.contains("https://gatus.miron.work"))

        // Share alert via ACTION_SEND chooser
        composeRule.onNodeWithTag("detail_share_button").performClick()
        val startedIntent = Shadows.shadowOf(context).nextStartedActivity
        assertEquals(Intent.ACTION_CHOOSER, startedIntent?.action)
        val shareIntent =
            startedIntent?.let {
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
                    onDeepLinkConsumed = { deepLinkId = null },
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
                    onDeepLinkConsumed = { deepLinkId = null },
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
                    onDeepLinkConsumed = { deepLinkId = null },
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
    fun `compact row shows link icon only when url is present and relative timestamp`() {
        composeRule.setContent {
            TingTheme {
                TingAppRoot(
                    alertDao = db.alertDao(),
                    configRepository = configRepo,
                    firebaseInitializer = initializer,
                )
            }
        }

        composeRule.waitUntilExactlyOneExists(hasText("Gatus Down"), timeoutMillis = 5_000)
        composeRule.onNodeWithTag("alert_link_icon_1", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onAllNodesWithTag("alert_link_icon_2", useUnmergedTree = true).assertCountEquals(0)
        composeRule.onNodeWithTag("alert_timestamp_1", useUnmergedTree = true).assertIsDisplayed()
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
                    receivedAtEpochMs = 3_000L,
                ),
            )
        }

        composeRule.setContent {
            TingTheme {
                TingAppRoot(
                    alertDao = db.alertDao(),
                    configRepository = configRepo,
                    firebaseInitializer = initializer,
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
                    firebaseInitializer = initializer,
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
                    notificationPresenter = presenter,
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
                        receivedAtEpochMs = i * 1_000L,
                    ),
                )
            }
        }

        composeRule.setContent {
            TingTheme {
                TingAppRoot(
                    alertDao = db.alertDao(),
                    configRepository = configRepo,
                    firebaseInitializer = initializer,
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
                    receivedAtEpochMs = 26_000L,
                ),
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
                val id =
                    db.alertDao().insert(
                        AlertEntity(
                            title = "Alert $i",
                            body = "Body $i",
                            priority = "normal",
                            source = "gatus",
                            url = "",
                            receivedAtEpochMs = i * 1_000L,
                        ),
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
                    firebaseInitializer = initializer,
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

    private fun SemanticsNodeInteraction.firstTextStyle(): TextStyle {
        val results = mutableListOf<TextLayoutResult>()
        val action = fetchSemanticsNode().config[SemanticsActions.GetTextLayoutResult].action
        requireNotNull(action) { "Node does not expose GetTextLayoutResult" }
        action.invoke(results)
        return results.first().layoutInput.style
    }

    private fun SemanticsNodeInteraction.assertMonospaceFont() {
        assertEquals(FontFamily.Monospace, firstTextStyle().fontFamily)
    }

    private fun SemanticsNodeInteraction.assertFontWeight(expected: FontWeight) {
        assertEquals(expected, firstTextStyle().fontWeight)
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
                    notificationPresenter = presenter,
                )
            }
        }

        // Both seeded alerts start unread
        composeRule.waitUntilExactlyOneExists(hasTestTag("unread_count_pill"), timeoutMillis = 5_000)
        composeRule.onNodeWithTag("unread_count_pill").assertIsDisplayed()
        composeRule.onNodeWithText("2").assertIsDisplayed()
        composeRule.onNodeWithTag("unread_dot_1", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithTag("unread_dot_2", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithText("Gatus Down", useUnmergedTree = true).assertFontWeight(FontWeight.Bold)
        composeRule.onNodeWithText("HIGH", useUnmergedTree = true).assertIsDisplayed()

        // Opening Alert 1 marks it read and cancels its OS tray notification
        composeRule.onNodeWithText("Gatus Down").performClick()
        composeRule.waitUntilExactlyOneExists(hasTestTag("detail_body"), timeoutMillis = 5_000)
        composeRule.waitUntil(timeoutMillis = 5_000) { presenter.cancelledIds.contains(1L) }
        composeRule.onNodeWithTag("detail_back_button").performClick()

        composeRule.waitUntilDoesNotExist(hasTestTag("unread_dot_1"), timeoutMillis = 5_000)
        composeRule.onNodeWithText("Gatus Down", useUnmergedTree = true).assertFontWeight(FontWeight.Normal)
        composeRule.onNodeWithText("HIGH", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithTag("unread_dot_2", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithText("1").assertIsDisplayed()

        // Mark all read clears remaining unread state and cancels all OS tray notifications
        composeRule.onNodeWithTag("mark_all_read_button").performClick()
        composeRule.waitUntilDoesNotExist(hasTestTag("unread_count_pill"), timeoutMillis = 5_000)
        composeRule.waitUntilDoesNotExist(hasTestTag("unread_dot_2"), timeoutMillis = 5_000)
        composeRule.onNodeWithText("Cron Complete", useUnmergedTree = true).assertFontWeight(FontWeight.Normal)
        composeRule.waitUntil(timeoutMillis = 5_000) { presenter.cancelAllCalls == 1 }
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
                    notificationPresenter = presenter,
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
        composeRule.waitUntil(timeoutMillis = 5_000) { presenter.cancelAllCalls == 1 }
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
                    firebaseInitializer = initializer,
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
                    onRequestNotificationPermission = { permissionRequested = true },
                )
            }
        }

        composeRule.onNodeWithTag("toggle_manual_entry_button").performScrollTo().performClick()
        composeRule.onNodeWithTag("save_manual_config_button").performScrollTo().performClick()
        composeRule.onNodeWithTag("onboarding_error").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("All Firebase fields are required.").performScrollTo().assertIsDisplayed()

        composeRule.onNodeWithText("Project ID").performScrollTo().performTextInput("homelab-proj")
        composeRule.onNodeWithText("Application ID (mobilesdk_app_id)").performScrollTo().performTextInput("1:999:android:abc")
        composeRule.onNodeWithText("API Key (current_key)").performScrollTo().performTextInput("AIzaSyValidKey")
        composeRule.onNodeWithText("GCM Sender ID (project_number)").performScrollTo().performTextInput("999")
        composeRule.onNodeWithTag("save_manual_config_button").performScrollTo().performClick()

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
            """.trimIndent(),
        )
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
                        onRequestNotificationPermission = { permissionRequested = true },
                    )
                }
            }
        }

        composeRule.onNodeWithTag("import_google_services_button").performClick()
        composeRule.onNodeWithTag("onboarding_error").assertIsDisplayed()
        composeRule
            .onNodeWithText("No client entry found for package 'work.miron.ting'", substring = true)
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
            """.trimIndent(),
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
                    onRequestNotificationPermission = { permissionRequestCount++ },
                )
            }
        }

        composeRule.onNodeWithTag("toggle_manual_entry_button").performScrollTo().performClick()
        composeRule.onNodeWithText("Project ID").performScrollTo().performTextInput("homelab-proj")
        composeRule.onNodeWithText("Application ID (mobilesdk_app_id)").performScrollTo().performTextInput("1:999:android:abc")
        composeRule.onNodeWithText("API Key (current_key)").performScrollTo().performTextInput("AIzaSyValidKey")
        composeRule.onNodeWithText("GCM Sender ID (project_number)").performScrollTo().performTextInput("999")
        composeRule.onNodeWithTag("save_manual_config_button").performScrollTo().performClick()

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
    fun `mutes source from inbox and unmutes from settings`() {
        val quietRepo = InMemoryQuietHoursRepository()

        composeRule.setContent {
            TingTheme {
                TingAppRoot(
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
        assertEquals(false, quietRepo.load().allowHighPriorityBypass)
    }

    @OptIn(ExperimentalTestApi::class)
    @Test
    fun `detail screen exposes mark unread for read alert and updates inbox badge`() {
        composeRule.setContent {
            TingTheme {
                TingAppRoot(
                    alertDao = db.alertDao(),
                    configRepository = configRepo,
                    firebaseInitializer = initializer,
                    notificationPresenter = presenter,
                )
            }
        }

        composeRule.waitUntilExactlyOneExists(hasText("Gatus Down"), timeoutMillis = 5_000)
        composeRule.onNodeWithText("Gatus Down").performClick()
        composeRule.waitUntilExactlyOneExists(hasTestTag("detail_mark_unread_button"), timeoutMillis = 5_000)

        composeRule.onNodeWithTag("detail_mark_unread_button").performClick()
        composeRule.waitUntilDoesNotExist(hasTestTag("detail_mark_unread_button"), timeoutMillis = 5_000)

        composeRule.onNodeWithTag("detail_back_button").performClick()
        composeRule.waitUntil(timeoutMillis = 5_000) {
            composeRule.onAllNodesWithTag("unread_dot_1", useUnmergedTree = true).fetchSemanticsNodes().size == 1
        }
        composeRule.onNodeWithText("2").assertIsDisplayed()
        assertEquals(false, runBlocking { db.alertDao().getById(1L)?.isRead })
    }

    @OptIn(ExperimentalTestApi::class)
    @Test
    fun `swipe right toggles alert read and unread state and updates unread badge`() {
        composeRule.setContent {
            TingTheme {
                TingAppRoot(
                    alertDao = db.alertDao(),
                    configRepository = configRepo,
                    firebaseInitializer = initializer,
                    notificationPresenter = presenter,
                )
            }
        }

        composeRule.waitUntilExactlyOneExists(hasText("Gatus Down"), timeoutMillis = 5_000)
        composeRule.onNodeWithTag("alert_item_1").performTouchInput { swipeRight() }

        composeRule.waitUntil(timeoutMillis = 5_000) {
            composeRule.onAllNodesWithTag("unread_dot_1", useUnmergedTree = true).fetchSemanticsNodes().isEmpty()
        }
        composeRule.onNodeWithText("1").assertIsDisplayed()
        assertTrue(presenter.cancelledIds.contains(1L))
        assertEquals(true, runBlocking { db.alertDao().getById(1L)?.isRead })

        composeRule.onNodeWithTag("alert_item_1").performTouchInput { swipeRight() }

        composeRule.waitUntil(timeoutMillis = 5_000) {
            composeRule.onAllNodesWithTag("unread_dot_1", useUnmergedTree = true).fetchSemanticsNodes().size == 1
        }
        composeRule.onNodeWithText("2").assertIsDisplayed()
        assertEquals(false, runBlocking { db.alertDao().getById(1L)?.isRead })
    }

    @OptIn(ExperimentalTestApi::class)
    @Test
    fun `long press enters multi select mode for select all mark read mark unread and close`() {
        composeRule.setContent {
            TingTheme {
                TingAppRoot(
                    alertDao = db.alertDao(),
                    configRepository = configRepo,
                    firebaseInitializer = initializer,
                    notificationPresenter = presenter,
                )
            }
        }

        composeRule.waitUntilExactlyOneExists(hasText("Gatus Down"), timeoutMillis = 5_000)

        // Long-press enters multi-select mode
        composeRule.onNodeWithTag("alert_item_1").performTouchInput { longClick() }
        composeRule.waitUntilExactlyOneExists(hasTestTag("multi_select_top_bar"), timeoutMillis = 5_000)
        composeRule.onNodeWithText("1 selected").assertIsDisplayed()

        // Tap second item to select it
        composeRule.onNodeWithTag("alert_item_2").performClick()
        composeRule.onNodeWithText("2 selected").assertIsDisplayed()

        // Bulk Mark Read exits multi-select and marks both read
        composeRule.onNodeWithTag("multi_select_mark_read_button").performClick()
        composeRule.waitUntilDoesNotExist(hasTestTag("multi_select_top_bar"), timeoutMillis = 5_000)
        composeRule.waitUntilDoesNotExist(hasTestTag("unread_count_pill"), timeoutMillis = 5_000)
        assertTrue(presenter.cancelledIds.containsAll(listOf(1L, 2L)))

        // Long-press again, Select All, and Bulk Mark Unread
        composeRule.onNodeWithTag("alert_item_1").performTouchInput { longClick() }
        composeRule.waitUntilExactlyOneExists(hasTestTag("multi_select_top_bar"), timeoutMillis = 5_000)
        composeRule.onNodeWithTag("multi_select_select_all_button").performClick()
        composeRule.onNodeWithText("2 selected").assertIsDisplayed()
        composeRule.onNodeWithTag("multi_select_mark_unread_button").performClick()
        composeRule.waitUntilDoesNotExist(hasTestTag("multi_select_top_bar"), timeoutMillis = 5_000)
        composeRule.waitUntilExactlyOneExists(hasTestTag("unread_count_pill"), timeoutMillis = 5_000)
        composeRule.onNodeWithText("2").assertIsDisplayed()

        // Close button exits multi-select and restores normal tap-to-open-detail
        composeRule.onNodeWithTag("alert_item_1").performTouchInput { longClick() }
        composeRule.waitUntilExactlyOneExists(hasTestTag("multi_select_top_bar"), timeoutMillis = 5_000)
        composeRule.onNodeWithTag("multi_select_close_button").performClick()
        composeRule.waitUntilDoesNotExist(hasTestTag("multi_select_top_bar"), timeoutMillis = 5_000)

        composeRule.onNodeWithText("Gatus Down").performClick()
        composeRule.waitUntilExactlyOneExists(hasTestTag("detail_body"), timeoutMillis = 5_000)
    }

    @OptIn(ExperimentalTestApi::class)
    @Test
    fun `multi select bulk delete removes selected alerts and undo restores them`() {
        composeRule.setContent {
            TingTheme {
                TingAppRoot(
                    alertDao = db.alertDao(),
                    configRepository = configRepo,
                    firebaseInitializer = initializer,
                    notificationPresenter = presenter,
                )
            }
        }

        composeRule.waitUntilExactlyOneExists(hasText("Gatus Down"), timeoutMillis = 5_000)
        composeRule.onNodeWithTag("alert_item_1").performTouchInput { longClick() }
        composeRule.waitUntilExactlyOneExists(hasTestTag("multi_select_top_bar"), timeoutMillis = 5_000)
        composeRule.onNodeWithTag("multi_select_select_all_button").performClick()
        composeRule.onNodeWithTag("multi_select_delete_button").performClick()

        composeRule.waitUntilDoesNotExist(hasTestTag("multi_select_top_bar"), timeoutMillis = 5_000)
        composeRule.waitUntilExactlyOneExists(hasTestTag("empty_inbox"), timeoutMillis = 5_000)
        assertTrue(presenter.cancelledIds.containsAll(listOf(1L, 2L)))

        composeRule.waitUntilExactlyOneExists(hasText("Undo"), timeoutMillis = 5_000)
        composeRule.onNodeWithText("Undo").performClick()

        composeRule.waitUntilExactlyOneExists(hasText("Gatus Down"), timeoutMillis = 5_000)
        composeRule.onNodeWithText("Cron Complete").assertIsDisplayed()
    }

    @OptIn(ExperimentalTestApi::class)
    @Test
    fun `inbox search and unread and priority chips compose with source chips`() {
        runBlocking {
            db.alertDao().insert(
                AlertEntity(
                    title = "Proxmox Backup",
                    body = "Pool tank synced on neo2",
                    priority = "normal",
                    source = "proxmox",
                    url = "",
                    receivedAtEpochMs = 3_000L,
                    isRead = true,
                ),
            )
            db.alertDao().insert(
                AlertEntity(
                    title = "High CPU",
                    body = "Load spike",
                    priority = "high",
                    source = "gatus",
                    url = "",
                    receivedAtEpochMs = 2_500L,
                    isRead = true,
                ),
            )
        }

        composeRule.setContent {
            TingTheme {
                TingAppRoot(
                    alertDao = db.alertDao(),
                    configRepository = configRepo,
                    firebaseInitializer = initializer,
                )
            }
        }

        composeRule.waitUntilExactlyOneExists(hasText("Proxmox Backup"), timeoutMillis = 5_000)

        // Filter by Unread chip -> hides read "Proxmox Backup" and "High CPU"
        composeRule.onNodeWithTag("filter_chip_unread").performClick()
        composeRule.waitUntilDoesNotExist(hasText("Proxmox Backup"), timeoutMillis = 5_000)
        composeRule.onNodeWithText("High CPU").assertDoesNotExist()
        composeRule.onNodeWithText("Gatus Down").assertIsDisplayed()
        composeRule.onNodeWithText("Cron Complete").assertIsDisplayed()

        // Compose with Priority HIGH chip -> only "Gatus Down" remains
        composeRule.onNodeWithTag("filter_chip_priority_high").performScrollTo().performClick()
        composeRule.waitUntilDoesNotExist(hasText("Cron Complete"), timeoutMillis = 5_000)
        composeRule.onNodeWithText("Gatus Down").assertIsDisplayed()

        // Toggle Unread off -> both HIGH alerts ("Gatus Down" and "High CPU") appear
        composeRule.onNodeWithTag("filter_chip_unread").performScrollTo().performClick()
        composeRule.waitUntilExactlyOneExists(hasText("High CPU"), timeoutMillis = 5_000)
        composeRule.onNodeWithText("Gatus Down").assertIsDisplayed()

        // Toggle Priority HIGH off -> all 4 alerts appear
        composeRule.onNodeWithTag("filter_chip_priority_high").performScrollTo().performClick()
        composeRule.waitUntilExactlyOneExists(hasText("Proxmox Backup"), timeoutMillis = 5_000)

        // Open search and search case-insensitively by body ("NEO2")
        composeRule.onNodeWithTag("inbox_search_button").performClick()
        composeRule.onNodeWithTag("inbox_search_input").performTextInput("NEO2")
        composeRule.waitUntilDoesNotExist(hasText("Gatus Down"), timeoutMillis = 5_000)
        composeRule.onNodeWithText("Proxmox Backup").assertIsDisplayed()

        // Search by source ("GATUS") + Priority HIGH -> "Gatus Down" and "High CPU"
        composeRule.onNodeWithTag("inbox_search_input").performTextReplacement("GATUS")
        composeRule.onNodeWithTag("filter_chip_priority_high").performScrollTo().performClick()
        composeRule.waitUntilExactlyOneExists(hasText("Gatus Down"), timeoutMillis = 5_000)
        composeRule.onNodeWithText("High CPU").assertIsDisplayed()
        composeRule.onNodeWithText("Proxmox Backup").assertDoesNotExist()
    }

    @OptIn(ExperimentalTestApi::class)
    @Test
    fun `detail screen displays inline image preview when imageUrl loads`() {
        val insertedId =
            runBlocking {
                db.alertDao().insert(
                    AlertEntity(
                        title = "Front Door Motion",
                        body = "Person detected",
                        priority = "normal",
                        source = "frigate",
                        url = "",
                        receivedAtEpochMs = 5_000L,
                        imageUrl = "https://cam.example.com/snap.jpg",
                    ),
                )
            }
        val sampleBitmap = Bitmap.createBitmap(32, 32, Bitmap.Config.ARGB_8888).asImageBitmap()

        composeRule.setContent {
            TingTheme {
                CompositionLocalProvider(LocalAlertImageLoader provides { sampleBitmap }) {
                    TingAppRoot(
                        alertDao = db.alertDao(),
                        configRepository = configRepo,
                        firebaseInitializer = initializer,
                    )
                }
            }
        }

        composeRule.waitUntilExactlyOneExists(hasTestTag("alert_item_$insertedId"), timeoutMillis = 5_000)
        composeRule.onNodeWithTag("alert_item_$insertedId").performClick()

        composeRule.waitUntilExactlyOneExists(hasTestTag("detail_image_preview"), timeoutMillis = 5_000)
        composeRule.onNodeWithTag("detail_image_preview").assertIsDisplayed()
        composeRule.onNodeWithTag("detail_image_error").assertDoesNotExist()
    }

    @OptIn(ExperimentalTestApi::class)
    @Test
    fun `clicking embedded url in alert body opens browser from detail screen`() {
        val body = "Inspect logs at https://nas.miron.work/logs/42."
        runBlocking {
            db.alertDao().insert(
                AlertEntity(
                    title = "Backup Failed",
                    body = body,
                    priority = "high",
                    source = "cron",
                    url = "",
                    receivedAtEpochMs = 3_000L,
                ),
            )
        }

        composeRule.setContent {
            TingTheme {
                TingAppRoot(
                    alertDao = db.alertDao(),
                    configRepository = configRepo,
                    firebaseInitializer = initializer,
                )
            }
        }

        composeRule.waitUntilExactlyOneExists(hasText("Backup Failed"), timeoutMillis = 5_000)
        composeRule.onNodeWithText("Backup Failed").performClick()
        composeRule.waitUntilExactlyOneExists(hasTestTag("detail_body"), timeoutMillis = 5_000)

        composeRule
            .onNode(
                hasParent(hasTestTag("detail_body")) and hasClickAction(),
                useUnmergedTree = true,
            ).performSemanticsAction(SemanticsActions.OnClick)

        val app = ApplicationProvider.getApplicationContext<Application>()
        val started = Shadows.shadowOf(app).nextStartedActivity
        assertNotNull(started)
        assertEquals(Intent.ACTION_VIEW, started.action)
        assertEquals(Uri.parse("https://nas.miron.work/logs/42"), started.data)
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
    fun `settings multi-topic validates input persists adds and removes topics`() {
        val prefsRepo = InMemoryTingPreferencesRepository()
        composeRule.setContent {
            TingTheme {
                TingAppRoot(
                    alertDao = db.alertDao(),
                    configRepository = configRepo,
                    firebaseInitializer = initializer,
                    preferencesRepository = prefsRepo,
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
        assertTrue(initializer.subscribedTopicsCalls.isEmpty())
        assertEquals(listOf("alerts"), prefsRepo.load().subscribedTopics)

        // Duplicate topic name is rejected
        composeRule.onNodeWithTag("settings_topic_input").performScrollTo().performTextReplacement("alerts")
        composeRule.onNodeWithTag("settings_add_topic_button").performScrollTo().performClick()
        composeRule.onNodeWithTag("settings_topic_error").assertIsDisplayed()
        assertTrue(initializer.subscribedTopicsCalls.isEmpty())

        // Adding a valid topic persists and subscribes
        composeRule.onNodeWithTag("settings_topic_input").performScrollTo().performTextReplacement("homelab-prod")
        composeRule.onNodeWithTag("settings_add_topic_button").performScrollTo().performClick()

        composeRule.waitUntilExactlyOneExists(hasText("Topics: alerts, homelab-prod"), timeoutMillis = 5_000)
        composeRule.onNodeWithTag("settings_topic_status_message").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("settings_topic_item_homelab-prod").performScrollTo().assertIsDisplayed()
        assertEquals(listOf("alerts", "homelab-prod"), prefsRepo.load().subscribedTopics)
        assertEquals(listOf("homelab-prod"), initializer.subscribedTopicsCalls)

        // Removing a topic persists and unsubscribes
        composeRule.onNodeWithTag("settings_remove_topic_alerts").performScrollTo().performClick()
        composeRule.waitUntilExactlyOneExists(hasText("Topics: homelab-prod"), timeoutMillis = 5_000)
        assertEquals(listOf("homelab-prod"), prefsRepo.load().subscribedTopics)
        assertEquals(listOf("alerts"), initializer.unsubscribedTopicsCalls)
    }

    @OptIn(ExperimentalTestApi::class)
    @Test
    fun `settings displays per-topic partial failure status and retries on click`() {
        val prefsRepo =
            InMemoryTingPreferencesRepository(
                TingPreferences(subscribedTopics = listOf("alerts", "proxmox")),
            )
        initializer.topicStates.value =
            mapOf(
                "alerts" to TopicSubscriptionState.SUBSCRIBED,
                "proxmox" to TopicSubscriptionState.FAILED,
            )
        initializer.state.value = TopicSubscriptionState.FAILED

        composeRule.setContent {
            TingTheme {
                TingAppRoot(
                    alertDao = db.alertDao(),
                    configRepository = configRepo,
                    firebaseInitializer = initializer,
                    preferencesRepository = prefsRepo,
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
        initializer.topicStates.value =
            mapOf(
                "alerts" to TopicSubscriptionState.FAILED,
            )
        initializer.state.value = TopicSubscriptionState.FAILED

        composeRule.setContent {
            TingTheme {
                TingAppRoot(
                    alertDao = db.alertDao(),
                    configRepository = configRepo,
                    firebaseInitializer = initializer,
                    preferencesRepository = prefsRepo,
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

        composeRule.onNodeWithTag("settings_insistent_high_priority_switch").performScrollTo().performClick()
        assertTrue(prefsRepo.load().insistentHighPriority)

        composeRule.onNodeWithTag("settings_send_test_notification_button").performScrollTo().performClick()
        assertEquals(1, presenter.testNotificationCalls)
        composeRule.onNodeWithTag("settings_test_notification_status").assertIsDisplayed()
    }

    @OptIn(ExperimentalTestApi::class)
    @Test
    fun `empty inbox state shows compact setup and health checklist`() {
        runBlocking { db.alertDao().deleteAll() }
        composeRule.setContent {
            TingTheme {
                TingAppRoot(
                    alertDao = db.alertDao(),
                    configRepository = configRepo,
                    firebaseInitializer = initializer,
                    hasNotificationPermission = true,
                    hasExactAlarmPermission = false,
                )
            }
        }

        composeRule.waitUntilExactlyOneExists(hasTestTag("empty_inbox"), timeoutMillis = 5_000)
        composeRule.onNodeWithTag("setup_health_checklist").assertIsDisplayed()
        composeRule.onNodeWithTag("health_item_firebase_config").assertIsDisplayed()
        composeRule.onNodeWithTag("health_item_post_notifications").assertIsDisplayed()
        composeRule.onNodeWithTag("health_item_topic_subscription").assertIsDisplayed()
        composeRule.onNodeWithTag("health_item_exact_alarm").assertIsDisplayed()
    }

    @OptIn(ExperimentalTestApi::class)
    @Test
    fun `settings shows compact setup and health checklist reflecting permission and subscription state`() {
        initializer.state.value = TopicSubscriptionState.FAILED
        composeRule.setContent {
            TingTheme {
                TingAppRoot(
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

    private class InMemoryRetentionRepo(
        private var prefs: work.miron.ting.config.RetentionPreferences =
            work.miron.ting.config
                .RetentionPreferences(),
    ) : work.miron.ting.config.RetentionPreferencesRepository {
        override fun load() = prefs

        override fun save(preferences: work.miron.ting.config.RetentionPreferences) {
            prefs = preferences
        }
    }

    private class InMemoryQuietHoursRepository(
        initial: QuietHoursConfig = QuietHoursConfig(),
    ) : QuietHoursRepository {
        private val state = MutableStateFlow(initial)
        override val config: StateFlow<QuietHoursConfig> = state

        override fun load(): QuietHoursConfig = state.value

        override fun save(config: QuietHoursConfig) {
            state.value = config
        }
    }

    @OptIn(ExperimentalTestApi::class)
    @Test
    fun `detail screen shows graceful error fallback when imageUrl fails to load`() {
        val insertedId =
            runBlocking {
                db.alertDao().insert(
                    AlertEntity(
                        title = "Garage Motion",
                        body = "Snapshot unreachable",
                        priority = "low",
                        source = "frigate",
                        url = "",
                        receivedAtEpochMs = 5_000L,
                        imageUrl = "https://cam.example.com/broken.jpg",
                    ),
                )
            }

        composeRule.setContent {
            TingTheme {
                CompositionLocalProvider(LocalAlertImageLoader provides { error("network failure") }) {
                    TingAppRoot(
                        alertDao = db.alertDao(),
                        configRepository = configRepo,
                        firebaseInitializer = initializer,
                    )
                }
            }
        }

        composeRule.waitUntilExactlyOneExists(hasTestTag("alert_item_$insertedId"), timeoutMillis = 5_000)
        composeRule.onNodeWithTag("alert_item_$insertedId").performClick()

        composeRule.waitUntilExactlyOneExists(hasTestTag("detail_image_error"), timeoutMillis = 5_000)
        composeRule.onNodeWithText("Image preview unavailable").assertIsDisplayed()
        composeRule.onNodeWithTag("detail_image_preview").assertDoesNotExist()
    }

    @OptIn(ExperimentalTestApi::class)
    @Test
    fun `snoozes alert from inbox showing presets dismissing notification and rendering snoozed badge`() {
        val scheduler = FakeSnoozeScheduler()
        composeRule.setContent {
            TingTheme {
                TingAppRoot(
                    alertDao = db.alertDao(),
                    configRepository = configRepo,
                    firebaseInitializer = initializer,
                    notificationPresenter = presenter,
                    snoozeScheduler = scheduler,
                )
            }
        }

        val alerts = runBlocking { db.alertDao().getSnoozedAlertIds() }
        assertTrue(alerts.isEmpty())

        composeRule.waitUntilExactlyOneExists(hasTestTag("snooze_alert_button_1"), timeoutMillis = 5_000)
        composeRule.onNodeWithTag("snooze_alert_button_1").performClick()

        composeRule.waitUntilExactlyOneExists(hasTestTag("snooze_duration_15m"), timeoutMillis = 5_000)
        composeRule.onNodeWithTag("snooze_duration_1h").assertIsDisplayed()
        composeRule.onNodeWithTag("snooze_duration_3h").assertIsDisplayed()
        composeRule.onNodeWithTag("snooze_duration_tomorrow").assertIsDisplayed()
        composeRule.onNodeWithTag("snooze_duration_15m").performClick()

        composeRule.waitUntil(timeoutMillis = 5_000) {
            composeRule
                .onAllNodesWithTag("alert_snoozed_badge_1", useUnmergedTree = true)
                .fetchSemanticsNodes()
                .size == 1
        }
        composeRule.onNodeWithTag("alert_snoozed_badge_1", useUnmergedTree = true).assertIsDisplayed()
        assertTrue(presenter.cancelledIds.contains(1L))
        assertEquals(1, scheduler.scheduled.size)
        assertEquals(1L, scheduler.scheduled[0].first)
    }

    @OptIn(ExperimentalTestApi::class)
    @Test
    fun `snoozes alert from detail screen and cancels snooze`() {
        val scheduler = FakeSnoozeScheduler()
        composeRule.setContent {
            TingTheme {
                TingAppRoot(
                    alertDao = db.alertDao(),
                    configRepository = configRepo,
                    firebaseInitializer = initializer,
                    notificationPresenter = presenter,
                    snoozeScheduler = scheduler,
                )
            }
        }

        composeRule.waitUntilExactlyOneExists(hasTestTag("alert_item_1"), timeoutMillis = 5_000)
        composeRule.onNodeWithTag("alert_item_1").performClick()

        composeRule.waitUntilExactlyOneExists(hasTestTag("detail_snooze_button"), timeoutMillis = 5_000)
        composeRule.onNodeWithTag("detail_snooze_button").performClick()

        composeRule.waitUntilExactlyOneExists(hasTestTag("snooze_duration_1h"), timeoutMillis = 5_000)
        composeRule.onNodeWithTag("snooze_duration_1h").performClick()

        composeRule.waitUntilExactlyOneExists(hasTestTag("detail_snoozed_badge"), timeoutMillis = 5_000)
        assertTrue(presenter.cancelledIds.contains(1L))
        assertEquals(1, scheduler.scheduled.size)

        composeRule.onNodeWithTag("detail_cancel_snooze_button").performClick()
        composeRule.waitUntilDoesNotExist(hasTestTag("detail_snoozed_badge"), timeoutMillis = 5_000)
        assertTrue(scheduler.cancelled.contains(1L))
    }

    @OptIn(ExperimentalTestApi::class)
    @Test
    fun `shows Updated Nx and Resolved indicators in inbox and detail screen`() {
        val now = System.currentTimeMillis() + 60_000L
        runBlocking {
            db.alertDao().insertAll(
                listOf(
                    AlertEntity(
                        id = 10L,
                        title = "CPU High",
                        body = "Load 9.5",
                        priority = "high",
                        source = "gatus",
                        url = "",
                        receivedAtEpochMs = now + 3_000L,
                        isRead = false,
                        dedupeKey = "cpu-neo2",
                        updateCount = 3,
                        updatedAtEpochMs = now + 3_000L,
                    ),
                    AlertEntity(
                        id = 11L,
                        title = "Disk OK",
                        body = "Back to normal",
                        priority = "normal",
                        source = "gatus",
                        url = "",
                        receivedAtEpochMs = now + 2_000L,
                        isRead = true,
                        dedupeKey = "disk-neo2",
                        updateCount = 1,
                        updatedAtEpochMs = now + 2_000L,
                        isResolved = true,
                    ),
                    AlertEntity(
                        id = 12L,
                        title = "Memory 80%",
                        body = "Read by user, not cleared",
                        priority = "normal",
                        source = "gatus",
                        url = "",
                        receivedAtEpochMs = now + 1_000L,
                        isRead = true,
                        dedupeKey = "mem-neo2",
                        updateCount = 1,
                        updatedAtEpochMs = now + 1_000L,
                        isResolved = false,
                    ),
                ),
            )
        }

        composeRule.setContent {
            TingTheme {
                TingAppRoot(
                    alertDao = db.alertDao(),
                    configRepository = configRepo,
                    firebaseInitializer = initializer,
                    notificationPresenter = presenter,
                )
            }
        }

        composeRule.waitUntil(5_000) {
            composeRule
                .onAllNodesWithTag("alert_updated_badge_10", useUnmergedTree = true)
                .fetchSemanticsNodes()
                .isNotEmpty()
        }
        composeRule.onNodeWithTag("alert_updated_badge_10", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithText("Updated 3x", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithTag("alert_resolved_badge_10", useUnmergedTree = true).assertDoesNotExist()

        composeRule.onNodeWithTag("alert_resolved_badge_11", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithTag("alert_updated_badge_11", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithText("Resolved", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithText("Updated 1x", useUnmergedTree = true).assertIsDisplayed()

        composeRule.onNodeWithTag("alerts_list").performScrollToNode(hasTestTag("alert_item_12"))
        composeRule.onNodeWithTag("alert_updated_badge_12", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithTag("alert_resolved_badge_12", useUnmergedTree = true).assertDoesNotExist()

        composeRule.onNodeWithTag("alerts_list").performScrollToNode(hasTestTag("alert_item_11"))
        composeRule.onNodeWithTag("alert_item_11").performClick()
        composeRule.waitUntilExactlyOneExists(hasTestTag("detail_resolved_badge"), timeoutMillis = 5_000)
        composeRule.onNodeWithTag("detail_resolved_badge", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithTag("detail_updated_badge", useUnmergedTree = true).assertIsDisplayed()
    }

    private class FakeSnoozeScheduler : SnoozeScheduler {
        val scheduled = mutableListOf<Pair<Long, Long>>()
        val cancelled = mutableListOf<Long>()

        override fun schedule(
            alertId: Long,
            triggerAtEpochMs: Long,
        ) {
            scheduled.add(alertId to triggerAtEpochMs)
        }

        override fun cancel(alertId: Long) {
            cancelled.add(alertId)
        }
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
              "retention": { "enabled": false, "maxAgeDays": null, "maxCount": null },
              "quietHours": { "enabled": false, "startMinuteOfDay": 1200, "endMinuteOfDay": 360, "allowHighPriorityBypass": false },
              "mutedSources": [ { "source": "gatus", "mutedUntilEpochMs": null } ]
            }
            """.trimIndent(),
        )
        composeRule.onNodeWithTag("settings_restore_backup_button").performScrollTo().performClick()
        composeRule.waitUntilExactlyOneExists(hasTestTag("settings_export_backup_status"), timeoutMillis = 5_000)
        assertEquals("restored-topic", prefsRepo.load().topicName)
        assertTrue(prefsRepo.load().redactLockScreen)
        assertEquals(false, retentionRepo.load().enabled)
        assertEquals(1200, quietRepo.load().startMinuteOfDay)
        runBlocking {
            assertEquals(listOf("gatus"), db.mutedSourceDao().getAll().map { it.source })
        }
    }

    private class InMemoryConfigRepo(
        private var config: FirebaseConfig?,
    ) : FirebaseConfigRepository {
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
        val topicStates = MutableStateFlow<Map<String, TopicSubscriptionState>>(emptyMap())
        override val subscriptionState: StateFlow<TopicSubscriptionState> = state
        override val topicSubscriptionStates: StateFlow<Map<String, TopicSubscriptionState>> = topicStates
        var reinitCalls = 0
        var retryCalls = 0
        val subscribedTopicsCalls = mutableListOf<String>()
        val unsubscribedTopicsCalls = mutableListOf<String>()
        val syncedTopicsCalls = mutableListOf<List<String>>()

        override fun initialize(config: FirebaseConfig) {}

        override fun reinitialize(config: FirebaseConfig) {
            reinitCalls++
        }

        override fun retryTopicSubscription() {
            retryCalls++
        }

        override fun subscribeTopic(topic: String) {
            subscribedTopicsCalls.add(topic)
        }

        override fun unsubscribeTopic(topic: String) {
            unsubscribedTopicsCalls.add(topic)
        }

        override fun syncTopics(topics: List<String>) {
            syncedTopicsCalls.add(topics)
        }
    }

    private class FakeNotificationPresenter : NotificationPresenter {
        val cancelledIds = mutableListOf<Long>()
        var cancelAllCalls = 0
        var testNotificationCalls = 0

        override fun ensureChannels() {}

        override fun present(alert: AlertEntity) {}

        override fun presentTestNotification() {
            testNotificationCalls++
        }

        override fun cancel(alertId: Long) {
            cancelledIds.add(alertId)
        }

        override fun cancelAll() {
            cancelAllCalls++
        }
    }
}
