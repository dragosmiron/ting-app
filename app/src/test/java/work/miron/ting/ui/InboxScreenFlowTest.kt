package work.miron.ting.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.test.swipeRight
import androidx.compose.ui.text.font.FontWeight
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import work.miron.ting.config.InMemoryTingPreferencesRepository
import work.miron.ting.config.TopicSubscriptionState
import work.miron.ting.data.AlertEntity
import work.miron.ting.fcm.AlertTransitionsCoordinator
import work.miron.ting.fcm.TrackingSnoozeScheduler
import work.miron.ting.fcm.fakeNotificationPolicy
import work.miron.ting.ui.theme.TingTheme

@Suppress("LargeClass")
@RunWith(RobolectricTestRunner::class)
class InboxScreenFlowTest : TingAppUiTestBase() {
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
                    preferencesRepository = InMemoryTingPreferencesRepository(),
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
    @Test
    fun `shows subscription retry banner when topic subscription fails`() {
        val topicsManager = FakeTopicsManager(initialOverallState = TopicSubscriptionState.FAILED)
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

        composeRule.waitUntilExactlyOneExists(hasTestTag("subscription_warning_banner"), timeoutMillis = 5_000)
        composeRule.onNodeWithText("Retry subscription").performClick()
        assertEquals(1, initializer.retryCalls)
    }

    @OptIn(ExperimentalTestApi::class)
    @Test
    fun `compact row shows link icon only when url is present and relative timestamp`() {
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
                    preferencesRepository = InMemoryTingPreferencesRepository(),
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
                    preferencesRepository = InMemoryTingPreferencesRepository(),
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
        runBlocking { db.alertDao().archiveByIds(listOf(1L), System.currentTimeMillis()) }

        composeRule.waitUntilExactlyOneExists(hasTestTag("empty_filtered_inbox"), timeoutMillis = 5_000)
        composeRule.onNodeWithText("No alerts for gatus", substring = true).assertIsDisplayed()
        composeRule.onNodeWithTag("empty_state_clear_filter_button").performClick()

        // Back to All -> Cron Complete is visible; clear all -> global empty state with test POST prompt
        composeRule.waitUntilExactlyOneExists(hasText("Cron Complete"), timeoutMillis = 5_000)
        composeRule.onNodeWithTag("inbox_overflow_button").performClick()
        composeRule.onNodeWithTag("archive_all_button").performClick()
        composeRule.onNodeWithText("Archive all alerts?").assertIsDisplayed()
        composeRule.onNodeWithText("All saved alerts will be moved to Archived.").assertIsDisplayed()
        composeRule.onNodeWithTag("confirm_archive_all_button").performClick()

        composeRule.waitUntilExactlyOneExists(hasTestTag("empty_inbox"), timeoutMillis = 5_000)
        composeRule.onNodeWithText("POST", substring = true).assertIsDisplayed()
    }

    @OptIn(ExperimentalTestApi::class)
    @Test
    fun `swipe to delete removes alert immediately and undo snackbar restores it`() {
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

        composeRule.waitUntilExactlyOneExists(hasText("Gatus Down"), timeoutMillis = 5_000)
        composeRule.onNodeWithTag("alert_item_1").performTouchInput { swipeLeft() }

        composeRule.waitUntilDoesNotExist(hasText("Gatus Down"), timeoutMillis = 5_000)
        composeRule.waitUntil(timeoutMillis = 5_000) { presenter.cancelledIds.contains(1L) }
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
                    preferencesRepository = InMemoryTingPreferencesRepository(),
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
                    preferencesRepository = InMemoryTingPreferencesRepository(),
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
            db.alertDao().archiveByIds(listOf(topAlertId), System.currentTimeMillis())
        }
        composeRule.waitForIdle()

        composeRule.onAllNodesWithTag("jump_to_newest_pill").assertCountEquals(0)
    }

    @OptIn(ExperimentalTestApi::class)
    @Test
    fun `tracks unread count marks read on detail open and supports mark all read with tray sync`() {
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
        composeRule.onNodeWithTag("inbox_overflow_button").performClick()
        composeRule.onNodeWithTag("mark_all_read_button").performClick()
        composeRule.waitUntilDoesNotExist(hasTestTag("unread_count_pill"), timeoutMillis = 5_000)
        composeRule.waitUntilDoesNotExist(hasTestTag("unread_dot_2"), timeoutMillis = 5_000)
        composeRule.onNodeWithText("Cron Complete", useUnmergedTree = true).assertFontWeight(FontWeight.Normal)
        composeRule.waitUntil(timeoutMillis = 5_000) { presenter.cancelAllCalls == 1 }
        assertEquals(1, presenter.cancelAllCalls)
    }

    @OptIn(ExperimentalTestApi::class)
    @Test
    fun `overflow menu offers mark all read only while unread alerts exist`() {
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

        composeRule.waitUntilExactlyOneExists(hasTestTag("unread_count_pill"), timeoutMillis = 5_000)
        composeRule.onNodeWithTag("inbox_overflow_button").performClick()
        composeRule.onNodeWithTag("mark_all_read_button").assertIsDisplayed()
        composeRule.onNodeWithTag("mark_all_read_button").performClick()

        composeRule.waitUntilDoesNotExist(hasTestTag("unread_count_pill"), timeoutMillis = 5_000)
        composeRule.onNodeWithTag("inbox_overflow_button").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("mark_all_read_button").assertDoesNotExist()
    }

    @OptIn(ExperimentalTestApi::class)
    @Test
    fun `cancels tray notification on detail delete and cancels all on clear all`() {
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

        composeRule.waitUntilExactlyOneExists(hasText("Gatus Down"), timeoutMillis = 5_000)
        composeRule.onNodeWithText("Gatus Down").performClick()
        composeRule.waitUntilExactlyOneExists(hasTestTag("detail_delete_button"), timeoutMillis = 5_000)
        composeRule.onNodeWithTag("detail_delete_button").performClick()

        composeRule.waitUntilDoesNotExist(hasText("Gatus Down"), timeoutMillis = 5_000)
        composeRule.waitUntil(timeoutMillis = 5_000) { presenter.cancelledIds.contains(1L) }
        assertEquals(true, presenter.cancelledIds.contains(1L))

        composeRule.onNodeWithTag("inbox_overflow_button").performClick()
        composeRule.onNodeWithTag("archive_all_button").performClick()
        composeRule.onNodeWithText("Archive all alerts?").assertIsDisplayed()
        composeRule.onNodeWithText("All saved alerts will be moved to Archived.").assertIsDisplayed()
        composeRule.onNodeWithTag("confirm_archive_all_button").performClick()
        composeRule.waitUntilExactlyOneExists(hasTestTag("empty_inbox"), timeoutMillis = 5_000)
        composeRule.waitUntil(timeoutMillis = 5_000) { presenter.cancelAllCalls == 1 }
        assertEquals(1, presenter.cancelAllCalls)
    }

    @OptIn(ExperimentalTestApi::class)
    @Test
    fun `swipe right toggles alert read and unread state and updates unread badge`() {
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

        composeRule.waitUntilExactlyOneExists(hasText("Gatus Down"), timeoutMillis = 5_000)
        composeRule.onNodeWithTag("alert_item_1").performTouchInput { swipeRight() }

        composeRule.waitUntil(timeoutMillis = 5_000) {
            composeRule.onAllNodesWithTag("unread_dot_1", useUnmergedTree = true).fetchSemanticsNodes().isEmpty()
        }
        composeRule.onNodeWithText("1").assertIsDisplayed()
        composeRule.waitUntil(timeoutMillis = 5_000) { presenter.cancelledIds.contains(1L) }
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
                    preferencesRepository = InMemoryTingPreferencesRepository(),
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
        composeRule.waitUntil(timeoutMillis = 5_000) { presenter.cancelledIds.containsAll(listOf(1L, 2L)) }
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
                    preferencesRepository = InMemoryTingPreferencesRepository(),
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
        composeRule.waitUntil(timeoutMillis = 5_000) { presenter.cancelledIds.containsAll(listOf(1L, 2L)) }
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
                    preferencesRepository = InMemoryTingPreferencesRepository(),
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
    fun `empty inbox state shows compact setup and health checklist`() {
        runBlocking { db.alertDao().deleteAll() }
        composeRule.setContent {
            TingTheme {
                TingAppRoot(
                    preferencesRepository = InMemoryTingPreferencesRepository(),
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
    fun `snoozes alert from inbox showing presets dismissing notification and rendering snoozed badge`() {
        val scheduler = TrackingSnoozeScheduler()
        composeRule.setContent {
            TingTheme {
                TingAppRoot(
                    preferencesRepository = InMemoryTingPreferencesRepository(),
                    alertDao = db.alertDao(),
                    configRepository = configRepo,
                    firebaseInitializer = initializer,
                    notificationPresenter = presenter,
                    alertTransitions =
                        AlertTransitionsCoordinator(
                            db.alertDao(),
                            presenter,
                            scheduler,
                            notificationPolicy = fakeNotificationPolicy(),
                        ),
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
        composeRule.waitUntil(timeoutMillis = 5_000) {
            presenter.cancelledIds.contains(1L) && scheduler.scheduled.size == 1
        }
        assertTrue(presenter.cancelledIds.contains(1L))
        assertEquals(1, scheduler.scheduled.size)
        assertEquals(1L, scheduler.scheduled[0].first)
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
                    preferencesRepository = InMemoryTingPreferencesRepository(),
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

    @OptIn(ExperimentalTestApi::class)
    @Test
    fun `timed mute clears automatically after expiration while inbox is open`() {
        runBlocking {
            db.mutedSourceDao().upsert(
                work.miron.ting.data.MutedSourceEntity(
                    source = "gatus",
                    mutedUntilEpochMs = System.currentTimeMillis() + 600L,
                ),
            )
        }

        composeRule.setContent {
            TingTheme {
                TingAppRoot(
                    preferencesRepository = InMemoryTingPreferencesRepository(),
                    alertDao = db.alertDao(),
                    mutedSourceDao = db.mutedSourceDao(),
                    configRepository = configRepo,
                    firebaseInitializer = initializer,
                    notificationPresenter = presenter,
                )
            }
        }

        composeRule.waitUntilExactlyOneExists(hasTestTag("source_chip_gatus"), timeoutMillis = 5_000)
        composeRule.onNodeWithTag("source_chip_gatus").performClick()
        composeRule.waitUntilExactlyOneExists(hasTestTag("unmute_source_button"), timeoutMillis = 5_000)
        Thread.sleep(700L)
        composeRule.mainClock.advanceTimeBy(1_000L)
        composeRule.waitUntilExactlyOneExists(hasTestTag("mute_source_button"), timeoutMillis = 5_000)
    }

    @OptIn(ExperimentalTestApi::class)
    @Test
    fun `search query and filters survive state restoration`() {
        val restorationTester =
            androidx.compose.ui.test.junit4
                .StateRestorationTester(composeRule)
        restorationTester.setContent {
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

        composeRule.waitUntilExactlyOneExists(hasText("Gatus Down"), timeoutMillis = 5_000)
        composeRule.onNodeWithTag("inbox_search_button").performClick()
        composeRule.onNodeWithTag("inbox_search_input").performTextInput("Gatus")
        composeRule.onNodeWithTag("filter_chip_unread").performClick()
        composeRule.onNodeWithTag("filter_chip_priority_high").performClick()
        composeRule.waitUntilDoesNotExist(hasText("Cron Complete"), timeoutMillis = 5_000)

        restorationTester.emulateSavedInstanceStateRestore()

        composeRule.waitUntilExactlyOneExists(hasText("Gatus Down"), timeoutMillis = 5_000)
        composeRule.onNodeWithText("Cron Complete").assertDoesNotExist()
        composeRule.onNodeWithTag("filter_chip_unread").assertIsSelected()
        composeRule.onNodeWithTag("filter_chip_priority_high").assertIsSelected()
    }
}
