package work.miron.ting.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import work.miron.ting.config.InMemoryTingPreferencesRepository
import work.miron.ting.config.TopicSubscriptionState
import work.miron.ting.fcm.SchemaMismatch
import work.miron.ting.fcm.ServerHeartbeatStatus
import work.miron.ting.ui.theme.TingTheme

@RunWith(RobolectricTestRunner::class)
class SchemaMismatchUiTest : TingAppUiTestBase() {
    @OptIn(ExperimentalTestApi::class)
    @Test
    fun `inbox schema warning banner appears on mismatch and clears when resolved`() {
        var heartbeats by mutableStateOf<List<ServerHeartbeatStatus>>(emptyList())
        composeRule.setContent {
            TingTheme {
                TingAppRoot(
                    preferencesRepository = InMemoryTingPreferencesRepository(),
                    alertDao = db.alertDao(),
                    configRepository = configRepo,
                    firebaseInitializer = initializer,
                    serverHeartbeats = heartbeats,
                )
            }
        }

        composeRule.waitUntilExactlyOneExists(hasTestTag("settings_button"), timeoutMillis = 5_000)
        composeRule.onNodeWithTag("schema_warning_banner").assertDoesNotExist()

        composeRule.runOnUiThread {
            heartbeats =
                listOf(
                    ServerHeartbeatStatus("neo2", 1_000L, false, SchemaMismatch.UPDATE_APP),
                    ServerHeartbeatStatus("nas", 0L, false, SchemaMismatch.UPDATE_SERVER),
                )
        }

        composeRule.waitUntilExactlyOneExists(hasTestTag("schema_warning_banner"), timeoutMillis = 5_000)
        composeRule.onNodeWithText("Schema mismatch", substring = true).assertIsDisplayed()
        composeRule.onNodeWithText("neo2", substring = true).assertIsDisplayed()
        composeRule.onNodeWithText("Update ting-app", substring = true).assertIsDisplayed()
        composeRule.onNodeWithText("Update ting-server", substring = true).assertIsDisplayed()

        composeRule.runOnUiThread { heartbeats = emptyList() }
        composeRule.waitUntilDoesNotExist(hasTestTag("schema_warning_banner"), timeoutMillis = 5_000)
    }

    @OptIn(ExperimentalTestApi::class)
    @Test
    fun `inbox schema warning action opens settings and health shows app mismatch row`() {
        val heartbeats =
            listOf(
                ServerHeartbeatStatus("neo2", 1_000L, false, SchemaMismatch.UPDATE_APP),
            )
        composeRule.setContent {
            TingTheme {
                TingAppRoot(
                    preferencesRepository = InMemoryTingPreferencesRepository(),
                    alertDao = db.alertDao(),
                    configRepository = configRepo,
                    firebaseInitializer = initializer,
                    serverHeartbeats = heartbeats,
                )
            }
        }

        composeRule.waitUntilExactlyOneExists(hasTestTag("schema_warning_banner"), timeoutMillis = 5_000)
        composeRule.onNodeWithTag("schema_warning_banner_action").performClick()

        composeRule.waitUntilExactlyOneExists(hasTestTag("settings_project_id"), timeoutMillis = 5_000)
        composeRule.onNodeWithTag("health_item_schema_neo2").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("Update ting-app").assertIsDisplayed()
    }

    @OptIn(ExperimentalTestApi::class)
    @Test
    fun `health renders per server warn rows and waiting heartbeat for mismatch only server`() {
        var heartbeats by mutableStateOf<List<ServerHeartbeatStatus>>(
            listOf(
                ServerHeartbeatStatus("neo2", 1_000L, false, SchemaMismatch.UPDATE_APP),
                ServerHeartbeatStatus("nas", 0L, false, SchemaMismatch.UPDATE_SERVER),
            ),
        )
        composeRule.setContent {
            TingTheme {
                SetupHealthChecklist(
                    hasFirebaseConfig = true,
                    hasNotificationPermission = true,
                    subscriptionState = TopicSubscriptionState.SUBSCRIBED,
                    hasExactAlarmPermission = true,
                    serverHeartbeats = heartbeats,
                    onForgetHeartbeatServer = { serverId ->
                        heartbeats = heartbeats.filterNot { it.serverId == serverId }
                    },
                )
            }
        }

        composeRule.onNodeWithTag("health_item_schema_neo2").assertIsDisplayed()
        composeRule.onNodeWithTag("health_item_schema_nas").assertIsDisplayed()
        composeRule.onNodeWithText("Update ting-app").assertIsDisplayed()
        composeRule.onNodeWithText("Update ting-server").assertIsDisplayed()
        composeRule.onNodeWithTag("health_item_heartbeat_nas").assertIsDisplayed()
        composeRule.onNodeWithText("Waiting (no heartbeat yet)").assertIsDisplayed()

        composeRule.onAllNodesWithText("Forget")[1].performClick()
        composeRule.onNodeWithTag("confirm_forget_heartbeat_nas").performClick()
        composeRule.onNodeWithTag("health_item_schema_nas").assertDoesNotExist()
        composeRule.onNodeWithTag("health_item_schema_neo2").assertIsDisplayed()
    }

    @OptIn(ExperimentalTestApi::class)
    @Test
    fun `open settings request from notification intent navigates to settings`() {
        var consumed = false
        composeRule.setContent {
            TingTheme {
                TingAppRoot(
                    preferencesRepository = InMemoryTingPreferencesRepository(),
                    alertDao = db.alertDao(),
                    configRepository = configRepo,
                    firebaseInitializer = initializer,
                    openSettingsRequest = true,
                    onOpenSettingsConsumed = { consumed = true },
                )
            }
        }

        composeRule.waitUntilExactlyOneExists(hasTestTag("settings_project_id"), timeoutMillis = 5_000)
        assertTrue(consumed)
    }
}
