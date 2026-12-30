package work.miron.ting.ui

import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import work.miron.ting.config.InMemoryTingPreferencesRepository
import work.miron.ting.data.AlertEntity
import work.miron.ting.ui.theme.TingTheme

@RunWith(RobolectricTestRunner::class)
class InboxArchiveFlowTest : TingAppUiTestBase() {
    @OptIn(ExperimentalTestApi::class)
    @Test
    fun `clear all with active filter archives only filtered alerts and detail delete archives`() {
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
        composeRule.onNodeWithTag("source_chip_gatus").performClick()
        composeRule.waitUntilDoesNotExist(hasText("Cron Complete"), timeoutMillis = 5_000)

        composeRule.onNodeWithTag("inbox_overflow_button").performClick()
        composeRule.onNodeWithTag("archive_all_button").performClick()
        composeRule.onNodeWithText("Archive filtered alerts?").assertIsDisplayed()
        composeRule
            .onNodeWithText("Only alerts matching the current filter will be moved to Archived.")
            .assertIsDisplayed()
        composeRule.onNodeWithTag("confirm_archive_all_button").performClick()

        composeRule.waitUntil(timeoutMillis = 5_000) {
            runBlocking { db.alertDao().getById(1L)?.archived == true } &&
                presenter.cancelledIds.contains(1L)
        }
        assertEquals(true, runBlocking { db.alertDao().getById(1L)?.archived })
        assertEquals(false, runBlocking { db.alertDao().getById(2L)?.archived })
        assertEquals(0, presenter.cancelAllCalls)
        assertTrue(presenter.cancelledIds.contains(1L))
        assertTrue(!presenter.cancelledIds.contains(2L))

        composeRule.waitUntilExactlyOneExists(hasText("Cron Complete"), timeoutMillis = 5_000)
        composeRule.onNodeWithText("Cron Complete").performClick()
        composeRule.waitUntilExactlyOneExists(hasTestTag("detail_delete_button"), timeoutMillis = 5_000)
        composeRule.onNodeWithTag("detail_delete_button").performClick()
        composeRule.waitUntil(timeoutMillis = 5_000) {
            runBlocking { db.alertDao().getById(2L)?.archived == true }
        }
        assertEquals(true, runBlocking { db.alertDao().getById(2L)?.archived })
    }

    @OptIn(ExperimentalTestApi::class)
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
        composeRule.waitUntilExactlyOneExists(hasTestTag("delete_archived_$id2"), timeoutMillis = 5_000)
        composeRule.onNodeWithTag("delete_archived_$id2").performClick()
        composeRule.waitUntil(timeoutMillis = 5_000) {
            runBlocking { db.alertDao().getById(id2) == null }
        }
        composeRule.waitUntilExactlyOneExists(hasText("No archived alerts"), timeoutMillis = 5_000)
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
}
