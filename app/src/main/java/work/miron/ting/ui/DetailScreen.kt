package work.miron.ting.ui

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.MarkEmailUnread
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Snooze
import androidx.compose.material3.Badge
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import work.miron.ting.data.AlertEntity
import work.miron.ting.fcm.AndroidNotificationPresenter
import work.miron.ting.fcm.SnoozePreset
import work.miron.ting.fcm.loadAlertBitmap

val LocalAlertImageLoader =
    staticCompositionLocalOf<suspend (String) -> ImageBitmap?> {
        { url ->
            withContext(Dispatchers.IO) {
                loadAlertBitmap(url)?.asImageBitmap()
            }
        }
    }

private sealed interface AlertImageState {
    data object Loading : AlertImageState

    data class Loaded(
        val bitmap: ImageBitmap,
    ) : AlertImageState

    data object Error : AlertImageState
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DetailScreen(
    alert: AlertEntity?,
    onBack: () -> Unit,
    onDelete: (Long) -> Unit,
    onMarkUnread: (Long) -> Unit = {},
    isSourceMuted: Boolean = false,
    onMuteSource: (durationMs: Long?) -> Unit = {},
    onUnmuteSource: () -> Unit = {},
    onSnooze: (SnoozePreset) -> Unit = {},
    onCancelSnooze: () -> Unit = {},
) {
    val context = LocalContext.current
    val clipboardManager = LocalClipboardManager.current
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    var showMuteDialog by remember { mutableStateOf(false) }
    var showSnoozeDialog by remember { mutableStateOf(false) }

    if (showMuteDialog && alert != null && alert.source.isNotBlank()) {
        MuteDurationDialog(
            source = alert.source,
            onDismiss = { showMuteDialog = false },
            onSelectDuration = { durationMs ->
                onMuteSource(durationMs)
                showMuteDialog = false
            },
        )
    }

    if (showSnoozeDialog && alert != null) {
        SnoozeDurationDialog(
            onDismiss = { showSnoozeDialog = false },
            onSelectPreset = { preset ->
                onSnooze(preset)
                showSnoozeDialog = false
            },
        )
    }

    Scaffold(
        snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
        topBar = {
            TopAppBar(
                title = { Text("Alert Detail") },
                navigationIcon = {
                    IconButton(
                        onClick = onBack,
                        modifier = Modifier.testTag("detail_back_button"),
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = "Back",
                        )
                    }
                },
                actions = {
                    if (alert != null) {
                        if (alert.isRead) {
                            IconButton(
                                onClick = { onMarkUnread(alert.id) },
                                modifier = Modifier.testTag("detail_mark_unread_button"),
                            ) {
                                Icon(
                                    imageVector = Icons.Default.MarkEmailUnread,
                                    contentDescription = "Mark unread",
                                )
                            }
                        }
                        IconButton(
                            onClick = { showSnoozeDialog = true },
                            modifier = Modifier.testTag("detail_snooze_button"),
                        ) {
                            Icon(
                                imageVector = Icons.Default.Snooze,
                                contentDescription = "Snooze alert",
                            )
                        }
                        IconButton(
                            onClick = {
                                clipboardManager.setText(AnnotatedString(formatAlertShareText(alert)))
                                scope.launch {
                                    snackbarHostState.showSnackbar("Copied to clipboard")
                                }
                            },
                            modifier = Modifier.testTag("detail_copy_button"),
                        ) {
                            Icon(
                                imageVector = Icons.Default.ContentCopy,
                                contentDescription = "Copy alert",
                            )
                        }
                        IconButton(
                            onClick = {
                                runCatching {
                                    val sendIntent =
                                        Intent(Intent.ACTION_SEND).apply {
                                            type = "text/plain"
                                            putExtra(Intent.EXTRA_SUBJECT, alert.title)
                                            putExtra(Intent.EXTRA_TEXT, formatAlertShareText(alert))
                                        }
                                    context.startActivity(Intent.createChooser(sendIntent, "Share alert"))
                                }
                            },
                            modifier = Modifier.testTag("detail_share_button"),
                        ) {
                            Icon(
                                imageVector = Icons.Default.Share,
                                contentDescription = "Share alert",
                            )
                        }
                        IconButton(
                            onClick = { onDelete(alert.id) },
                            modifier = Modifier.testTag("detail_delete_button"),
                        ) {
                            Icon(
                                imageVector = Icons.Default.Delete,
                                contentDescription = "Delete alert",
                            )
                        }
                    }
                },
            )
        },
    ) { innerPadding ->
        if (alert == null) {
            Box(
                modifier =
                    Modifier
                        .fillMaxSize()
                        .padding(innerPadding),
                contentAlignment = Alignment.Center,
            ) {
                Text("Alert not found")
            }
            return@Scaffold
        }

        Column(
            modifier =
                Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
                    .padding(16.dp)
                    .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = alert.title,
                    style = MaterialTheme.typography.headlineSmall,
                    modifier =
                        Modifier
                            .weight(1f)
                            .testTag("detail_title"),
                )
                Box(modifier = Modifier.testTag("detail_priority_badge")) {
                    PriorityBadge(priority = alert.alertPriority)
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Top,
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = "Source: ${alert.source.ifBlank { "unknown" }}",
                        style =
                            MaterialTheme.typography.labelLarge.copy(
                                fontFamily = FontFamily.Monospace,
                            ),
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.testTag("detail_source"),
                    )
                    if (alert.source.isNotBlank()) {
                        if (isSourceMuted) {
                            TextButton(
                                onClick = onUnmuteSource,
                                modifier = Modifier.testTag("detail_unmute_source_button"),
                            ) {
                                Text("Unmute source")
                            }
                        } else {
                            TextButton(
                                onClick = { showMuteDialog = true },
                                modifier = Modifier.testTag("detail_mute_source_button"),
                            ) {
                                Text("Mute source")
                            }
                        }
                    }
                }
                Column(horizontalAlignment = Alignment.End) {
                    Text(
                        text = formatTimestamp(alert.receivedAtEpochMs),
                        style =
                            MaterialTheme.typography.labelMedium.copy(
                                fontFamily = FontFamily.Monospace,
                            ),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.testTag("detail_timestamp"),
                    )
                    Text(
                        text = formatRelativeTimestamp(alert.receivedAtEpochMs),
                        style =
                            MaterialTheme.typography.labelSmall.copy(
                                fontFamily = FontFamily.Monospace,
                            ),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.testTag("detail_relative_timestamp"),
                    )
                }
            }

            HorizontalDivider()

            if (alert.isResolved || alert.updateCount > 0) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (alert.isResolved) {
                        Badge(
                            containerColor = MaterialTheme.colorScheme.surfaceVariant,
                            contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.testTag("detail_resolved_badge"),
                        ) {
                            Text(
                                text = "Resolved",
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                            )
                        }
                    }
                    if (alert.updateCount > 0) {
                        Badge(
                            containerColor = MaterialTheme.colorScheme.tertiaryContainer,
                            contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
                            modifier = Modifier.testTag("detail_updated_badge"),
                        ) {
                            Text(
                                text = "Updated ${alert.updateCount}x",
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                            )
                        }
                    }
                }
            }

            if (alert.snoozedUntilEpochMs != null) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Badge(
                        containerColor = MaterialTheme.colorScheme.secondaryContainer,
                        contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                        modifier = Modifier.testTag("detail_snoozed_badge"),
                    ) {
                        Text(
                            text = formatSnoozedUntil(alert.snoozedUntilEpochMs),
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                        )
                    }
                    TextButton(
                        onClick = onCancelSnooze,
                        modifier = Modifier.testTag("detail_cancel_snooze_button"),
                    ) {
                        Text("Cancel snooze")
                    }
                }
            }

            val bodyText = alert.body.ifBlank { "(No body)" }
            val linkColor = MaterialTheme.colorScheme.primary
            val urlRanges = remember(bodyText) { extractUrlRanges(bodyText) }
            val bodyContent: @Composable () -> Unit = {
                val annotatedBody =
                    remember(bodyText, linkColor, urlRanges) {
                        buildLinkifiedBody(
                            text = bodyText,
                            linkColor = linkColor,
                            urlRanges = urlRanges,
                            onOpenUrl = { url ->
                                runCatching {
                                    val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url))
                                    context.startActivity(intent)
                                }
                            },
                        )
                    }
                Text(
                    text = annotatedBody,
                    style = MaterialTheme.typography.bodyLarge,
                    modifier = Modifier.testTag("detail_body"),
                )
            }
            if (urlRanges.isEmpty()) {
                SelectionContainer {
                    bodyContent()
                }
            } else {
                bodyContent()
            }

            if (alert.imageUrl.isNotBlank()) {
                val imageLoader = LocalAlertImageLoader.current
                var imageState by remember(alert.imageUrl) {
                    mutableStateOf<AlertImageState>(AlertImageState.Loading)
                }
                LaunchedEffect(alert.imageUrl) {
                    imageState = AlertImageState.Loading
                    val loaded = runCatching { imageLoader(alert.imageUrl) }.getOrNull()
                    imageState =
                        if (loaded != null) {
                            AlertImageState.Loaded(loaded)
                        } else {
                            AlertImageState.Error
                        }
                }
                when (val state = imageState) {
                    AlertImageState.Loading -> {
                        LinearProgressIndicator(
                            modifier =
                                Modifier
                                    .fillMaxWidth()
                                    .testTag("detail_image_loading"),
                        )
                    }
                    is AlertImageState.Loaded -> {
                        Image(
                            bitmap = state.bitmap,
                            contentDescription = "Alert image preview",
                            contentScale = ContentScale.FillWidth,
                            modifier =
                                Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(8.dp))
                                    .testTag("detail_image_preview"),
                        )
                    }
                    AlertImageState.Error -> {
                        Surface(
                            color = MaterialTheme.colorScheme.surfaceVariant,
                            shape = RoundedCornerShape(8.dp),
                            modifier =
                                Modifier
                                    .fillMaxWidth()
                                    .testTag("detail_image_error"),
                        ) {
                            Text(
                                text = "Image preview unavailable",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(12.dp),
                            )
                        }
                    }
                }
            }

            if (AndroidNotificationPresenter.isSafeHttpUrl(alert.url)) {
                Button(
                    onClick = {
                        runCatching {
                            val intent = Intent(Intent.ACTION_VIEW, Uri.parse(alert.url.trim()))
                            context.startActivity(intent)
                        }
                    },
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .testTag("detail_open_url_button"),
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.OpenInNew,
                        contentDescription = null,
                        modifier = Modifier.padding(end = 8.dp),
                    )
                    Text("Open URL")
                }
            }

            if (alert.label.isNotBlank()) {
                Text(
                    text = "Label: ${alert.label}",
                    style =
                        MaterialTheme.typography.labelSmall.copy(
                            fontFamily = FontFamily.Monospace,
                        ),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.testTag("detail_label"),
                )
            }
        }
    }
}

fun formatAlertShareText(alert: AlertEntity): String =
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

data class UrlRange(
    val url: String,
    val start: Int,
    val endExclusive: Int,
)

private val URL_REGEX = Regex("""https?://[^\s<>"']+""")
private val TRAILING_PUNCTUATION = setOf('.', ',', ';', ':', '!', '?', ']', '}')

fun extractUrlRanges(text: String): List<UrlRange> {
    if (text.isEmpty()) return emptyList()
    return URL_REGEX
        .findAll(text)
        .mapNotNull { match ->
            var end = match.range.last + 1
            while (end > match.range.first) {
                val lastChar = text[end - 1]
                if (lastChar in TRAILING_PUNCTUATION) {
                    end--
                } else if (lastChar == ')') {
                    val candidate = text.substring(match.range.first, end)
                    val openParens = candidate.count { it == '(' }
                    val closeParens = candidate.count { it == ')' }
                    if (closeParens > openParens) {
                        end--
                    } else {
                        break
                    }
                } else {
                    break
                }
            }
            val url = text.substring(match.range.first, end)
            if (url == "http://" || url == "https://") null else UrlRange(url, match.range.first, end)
        }.toList()
}

fun buildLinkifiedBody(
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
