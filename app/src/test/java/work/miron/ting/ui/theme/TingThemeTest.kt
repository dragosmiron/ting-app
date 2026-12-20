package work.miron.ting.ui.theme

import android.os.Build
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.test.junit4.createComposeRule
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import work.miron.ting.data.AlertPriority

@RunWith(RobolectricTestRunner::class)
class TingThemeTest {
    @get:Rule
    val composeRule = createComposeRule()

    @Test
    @Config(sdk = [Build.VERSION_CODES.R])
    fun `falls back to neutral light and dark palettes on pre-Android 12`() {
        var lightScheme: ColorScheme? = null
        var darkScheme: ColorScheme? = null

        composeRule.setContent {
            TingTheme(darkTheme = false, dynamicColor = true) {
                lightScheme = MaterialTheme.colorScheme
            }
            TingTheme(darkTheme = true, dynamicColor = true) {
                darkScheme = MaterialTheme.colorScheme
            }
        }

        val light = requireNotNull(lightScheme)
        val dark = requireNotNull(darkScheme)

        assertTrue(light.background.luminance() > dark.background.luminance())
        assertTrue(light.surface.luminance() > dark.surface.luminance())
        assertNotEquals(light.primary, dark.primary)
        assertNotEquals(light.error, light.primary)
    }

    @Test
    @Config(sdk = [Build.VERSION_CODES.S])
    fun `supports dynamic color on Android 12 plus in light and dark mode`() {
        var lightScheme: ColorScheme? = null
        var darkScheme: ColorScheme? = null

        composeRule.setContent {
            TingTheme(darkTheme = false, dynamicColor = true) {
                lightScheme = MaterialTheme.colorScheme
            }
            TingTheme(darkTheme = true, dynamicColor = true) {
                darkScheme = MaterialTheme.colorScheme
            }
        }

        val light = requireNotNull(lightScheme)
        val dark = requireNotNull(darkScheme)

        assertTrue(light.background.luminance() > dark.background.luminance())
        assertTrue(dark.onBackground.luminance() > dark.background.luminance())
    }

    @Test
    fun `maps priority levels to semantic accent and container colors in light and dark themes`() {
        var lightScheme: ColorScheme? = null
        var lightHigh: PriorityColors? = null
        var lightNormal: PriorityColors? = null
        var lightLow: PriorityColors? = null
        var lightInfo: PriorityColors? = null
        var lightUrgent: PriorityColors? = null

        var darkScheme: ColorScheme? = null
        var darkHigh: PriorityColors? = null
        var darkNormal: PriorityColors? = null
        var darkLow: PriorityColors? = null
        var darkInfo: PriorityColors? = null
        var darkUrgent: PriorityColors? = null

        composeRule.setContent {
            TingTheme(darkTheme = false, dynamicColor = false) {
                lightScheme = MaterialTheme.colorScheme
                lightHigh = priorityColors(AlertPriority.HIGH)
                lightNormal = priorityColors(AlertPriority.NORMAL)
                lightLow = priorityColors(AlertPriority.LOW)
                lightInfo = priorityColors(AlertPriority.INFO)
                lightUrgent = priorityColors(AlertPriority.URGENT)
            }
            TingTheme(darkTheme = true, dynamicColor = false) {
                darkScheme = MaterialTheme.colorScheme
                darkHigh = priorityColors(AlertPriority.HIGH)
                darkNormal = priorityColors(AlertPriority.NORMAL)
                darkLow = priorityColors(AlertPriority.LOW)
                darkInfo = priorityColors(AlertPriority.INFO)
                darkUrgent = priorityColors(AlertPriority.URGENT)
            }
        }

        val cases =
            listOf(
                listOf(lightScheme, lightHigh, lightNormal, lightLow, lightInfo, lightUrgent),
                listOf(darkScheme, darkHigh, darkNormal, darkLow, darkInfo, darkUrgent),
            )
        for (case in cases) {
            val colorScheme = requireNotNull(case[0] as ColorScheme?)
            val highColors = requireNotNull(case[1] as PriorityColors?)
            val normalColors = requireNotNull(case[2] as PriorityColors?)
            val lowColors = requireNotNull(case[3] as PriorityColors?)
            val infoColors = requireNotNull(case[4] as PriorityColors?)
            val urgentColors = requireNotNull(case[5] as PriorityColors?)

            assertEquals(colorScheme.error, highColors.accent)
            assertEquals(colorScheme.errorContainer, highColors.container)
            assertEquals(colorScheme.onErrorContainer, highColors.onContainer)

            assertEquals(colorScheme.primary, normalColors.accent)
            assertEquals(colorScheme.primaryContainer, normalColors.container)
            assertEquals(colorScheme.onPrimaryContainer, normalColors.onContainer)

            assertEquals(colorScheme.outline, lowColors.accent)
            assertEquals(colorScheme.onSurface.copy(alpha = 0.14f), lowColors.container)
            assertEquals(colorScheme.onSurfaceVariant, lowColors.onContainer)

            assertEquals(colorScheme.outlineVariant, infoColors.accent)
            assertEquals(colorScheme.surfaceVariant, infoColors.container)
            assertEquals(colorScheme.onSurfaceVariant, infoColors.onContainer)

            assertEquals(colorScheme.error, urgentColors.accent)
            assertEquals(colorScheme.error, urgentColors.container)
            assertEquals(colorScheme.onError, urgentColors.onContainer)

            assertNotEquals(highColors.accent, normalColors.accent)
            assertNotEquals(normalColors.accent, lowColors.accent)
            assertNotEquals(highColors.accent, lowColors.accent)
        }
    }
}
