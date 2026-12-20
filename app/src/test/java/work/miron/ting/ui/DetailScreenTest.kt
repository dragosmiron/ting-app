package work.miron.ting.ui

import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import work.miron.ting.data.AlertEntity
import work.miron.ting.ui.theme.TingTheme

@RunWith(RobolectricTestRunner::class)
class DetailScreenTest {
    @get:Rule
    val composeRule = createComposeRule()

    private fun alert(
        label: String,
        topic: String = "",
    ): AlertEntity =
        AlertEntity(
            id = 1L,
            title = "Labeled Alert",
            body = "Body",
            priority = "normal",
            source = "gatus",
            url = "https://example.com",
            receivedAtEpochMs = 1_000L,
            label = label,
            topic = topic,
        )

    @Test
    fun `renders label metadata at the bottom when non-blank`() {
        composeRule.setContent {
            TingTheme {
                DetailScreen(alert = alert("neo2"), onBack = {}, onDelete = {})
            }
        }

        val body = composeRule.onNodeWithTag("detail_body")
        val button = composeRule.onNodeWithTag("detail_open_url_button")
        val label = composeRule.onNodeWithTag("detail_label")
        body.assertIsDisplayed()
        button.assertIsDisplayed()
        label.assertIsDisplayed().assertTextEquals("Token: neo2")
        val labelStyle = label.firstTextStyle()
        assertTrue(labelStyle.fontSize.value < body.firstTextStyle().fontSize.value)
        assertEquals(FontFamily.Monospace, labelStyle.fontFamily)
        assertTrue(
            label.fetchSemanticsNode().boundsInRoot.top >=
                button.fetchSemanticsNode().boundsInRoot.bottom,
        )
        assertTrue(
            label.fetchSemanticsNode().boundsInRoot.top >=
                body.fetchSemanticsNode().boundsInRoot.bottom,
        )
    }

    @Test
    fun `omits label when label is blank`() {
        composeRule.setContent {
            TingTheme {
                DetailScreen(alert = alert(""), onBack = {}, onDelete = {})
            }
        }

        composeRule.onNodeWithTag("detail_body").assertIsDisplayed()
        composeRule.onNodeWithTag("detail_label").assertDoesNotExist()
        composeRule.onNodeWithTag("detail_topic").assertDoesNotExist()
    }

    @Test
    fun `renders topic metadata when non-blank`() {
        composeRule.setContent {
            TingTheme {
                DetailScreen(alert = alert("neo2", topic = "alerts"), onBack = {}, onDelete = {})
            }
        }

        val label = composeRule.onNodeWithTag("detail_label")
        val topic = composeRule.onNodeWithTag("detail_topic")
        label.assertIsDisplayed()
        topic.assertIsDisplayed().assertTextEquals("Topic: alerts")
        assertEquals(FontFamily.Monospace, topic.firstTextStyle().fontFamily)
        assertTrue(
            topic.fetchSemanticsNode().boundsInRoot.top >=
                label.fetchSemanticsNode().boundsInRoot.bottom,
        )
    }

    @Test
    fun `renders info priority badge on detail`() {
        composeRule.setContent {
            TingTheme {
                DetailScreen(
                    alert = alert("neo2").copy(priority = "info"),
                    onBack = {},
                    onDelete = {},
                )
            }
        }

        composeRule.onNodeWithTag("detail_priority_badge").assertIsDisplayed()
        composeRule.onNodeWithText("INFO").assertIsDisplayed()
    }

    @Test
    fun `renders urgent priority badge on detail`() {
        composeRule.setContent {
            TingTheme {
                DetailScreen(
                    alert = alert("neo2").copy(priority = "urgent"),
                    onBack = {},
                    onDelete = {},
                )
            }
        }

        composeRule.onNodeWithTag("detail_priority_badge").assertIsDisplayed()
        composeRule.onNodeWithText("URGENT").assertIsDisplayed()
    }

    private fun SemanticsNodeInteraction.firstTextStyle(): TextStyle {
        val results = mutableListOf<TextLayoutResult>()
        val action = fetchSemanticsNode().config[SemanticsActions.GetTextLayoutResult].action
        requireNotNull(action) { "Node does not expose GetTextLayoutResult" }
        action.invoke(results)
        return results.first().layoutInput.style
    }
}
