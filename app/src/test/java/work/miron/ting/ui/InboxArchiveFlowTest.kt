package work.miron.ting.ui

import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import work.miron.ting.config.InMemoryTingPreferencesRepository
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
            runBlocking { db.alertDao().getById(1L)?.archived == true }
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
}
