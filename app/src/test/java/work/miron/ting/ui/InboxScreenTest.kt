package work.miron.ting.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import work.miron.ting.config.TopicSubscriptionState
import work.miron.ting.data.AlertEntity
import work.miron.ting.ui.theme.TingTheme

@RunWith(RobolectricTestRunner::class)
class InboxScreenTest {
    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun `inbox omits token label`() {
        composeRule.setContent {
            TingTheme {
                InboxScreen(
                    alerts =
                        listOf(
                            AlertEntity(
                                id = 1L,
                                title = "Labeled Alert",
                                body = "Body",
                                priority = "normal",
                                source = "gatus",
                                url = "",
                                receivedAtEpochMs = 3_000L,
                                label = "neo2",
                            ),
                        ),
                    sources = listOf("gatus"),
                    selectedSource = null,
                    onSelectSource = {},
                    onOpenAlert = {},
                    onDeleteAlert = {},
                    onClearAll = {},
                    onOpenSettings = {},
                )
            }
        }

        composeRule.onNodeWithText("Labeled Alert").assertIsDisplayed()
        composeRule.onNodeWithText("neo2").assertDoesNotExist()
        composeRule.onNodeWithTag("detail_label").assertDoesNotExist()
    }

    @Test
    fun `inbox renders urgent priority badge`() {
        composeRule.setContent {
            TingTheme {
                InboxScreen(
                    alerts =
                        listOf(
                            AlertEntity(
                                id = 1L,
                                title = "Pipe Burst",
                                body = "Basement sensor wet",
                                priority = "urgent",
                                source = "home",
                                url = "",
                                receivedAtEpochMs = 3_000L,
                            ),
                        ),
                    sources = listOf("home"),
                    selectedSource = null,
                    onSelectSource = {},
                    onOpenAlert = {},
                    onDeleteAlert = {},
                    onClearAll = {},
                    onOpenSettings = {},
                )
            }
        }

        composeRule.onNodeWithText("Pipe Burst").assertIsDisplayed()
        composeRule.onNodeWithText("URGENT").assertIsDisplayed()
    }

    @Test
    fun `inbox renders problems only filter chip`() {
        var toggled = false
        composeRule.setContent {
            TingTheme {
                InboxScreen(
                    alerts = emptyList(),
                    sources = emptyList(),
                    selectedSource = null,
                    onSelectSource = {},
                    onOpenAlert = {},
                    onDeleteAlert = {},
                    onClearAll = {},
                    onOpenSettings = {},
                    problemsOnly = false,
                    onToggleProblemsOnly = { toggled = true },
                )
            }
        }

        composeRule.onNodeWithTag("filter_chip_problems_only").assertIsDisplayed()
        composeRule.onNodeWithTag("filter_chip_problems_only").performClick()
        assertTrue(toggled)
    }

    @Test
    fun `inbox banner and setup health checklist display exact failedTopics from state`() {
        composeRule.setContent {
            TingTheme {
                InboxScreen(
                    alerts = emptyList(),
                    sources = emptyList(),
                    selectedSource = null,
                    onSelectSource = {},
                    onOpenAlert = {},
                    onDeleteAlert = {},
                    onClearAll = {},
                    onOpenSettings = {},
                    subscribedTopics = listOf("alerts", "proxmox", "backups"),
                    failedTopics = listOf("proxmox"),
                    subscriptionState = TopicSubscriptionState.FAILED,
                )
            }
        }

        composeRule
            .onNodeWithText("Failed to subscribe to 'proxmox'. Check network and retry.")
            .assertIsDisplayed()
        composeRule.onNodeWithText("Failed (proxmox)").assertExists()
    }

    @Test
    fun `multi-select drops stale alert ids removed from displayed list`() {
        val alert1 =
            AlertEntity(
                id = 1L,
                title = "Alert One",
                body = "Body 1",
                priority = "high",
                source = "gatus",
                url = "",
                receivedAtEpochMs = 2_000L,
            )
        val alert2 =
            AlertEntity(
                id = 2L,
                title = "Alert Two",
                body = "Body 2",
                priority = "low",
                source = "cron",
                url = "",
                receivedAtEpochMs = 1_000L,
            )
        var displayed by mutableStateOf(listOf(alert1, alert2))
        var markedReadIds: List<Long> = emptyList()

        composeRule.setContent {
            TingTheme {
                InboxScreen(
                    alerts = displayed,
                    sources = listOf("gatus", "cron"),
                    selectedSource = null,
                    onSelectSource = {},
                    onOpenAlert = {},
                    onDeleteAlert = {},
                    onMarkAlertsRead = { markedReadIds = it },
                    onClearAll = {},
                    onOpenSettings = {},
                )
            }
        }

        composeRule.onNodeWithTag("alert_item_1").performTouchInput { longClick() }
        composeRule.onNodeWithTag("alert_item_2").performClick()
        composeRule.onNodeWithText("2 selected").assertIsDisplayed()

        // Remove alert 2 from the live list while both are selected.
        composeRule.runOnIdle { displayed = listOf(alert1) }

        composeRule.onNodeWithText("1 selected").assertIsDisplayed()
        composeRule.onNodeWithTag("multi_select_mark_read_button").performClick()
        assertEquals(listOf(1L), markedReadIds)
    }
}
