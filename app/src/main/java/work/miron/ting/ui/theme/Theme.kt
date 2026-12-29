package work.miron.ting.ui.theme

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import work.miron.ting.data.AlertPriority

fun AnnotatedString.Builder.appendTingBrand() {
    withStyle(
        SpanStyle(
            fontFamily = FontFamily.Monospace,
            fontWeight = FontWeight.SemiBold,
        ),
    ) {
        append("ting")
    }
}

private val NeutralLightColors =
    lightColorScheme(
        primary = Color(0xFF395678),
        onPrimary = Color(0xFFFFFFFF),
        primaryContainer = Color(0xFFD3E4FF),
        onPrimaryContainer = Color(0xFF001C38),
        secondary = Color(0xFF535F70),
        onSecondary = Color(0xFFFFFFFF),
        secondaryContainer = Color(0xFFD7E3F7),
        onSecondaryContainer = Color(0xFF101C2B),
        background = Color(0xFFF8F9FC),
        onBackground = Color(0xFF191C20),
        surface = Color(0xFFF8F9FC),
        onSurface = Color(0xFF191C20),
        surfaceVariant = Color(0xFFE0E2EC),
        onSurfaceVariant = Color(0xFF43474E),
        outline = Color(0xFF74777F),
        error = Color(0xFFBA1A1A),
        onError = Color(0xFFFFFFFF),
        errorContainer = Color(0xFFFFDAD6),
        onErrorContainer = Color(0xFF410002),
    )

private val NeutralDarkColors =
    darkColorScheme(
        primary = Color(0xFFA2C9FE),
        onPrimary = Color(0xFF00325A),
        primaryContainer = Color(0xFF1D4875),
        onPrimaryContainer = Color(0xFFD3E4FF),
        secondary = Color(0xFFBBC7DB),
        onSecondary = Color(0xFF253140),
        secondaryContainer = Color(0xFF3C4858),
        onSecondaryContainer = Color(0xFFD7E3F7),
        background = Color(0xFF111318),
        onBackground = Color(0xFFE2E2E9),
        surface = Color(0xFF111318),
        onSurface = Color(0xFFE2E2E9),
        surfaceVariant = Color(0xFF43474E),
        onSurfaceVariant = Color(0xFFC4C6D0),
        outline = Color(0xFF8E9099),
        error = Color(0xFFFFB4AB),
        onError = Color(0xFF690005),
        errorContainer = Color(0xFF93000A),
        onErrorContainer = Color(0xFFFFDAD6),
    )

@Composable
fun TingTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    dynamicColor: Boolean = true,
    content: @Composable () -> Unit,
) {
    val context = LocalContext.current
    val colorScheme =
        when {
            dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {
                if (darkTheme) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
            }
            darkTheme -> NeutralDarkColors
            else -> NeutralLightColors
        }

    MaterialTheme(
        colorScheme = colorScheme,
        content = content,
    )
}

@Immutable
data class PriorityColors(
    val accent: Color,
    val container: Color,
    val onContainer: Color,
)

@Composable
fun priorityColors(priority: AlertPriority): PriorityColors {
    val scheme = MaterialTheme.colorScheme
    return when (priority) {
        AlertPriority.INFO ->
            PriorityColors(
                accent = scheme.outlineVariant,
                container = scheme.surfaceVariant,
                onContainer = scheme.onSurfaceVariant,
            )
        AlertPriority.URGENT ->
            PriorityColors(
                accent = scheme.error,
                container = scheme.error,
                onContainer = scheme.onError,
            )
        AlertPriority.HIGH ->
            PriorityColors(
                accent = scheme.error,
                container = scheme.errorContainer,
                onContainer = scheme.onErrorContainer,
            )
        AlertPriority.NORMAL ->
            PriorityColors(
                accent = scheme.primary,
                container = scheme.primaryContainer,
                onContainer = scheme.onPrimaryContainer,
            )
        AlertPriority.LOW ->
            PriorityColors(
                accent = scheme.outline,
                container = scheme.onSurface.copy(alpha = 0.14f),
                onContainer = scheme.onSurfaceVariant,
            )
    }
}
