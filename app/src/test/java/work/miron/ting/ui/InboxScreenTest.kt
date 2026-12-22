package work.miron.ting.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeDown
import androidx.compose.ui.test.swipeUp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import work.miron.ting.config.TopicSubscriptionState
import work.miron.ting.data.AlertEntity
import work.miron.ting.data.AlertPriority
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
                    onArchiveAll = {},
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
                    onArchiveAll = {},
                    onOpenSettings = {},
                )
            }
        }

        composeRule.onNodeWithText("Pipe Burst").assertIsDisplayed()
        composeRule.onNodeWithText("URGENT").assertIsDisplayed()
    }

    @Test
    fun `inbox omits problems only chip and supports multi-select priority chips`() {
        var selectedPriorities by mutableStateOf(emptySet<AlertPriority>())
        composeRule.setContent {
            TingTheme {
                InboxScreen(
                    alerts = emptyList(),
                    sources = emptyList(),
                    selectedSource = null,
                    onSelectSource = {},
                    onOpenAlert = {},
                    onDeleteAlert = {},
                    onArchiveAll = {},
                    onOpenSettings = {},
                    selectedPriorities = selectedPriorities,
                    onTogglePriority = { priority ->
                        selectedPriorities =
                            if (priority in selectedPriorities) {
                                selectedPriorities - priority
                            } else {
                                selectedPriorities + priority
                            }
                    },
                )
            }
        }

        composeRule.onNodeWithTag("filter_chip_problems_only").assertDoesNotExist()
        composeRule.onNodeWithTag("filter_chip_priority_high").performClick()
        composeRule.onNodeWithTag("filter_chip_priority_urgent").performClick()

        assertEquals(setOf(AlertPriority.HIGH, AlertPriority.URGENT), selectedPriorities)
        composeRule.onNodeWithTag("filter_chip_priority_high").assertIsSelected()
        composeRule.onNodeWithTag("filter_chip_priority_urgent").assertIsSelected()
        composeRule.onNodeWithTag("filter_chip_priority_low").assertIsNotSelected()

        composeRule.onNodeWithTag("filter_chip_priority_high").performClick()
        assertEquals(setOf(AlertPriority.URGENT), selectedPriorities)
        composeRule.onNodeWithTag("filter_chip_priority_high").assertIsNotSelected()
        composeRule.onNodeWithTag("filter_chip_priority_urgent").assertIsSelected()
    }

    @Test
    fun `filter header hides on scroll down and returns on scroll up`() {
        val manyAlerts =
            (1..30).map { i ->
                AlertEntity(
                    id = i.toLong(),
                    title = "Alert $i",
                    body = "Body line for alert $i",
                    priority = "normal",
                    source = "gatus",
                    url = "",
                    receivedAtEpochMs = (100 - i).toLong(),
                )
            }
        composeRule.setContent {
            TingTheme {
                InboxScreen(
                    alerts = manyAlerts,
                    sources = listOf("gatus", "cron"),
                    selectedSource = null,
                    onSelectSource = {},
                    onOpenAlert = {},
                    onDeleteAlert = {},
                    onArchiveAll = {},
                    onOpenSettings = {},
                )
            }
        }

        val initialHeight =
            composeRule
                .onNodeWithTag("inbox_filter_header")
                .fetchSemanticsNode()
                .boundsInRoot
                .height
        assertTrue("Expected filter header to start visible", initialHeight > 0f)

        composeRule.onNodeWithTag("alerts_list").performTouchInput { swipeUp() }
        composeRule.waitForIdle()
        val hiddenHeight =
            composeRule
                .onNodeWithTag("inbox_filter_header")
                .fetchSemanticsNode()
                .boundsInRoot
                .height
        assertTrue(
            "Expected filter header to shrink/hide on scroll down ($hiddenHeight vs $initialHeight)",
            hiddenHeight < initialHeight,
        )

        composeRule.onNodeWithTag("alerts_list").performTouchInput { swipeDown(endY = centerY + 200f) }
        composeRule.waitForIdle()
        val restoredHeight =
            composeRule
                .onNodeWithTag("inbox_filter_header")
                .fetchSemanticsNode()
                .boundsInRoot
                .height
        assertTrue(
            "Expected filter header to return on scroll up ($restoredHeight vs $hiddenHeight)",
            restoredHeight > hiddenHeight,
        )
    }

    @Test
    fun `filter header recovers immediately after shrinking while hidden`() {
        val manyAlerts =
            (1..30).map { i ->
                AlertEntity(
                    id = i.toLong(),
                    title = "Alert $i",
                    body = "Body line for alert $i",
                    priority = "normal",
                    source = "gatus",
                    url = "",
                    receivedAtEpochMs = (100 - i).toLong(),
                )
            }
        var sources by mutableStateOf(listOf("gatus", "cron"))
        composeRule.setContent {
            TingTheme {
                InboxScreen(
                    alerts = manyAlerts,
                    sources = sources,
                    selectedSource = null,
                    onSelectSource = {},
                    onOpenAlert = {},
                    onDeleteAlert = {},
                    onArchiveAll = {},
                    onOpenSettings = {},
                )
            }
        }

        // Scroll down to hide the 2-row header (Priority + Source chips).
        composeRule.onNodeWithTag("alerts_list").performTouchInput { swipeUp() }
        composeRule.waitForIdle()

        // Drop the Source row while hidden so the header shrinks to 1 row.
        composeRule.runOnIdle { sources = emptyList() }
        composeRule.waitForIdle()

        val hiddenAfterShrink =
            composeRule
                .onNodeWithTag("inbox_filter_header")
                .fetchSemanticsNode()
                .boundsInRoot
                .height

        // A small upward drag should immediately begin revealing the shorter header.
        composeRule.onNodeWithTag("alerts_list").performTouchInput {
            down(center)
            moveBy(Offset(0f, 30f))
            up()
        }
        composeRule.waitForIdle()

        val revealedHeight =
            composeRule
                .onNodeWithTag("inbox_filter_header")
                .fetchSemanticsNode()
                .boundsInRoot
                .height
        assertTrue(
            "Expected header to start revealing immediately after shrink ($revealedHeight vs $hiddenAfterShrink)",
            revealedHeight > hiddenAfterShrink,
        )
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
                    onArchiveAll = {},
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
                    onArchiveAll = {},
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
}
