package work.miron.ting.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextDecoration
import work.miron.ting.data.AlertEntity

internal fun pluralizeAlerts(count: Int): String = if (count == 1) "1 alert" else "$count alerts"

internal fun formatAlertShareText(alert: AlertEntity): String =
    buildString {
        append(alert.title)
        if (alert.source.isNotBlank()) {
            append("\nSource: ").append(alert.source)
        }
        append("\nPriority: ").append(alert.alertPriority.wireValue)
        if (alert.body.isNotBlank()) {
            append("\n\n").append(alert.body)
        }
        if (alert.url.isNotBlank()) {
            append("\n\n").append(alert.url)
        }
    }

internal data class UrlRange(
    val url: String,
    val start: Int,
    val endExclusive: Int,
)

private val URL_REGEX = Regex("""https?://[^\s<>"']+""")
private val TRAILING_PUNCTUATION = setOf('.', ',', ';', ':', '!', '?', ']', '}')

internal fun extractUrlRanges(text: String): List<UrlRange> {
    if (text.isEmpty()) return emptyList()
    return URL_REGEX
        .findAll(text)
        .mapNotNull { match ->
            var end = match.range.last + 1
            while (end > match.range.first) {
                val lastChar = text[end - 1]
                val candidate = text.substring(match.range.first, end)
                val trimsParen = lastChar == ')' && candidate.count { it == ')' } > candidate.count { it == '(' }
                if (lastChar !in TRAILING_PUNCTUATION && !trimsParen) break
                end--
            }
            val url = text.substring(match.range.first, end)
            if (url == "http://" || url == "https://") null else UrlRange(url, match.range.first, end)
        }.toList()
}

internal fun buildLinkifiedBody(
    text: String,
    linkColor: Color,
    urlRanges: List<UrlRange> = extractUrlRanges(text),
    onOpenUrl: (String) -> Unit,
): AnnotatedString =
    buildAnnotatedString {
        append(text)
        val linkStyles =
            TextLinkStyles(
                style =
                    SpanStyle(
                        color = linkColor,
                        textDecoration = TextDecoration.Underline,
                    ),
            )
        urlRanges.forEach { range ->
            addLink(
                url =
                    LinkAnnotation.Url(
                        url = range.url,
                        styles = linkStyles,
                        linkInteractionListener = { onOpenUrl(range.url) },
                    ),
                start = range.start,
                end = range.endExclusive,
            )
        }
    }
