package work.miron.ting.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.DoneAll
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Badge
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.rememberSwipeToDismissBoxState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import work.miron.ting.config.TopicSubscriptionState
import work.miron.ting.data.AlertEntity
import work.miron.ting.data.AlertPriority
import work.miron.ting.ui.theme.priorityColors

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun InboxScreen(
    alerts: List<AlertEntity>,
    sources: List<String>,
    selectedSource: String?,
    onSelectSource: (String?) -> Unit,
    onOpenAlert: (Long) -> Unit,
    onDeleteAlert: (Long) -> Unit,
    onRestoreAlert: (AlertEntity) -> Unit = {},
    onClearAll: () -> Unit,
    onOpenSettings: () -> Unit,
    unreadCount: Int = 0,
    onMarkAllRead: () -> Unit = {},
    hasNotificationPermission: Boolean = true,
    onRequestNotificationPermission: () -> Unit = {},
    subscriptionState: TopicSubscriptionState = TopicSubscriptionState.SUBSCRIBED,
    onRetryTopicSubscription: () -> Unit = {},
    searchQuery: String = "",
    onSearchQueryChange: (String) -> Unit = {},
    unreadOnly: Boolean = false,
    onToggleUnreadOnly: () -> Unit = {},
    selectedPriority: AlertPriority? = null,
    onSelectPriority: (AlertPriority?) -> Unit = {},
    onClearFilters: () -> Unit = { onSelectSource(null) }
) {
    var showClearConfirm by remember { mutableStateOf(false) }
    var overflowExpanded by remember { mutableStateOf(false) }
    var searchExpanded by remember { mutableStateOf(false) }
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val listState = rememberLazyListState()
    var knownAlertIds by remember(selectedSource) { mutableStateOf(alerts.map { it.id }.toSet()) }
    var showJumpToNewest by remember(selectedSource) { mutableStateOf(false) }

    LaunchedEffect(alerts) {
        val currentIds = alerts.map { it.id }.toSet()
        val newestId = alerts.firstOrNull()?.id
        if (newestId != null && knownAlertIds.isNotEmpty() && newestId !in knownAlertIds) {
            if (listState.firstVisibleItemIndex > 0 || listState.firstVisibleItemScrollOffset > 0) {
                showJumpToNewest = true
            }
        }
        knownAlertIds = knownAlertIds + currentIds
    }

    LaunchedEffect(listState.firstVisibleItemIndex, listState.firstVisibleItemScrollOffset) {
        if (listState.firstVisibleItemIndex == 0 && listState.firstVisibleItemScrollOffset == 0) {
            showJumpToNewest = false
        }
    }

    LaunchedEffect(searchQuery, unreadOnly, selectedPriority, selectedSource) {
        listState.scrollToItem(0)
    }

    if (showClearConfirm) {
        AlertDialog(
            onDismissRequest = { showClearConfirm = false },
            title = { Text("Clear all alerts?") },
            text = { Text("This will permanently delete all saved alerts from this device.") },
            confirmButton = {
                TextButton(
                    onClick = {
                        showClearConfirm = false
                        onClearAll()
                    },
                    modifier = Modifier.testTag("confirm_clear_all_button")
                ) {
                    Text("Clear all")
                }
            },
            dismissButton = {
                TextButton(onClick = { showClearConfirm = false }) {
                    Text("Cancel")
                }
            }
        )
    }

    Scaffold(
        snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
        topBar = {
            TopAppBar(
                title = {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text("Ting")
                        if (unreadCount > 0) {
                            Badge(
                                modifier = Modifier.testTag("unread_count_pill")
                            ) {
                                Text(
                                    text = unreadCount.toString(),
                                    modifier = Modifier.padding(horizontal = 4.dp)
                                )
                            }
                        }
                    }
                },
                actions = {
                    IconButton(
                        onClick = {
                            if (searchExpanded) {
                                searchExpanded = false
                                onSearchQueryChange("")
                            } else {
                                searchExpanded = true
                            }
                        },
                        modifier = Modifier.testTag("inbox_search_button")
                    ) {
                        Icon(
                            imageVector = Icons.Default.Search,
                            contentDescription = "Search alerts"
                        )
                    }
                    if (unreadCount > 0) {
                        IconButton(
                            onClick = onMarkAllRead,
                            modifier = Modifier.testTag("mark_all_read_button")
                        ) {
                            Icon(
                                imageVector = Icons.Default.DoneAll,
                                contentDescription = "Mark all read"
                            )
                        }
                    }
                    IconButton(
                        onClick = onOpenSettings,
                        modifier = Modifier.testTag("settings_button")
                    ) {
                        Icon(
                            imageVector = Icons.Default.Settings,
                            contentDescription = "Settings"
                        )
                    }
                    if (alerts.isNotEmpty()) {
                        Box {
                            IconButton(
                                onClick = { overflowExpanded = true },
                                modifier = Modifier.testTag("inbox_overflow_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Default.MoreVert,
                                    contentDescription = "More options"
                                )
                            }
                            DropdownMenu(
                                expanded = overflowExpanded,
                                onDismissRequest = { overflowExpanded = false }
                            ) {
                                DropdownMenuItem(
                                    text = { Text("Clear all") },
                                    onClick = {
                                        overflowExpanded = false
                                        showClearConfirm = true
                                    },
                                    modifier = Modifier.testTag("clear_all_button")
                                )
                            }
                        }
                    }
                }
            )
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            if (!hasNotificationPermission) {
                InboxWarningBanner(
                    message = "Notifications are disabled. Grant permission to receive alert popups.",
                    actionLabel = "Grant permission",
                    onAction = onRequestNotificationPermission,
                    testTag = "permission_warning_banner"
                )
            }
            if (subscriptionState == TopicSubscriptionState.FAILED) {
                InboxWarningBanner(
                    message = "Failed to subscribe to 'alerts' topic. Check network and retry.",
                    actionLabel = "Retry subscribe",
                    onAction = onRetryTopicSubscription,
                    testTag = "subscription_warning_banner"
                )
            }

            if (searchExpanded || searchQuery.isNotEmpty()) {
                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = onSearchQueryChange,
                    placeholder = { Text("Search title, body, or source") },
                    singleLine = true,
                    trailingIcon = {
                        IconButton(
                            onClick = {
                                onSearchQueryChange("")
                                searchExpanded = false
                            },
                            modifier = Modifier.testTag("inbox_search_clear_button")
                        ) {
                            Icon(
                                imageVector = Icons.Default.Close,
                                contentDescription = "Clear search"
                            )
                        }
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 4.dp)
                        .testTag("inbox_search_input")
                )
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                FilterChip(
                    selected = unreadOnly,
                    onClick = onToggleUnreadOnly,
                    label = { Text("Unread") },
                    modifier = Modifier.testTag("filter_chip_unread")
                )
                AlertPriority.entries.forEach { priority ->
                    val label = priority.wireValue.replaceFirstChar { it.uppercase() }
                    FilterChip(
                        selected = selectedPriority == priority,
                        onClick = {
                            onSelectPriority(if (selectedPriority == priority) null else priority)
                        },
                        label = { Text(label) },
                        modifier = Modifier.testTag("filter_chip_priority_${priority.wireValue}")
                    )
                }
            }

            if (sources.isNotEmpty()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(horizontal = 16.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    FilterChip(
                        selected = selectedSource == null,
                        onClick = { onSelectSource(null) },
                        label = { Text("All") },
                        modifier = Modifier.testTag("source_chip_all")
                    )
                    sources.forEach { source ->
                        FilterChip(
                            selected = selectedSource == source,
                            onClick = {
                                onSelectSource(if (selectedSource == source) null else source)
                            },
                            label = {
                                Text(
                                    text = source,
                                    style = MaterialTheme.typography.labelMedium.copy(
                                        fontFamily = FontFamily.Monospace
                                    )
                                )
                            },
                            modifier = Modifier.testTag("source_chip_$source")
                        )
                    }
                }
            }

            val hasActiveFilters = searchQuery.isNotBlank() ||
                unreadOnly ||
                selectedPriority != null ||
                selectedSource != null

            if (alerts.isEmpty()) {
                val activeSource = selectedSource
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(24.dp)
                        .testTag(if (hasActiveFilters) "empty_filtered_inbox" else "empty_inbox"),
                    contentAlignment = Alignment.Center
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        val emptyTitle = when {
                            !hasActiveFilters -> "No alerts yet"
                            activeSource != null && !unreadOnly && selectedPriority == null && searchQuery.isBlank() ->
                                "No alerts for $activeSource"
                            else -> "No matching alerts"
                        }
                        Text(
                            text = emptyTitle,
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        if (hasActiveFilters) {
                            TextButton(
                                onClick = {
                                    searchExpanded = false
                                    onClearFilters()
                                },
                                modifier = Modifier.testTag("empty_state_clear_filter_button")
                            ) {
                                Text("Show all alerts")
                            }
                        } else {
                            Text(
                                text = "Send a test POST to your ting-server /notify endpoint to see alerts here.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                textAlign = TextAlign.Center
                            )
                        }
                    }
                }
            } else {
                Box(modifier = Modifier.fillMaxSize()) {
                    LazyColumn(
                        state = listState,
                        modifier = Modifier
                            .fillMaxSize()
                            .testTag("alerts_list"),
                        contentPadding = PaddingValues(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        items(alerts, key = { it.id }) { alert ->
                            AlertRow(
                                alert = alert,
                                onClick = { onOpenAlert(alert.id) },
                                onDismiss = {
                                    onDeleteAlert(alert.id)
                                    scope.launch {
                                        snackbarHostState.currentSnackbarData?.dismiss()
                                        val result = snackbarHostState.showSnackbar(
                                            message = "Alert deleted",
                                            actionLabel = "Undo",
                                            duration = SnackbarDuration.Short
                                        )
                                        if (result == SnackbarResult.ActionPerformed) {
                                            onRestoreAlert(alert)
                                        }
                                    }
                                }
                            )
                        }
                    }

                    if (showJumpToNewest) {
                        FilledTonalButton(
                            onClick = {
                                showJumpToNewest = false
                                scope.launch {
                                    listState.animateScrollToItem(0)
                                }
                            },
                            shape = CircleShape,
                            modifier = Modifier
                                .align(Alignment.TopCenter)
                                .padding(top = 12.dp)
                                .testTag("jump_to_newest_pill")
                        ) {
                            Icon(
                                imageVector = Icons.Default.ArrowUpward,
                                contentDescription = null,
                                modifier = Modifier
                                    .padding(end = 6.dp)
                                    .size(16.dp)
                            )
                            Text("Jump to newest")
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AlertRow(
    alert: AlertEntity,
    onClick: () -> Unit,
    onDismiss: () -> Unit
) {
    val dismissState = rememberSwipeToDismissBoxState(
        confirmValueChange = { value ->
            if (value == SwipeToDismissBoxValue.EndToStart) {
                onDismiss()
                true
            } else {
                false
            }
        }
    )

    SwipeToDismissBox(
        state = dismissState,
        enableDismissFromStartToEnd = false,
        backgroundContent = {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        color = MaterialTheme.colorScheme.errorContainer,
                        shape = MaterialTheme.shapes.medium
                    )
                    .padding(horizontal = 20.dp),
                contentAlignment = Alignment.CenterEnd
            ) {
                Icon(
                    imageVector = Icons.Default.Delete,
                    contentDescription = "Delete alert",
                    tint = MaterialTheme.colorScheme.onErrorContainer
                )
            }
        },
        modifier = Modifier.testTag("alert_item_${alert.id}")
    ) {
        Card(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(onClick = onClick),
            colors = if (alert.isRead) {
                CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.surfaceVariant
                        .copy(alpha = 0.35f)
                        .compositeOver(MaterialTheme.colorScheme.surface)
                )
            } else {
                CardDefaults.cardColors()
            },
            elevation = if (alert.isRead) {
                CardDefaults.cardElevation(defaultElevation = 0.dp)
            } else {
                CardDefaults.cardElevation()
            }
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .alpha(if (alert.isRead) 0.6f else 1f)
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (!alert.isRead) {
                        Box(
                            modifier = Modifier
                                .padding(end = 8.dp)
                                .size(8.dp)
                                .background(
                                    color = MaterialTheme.colorScheme.primary,
                                    shape = CircleShape
                                )
                                .testTag("unread_dot_${alert.id}")
                        )
                    }
                    Text(
                        text = alert.title,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = if (!alert.isRead) FontWeight.Bold else FontWeight.Normal,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    PriorityBadge(priority = alert.alertPriority)
                }

                if (alert.body.isNotBlank()) {
                    Text(
                        text = alert.body,
                        style = MaterialTheme.typography.bodyMedium,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = alert.source.ifBlank { "unknown" },
                        style = MaterialTheme.typography.labelMedium.copy(
                            fontFamily = FontFamily.Monospace
                        ),
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.testTag("alert_source_${alert.id}")
                    )
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        if (alert.url.isNotBlank()) {
                            Icon(
                                imageVector = Icons.Default.Link,
                                contentDescription = "Has link",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier
                                    .size(14.dp)
                                    .testTag("alert_link_icon_${alert.id}")
                            )
                        }
                        Text(
                            text = formatRelativeTimestamp(alert.receivedAtEpochMs),
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontFamily = FontFamily.Monospace
                            ),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.testTag("alert_timestamp_${alert.id}")
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun PriorityBadge(priority: AlertPriority) {
    val colors = priorityColors(priority)
    Badge(
        containerColor = colors.container,
        contentColor = colors.onContainer
    ) {
        Text(
            text = priority.wireValue.uppercase(),
            modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp)
        )
    }
}

@Composable
private fun InboxWarningBanner(
    message: String,
    actionLabel: String,
    onAction: () -> Unit,
    testTag: String
) {
    Card(
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.errorContainer
        ),
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 6.dp)
            .testTag(testTag)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = message,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onErrorContainer,
                modifier = Modifier.weight(1f)
            )
            TextButton(onClick = onAction) {
                Text(actionLabel)
            }
        }
    }
}
