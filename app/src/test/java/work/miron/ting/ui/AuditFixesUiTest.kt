package work.miron.ting.ui

import android.content.Context
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import work.miron.ting.config.FirebaseConfig
import work.miron.ting.config.FirebaseConfigRepository
import work.miron.ting.config.FirebaseInitializer
import work.miron.ting.config.InMemoryTingPreferencesRepository
import work.miron.ting.data.AlertEntity
import work.miron.ting.data.AlertPriority
import work.miron.ting.data.TingDatabase
import work.miron.ting.ui.theme.TingTheme

@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
class AuditFixesUiTest {
    @get:Rule
    val composeRule = createComposeRule()

    private lateinit var db: TingDatabase
    private lateinit var configRepo: InMemoryConfigRepo
    private lateinit var initializer: NoOpFirebaseInit

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        db =
            Room
                .inMemoryDatabaseBuilder(context, TingDatabase::class.java)
                .allowMainThreadQueries()
                .build()
        configRepo = InMemoryConfigRepo(FirebaseConfig("proj", "1:1:android:1", "key", "1"))
        initializer = NoOpFirebaseInit()
    }

    @After
    fun tearDown() {
        db.close()
    }

    // Ticket 01: Open Archived from overflow menu with count badge, restore, multi-select restore, delete.
    @Test
    fun `archived screen opens from overflow menu shows count restores and deletes`() {
        val id1 =
            runBlocking {
                db.alertDao().insert(
                    AlertEntity(
                        title = "Archived One",
                        body = "Body 1",
                        priority = "normal",
                        source = "gatus",
                        url = "",
                        receivedAtEpochMs = 2_000L,
                        isRead = true,
                        archived = true,
                        archivedAtEpochMs = 2_500L,
                    ),
                )
            }
        val id2 =
            runBlocking {
                db.alertDao().insert(
                    AlertEntity(
                        title = "Archived Two",
                        body = "Body 2",
                        priority = "info",
                        source = "gatus",
                        url = "",
                        receivedAtEpochMs = 1_000L,
                        isRead = true,
                        archived = true,
                        archivedAtEpochMs = 1_500L,
                    ),
                )
            }

        composeRule.setContent {
            TingTheme {
                TingAppRoot(
                    alertDao = db.alertDao(),
                    configRepository = configRepo,
                    firebaseInitializer = initializer,
                    preferencesRepository = InMemoryTingPreferencesRepository(),
                )
            }
        }

        composeRule.onNodeWithTag("inbox_overflow_button").performClick()
        composeRule.onNodeWithText("Archived (2)").assertIsDisplayed().performClick()
        composeRule.waitUntilExactlyOneExists(hasText("Archived One"), timeoutMillis = 5_000)

        // Single restore brings item back as unread.
        composeRule.onNodeWithTag("restore_archived_$id1").performClick()
        composeRule.waitUntilDoesNotExist(hasText("Archived One"), timeoutMillis = 5_000)
        runBlocking {
            val restored = db.alertDao().getById(id1)!!
            assertFalse(restored.archived)
            assertFalse(restored.isRead)
        }

        // Permanent delete removes remaining archived alert.
        composeRule.onNodeWithTag("delete_archived_$id2").performClick()
        composeRule.waitUntilExactlyOneExists(hasText("No archived alerts"), timeoutMillis = 5_000)
        runBlocking {
            assertEquals(null, db.alertDao().getById(id2))
        }
    }

    @Test
    fun `archived screen supports multi-select restore`() {
        var restoredIds = emptyList<Long>()
        val items =
            listOf(
                AlertEntity(
                    id = 10L,
                    title = "Old A",
                    body = "",
                    priority = "normal",
                    source = "cron",
                    url = "",
                    receivedAtEpochMs = 2_000L,
                    archived = true,
                ),
                AlertEntity(
                    id = 20L,
                    title = "Old B",
                    body = "",
                    priority = "info",
                    source = "cron",
                    url = "",
                    receivedAtEpochMs = 1_000L,
                    archived = true,
                ),
            )

        composeRule.setContent {
            TingTheme {
                ArchivedScreen(
                    archivedAlerts = items,
                    onBack = {},
                    onRestore = { restoredIds = it },
                    onDeletePermanently = {},
                    onDeleteAllPermanently = {},
                )
            }
        }

        composeRule.onNodeWithTag("archived_retention_notice").assertIsDisplayed()
        composeRule.onNodeWithTag("archived_alert_10").performTouchInput { longClick() }
        composeRule.onNodeWithTag("archived_alert_20").performClick()
        composeRule.onNodeWithText("2 selected").assertIsDisplayed()
        composeRule.onNodeWithTag("restore_selected_archived_button").performClick()
        assertEquals(setOf(10L, 20L), restoredIds.toSet())
    }

    @Test
    fun `empty archived screen shows retention notice`() {
        composeRule.setContent {
            TingTheme {
                ArchivedScreen(
                    archivedAlerts = emptyList(),
                    onBack = {},
                    onRestore = {},
                    onDeletePermanently = {},
                    onDeleteAllPermanently = {},
                )
            }
        }

        composeRule.onNodeWithTag("archived_retention_notice").assertIsDisplayed()
        composeRule.onNodeWithText("No archived alerts").assertIsDisplayed()
    }

    // Ticket 02: Onboarding completion invokes callback.
    @Test
    fun `onboarding completion invokes heartbeat callback`() {
        configRepo.clear()
        var completed = false

        composeRule.setContent {
            TingTheme {
                TingAppRoot(
                    alertDao = db.alertDao(),
                    configRepository = configRepo,
                    firebaseInitializer = initializer,
                    preferencesRepository = InMemoryTingPreferencesRepository(),
                    onOnboardingComplete = { completed = true },
                )
            }
        }

        composeRule.onNodeWithTag("toggle_manual_entry_button").performScrollTo().performClick()
        composeRule.onNodeWithText("Project ID").performScrollTo().performTextInput("proj")
        composeRule
            .onNodeWithText("Application ID (mobilesdk_app_id)")
            .performScrollTo()
            .performTextInput("1:1:android:1")
        composeRule.onNodeWithText("API key (current_key)").performScrollTo().performTextInput("key")
        composeRule.onNodeWithText("GCM Sender ID (project_number)").performScrollTo().performTextInput("1")
        composeRule.onNodeWithTag("save_manual_config_button").performScrollTo().performClick()
        composeRule.waitUntilExactlyOneExists(hasText("No alerts yet"), timeoutMillis = 5_000)
        assertTrue(completed)
    }

    // Source filter + selected Priorities shows "No matching alerts".
    @Test
    fun `empty state with source and selected priorities shows no matching alerts`() {
        composeRule.setContent {
            TingTheme {
                InboxScreen(
                    alerts = emptyList(),
                    sources = listOf("cron"),
                    selectedSource = "cron",
                    onSelectSource = {},
                    searchQuery = "",
                    onSearchQueryChange = {},
                    unreadOnly = false,
                    onToggleUnreadOnly = {},
                    selectedPriorities = setOf(AlertPriority.HIGH, AlertPriority.URGENT),
                    onTogglePriority = {},
                    onClearFilters = {},
                    onOpenAlert = {},
                    onToggleRead = {},
                    onDeleteAlert = {},
                    onMarkAllRead = {},
                    onArchiveAll = {},
                    onDeleteAlerts = {},
                    onRestoreAlerts = {},
                    onOpenSettings = {},
                )
            }
        }

        composeRule.onNodeWithText("No matching alerts").assertIsDisplayed()
    }

    @Test
    fun `mark all read then open detail and mark unread sticks on first tap`() {
        val alertId =
            runBlocking {
                db.alertDao().insert(
                    AlertEntity(
                        title = "Router Down",
                        body = "Lost ping",
                        priority = "high",
                        source = "gatus",
                        url = "",
                        receivedAtEpochMs = 5_000L,
                        isRead = false,
                    ),
                )
            }

        composeRule.setContent {
            TingTheme {
                TingAppRoot(
                    alertDao = db.alertDao(),
                    configRepository = configRepo,
                    firebaseInitializer = initializer,
                    preferencesRepository = InMemoryTingPreferencesRepository(),
                )
            }
        }

        composeRule.waitUntilExactlyOneExists(hasText("Router Down"), timeoutMillis = 5_000)
        composeRule.onNodeWithTag("inbox_overflow_button").performClick()
        composeRule.onNodeWithTag("mark_all_read_button").performClick()
        composeRule.waitUntil(timeoutMillis = 5_000) {
            runBlocking { db.alertDao().getById(alertId)?.isRead == true }
        }

        composeRule.onNodeWithTag("alert_item_$alertId").performClick()
        composeRule.waitUntilExactlyOneExists(hasText("Lost ping"), timeoutMillis = 5_000)

        composeRule.onNodeWithTag("detail_mark_unread_button").performClick()
        composeRule.waitUntil(timeoutMillis = 5_000) {
            runBlocking { db.alertDao().getById(alertId)?.isRead == false }
        }
        composeRule.waitForIdle()
        runBlocking {
            assertFalse(db.alertDao().getById(alertId)!!.isRead)
        }
        // Still on DetailScreen
        composeRule.onNodeWithText("Lost ping").assertIsDisplayed()
    }

    // Ticket 17: Tapping Mark unread and recreating Detail preserves unread state.
    @Test
    fun `detail keeps alert unread after state restoration`() {
        val alertId =
            runBlocking {
                db.alertDao().insert(
                    AlertEntity(
                        title = "Disk Alert",
                        body = "95% full",
                        priority = "high",
                        source = "nas",
                        url = "",
                        receivedAtEpochMs = 5_000L,
                        isRead = false,
                    ),
                )
            }
        val restorationTester = StateRestorationTester(composeRule)
        var pendingDeepLink: Long? = alertId

        restorationTester.setContent {
            TingTheme {
                TingAppRoot(
                    alertDao = db.alertDao(),
                    configRepository = configRepo,
                    firebaseInitializer = initializer,
                    preferencesRepository = InMemoryTingPreferencesRepository(),
                    deepLinkAlertId = pendingDeepLink,
                    onDeepLinkConsumed = { pendingDeepLink = null },
                )
            }
        }

        composeRule.waitUntilExactlyOneExists(hasText("Disk Alert"), timeoutMillis = 5_000)
        composeRule.waitUntil(timeoutMillis = 5_000) {
            runBlocking {
                db
                    .alertDao()
                    .observeById(alertId)
                    .first()
                    ?.isRead == true
            }
        }
        composeRule.onNodeWithTag("detail_mark_unread_button").performClick()
        composeRule.waitUntil(timeoutMillis = 5_000) {
            runBlocking {
                db
                    .alertDao()
                    .observeById(alertId)
                    .first()
                    ?.isRead == false
            }
        }

        restorationTester.emulateSavedInstanceStateRestore()
        composeRule.waitForIdle()
        runBlocking {
            assertFalse(
                db
                    .alertDao()
                    .observeById(alertId)
                    .first()!!
                    .isRead,
            )
        }
    }

    private class InMemoryConfigRepo(
        private var cfg: FirebaseConfig?,
    ) : FirebaseConfigRepository {
        override fun load(): FirebaseConfig? = cfg

        override fun save(config: FirebaseConfig) {
            cfg = config
        }

        override fun clear() {
            cfg = null
        }
    }

    private class NoOpFirebaseInit : FirebaseInitializer {
        override fun initialize(config: FirebaseConfig) = Unit

        override fun reinitialize(config: FirebaseConfig) = Unit

        override fun retryTopicSubscription() = Unit

        override fun retryFailedTopicSubscription() = Unit
    }
}
