package work.miron.ting.ui

import android.content.Context
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.font.FontFamily
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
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

        // Clear all with confirmation
        composeRule.waitUntilExactlyOneExists(hasTestTag("clear_all_button"), timeoutMillis = 5_000)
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
        composeRule.onNodeWithText("Retry").performClick()
        assertEquals(1, initializer.retryCalls)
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

        composeRule.onNodeWithTag("clear_all_button").performClick()
        composeRule.onNodeWithTag("confirm_clear_all_button").performClick()
        composeRule.waitUntilExactlyOneExists(hasTestTag("empty_inbox"), timeoutMillis = 5_000)
        assertEquals(1, presenter.cancelAllCalls)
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
