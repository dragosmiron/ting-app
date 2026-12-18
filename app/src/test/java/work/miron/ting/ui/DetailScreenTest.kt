package work.miron.ting.ui

import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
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

    private fun alert(label: String): AlertEntity =
        AlertEntity(
            id = 1L,
            title = "Labeled Alert",
            body = "Body",
            priority = "normal",
            source = "gatus",
            url = "",
            receivedAtEpochMs = 1_000L,
            label = label,
        )

    @Test
    fun `renders label as small monospace metadata below body when non-blank`() {
        composeRule.setContent {
            TingTheme {
                DetailScreen(alert = alert("neo2"), onBack = {}, onDelete = {})
            }
        }

        val body = composeRule.onNodeWithTag("detail_body")
        val label = composeRule.onNodeWithTag("detail_label")
        body.assertIsDisplayed()
        label.assertIsDisplayed().assertTextEquals("Label: neo2")

        val labelStyle = label.firstTextStyle()
        assertTrue(labelStyle.fontSize.value < body.firstTextStyle().fontSize.value)
        assertEquals(FontFamily.Monospace, labelStyle.fontFamily)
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
    }

    private fun SemanticsNodeInteraction.firstTextStyle(): TextStyle {
        val results = mutableListOf<TextLayoutResult>()
        val action = fetchSemanticsNode().config[SemanticsActions.GetTextLayoutResult].action
        requireNotNull(action) { "Node does not expose GetTextLayoutResult" }
        action.invoke(results)
        return results.first().layoutInput.style
    }
}
