package work.miron.ting.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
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
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.MarkEmailRead
import androidx.compose.material.icons.filled.MarkEmailUnread
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.NotificationsOff
import androidx.compose.material.icons.filled.RadioButtonUnchecked
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.SelectAll
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Snooze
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
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import work.miron.ting.config.TingPreferences
import work.miron.ting.config.TopicSubscriptionState
import work.miron.ting.data.AlertEntity
import work.miron.ting.data.AlertPriority
import work.miron.ting.fcm.ServerHeartbeatStatus
import work.miron.ting.fcm.SnoozePreset
import work.miron.ting.fcm.updateInstruction
import work.miron.ting.ui.theme.appendTingBrand
import work.miron.ting.ui.theme.priorityColors
import kotlin.math.roundToInt

private const val READ_ALERT_ALPHA = 0.6f

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun InboxScreen(
    alerts: List<AlertEntity>,
    sources: List<String>,
    selectedSource: String?,
    onSelectSource: (String?) -> Unit,
    onOpenAlert: (Long) -> Unit,
    onToggleRead: (AlertEntity) -> Unit = {},
    onMarkAlertsRead: (List<Long>) -> Unit = {},
    onMarkAlertsUnread: (List<Long>) -> Unit = {},
    onDeleteAlert: (Long) -> Unit,
    onDeleteAlerts: (List<Long>) -> Unit = {},
    onRestoreAlert: (AlertEntity) -> Unit = {},
    onRestoreAlerts: (List<AlertEntity>) -> Unit = {},
    onArchiveAll: () -> Unit,
    onOpenSettings: () -> Unit,
    archivedCount: Int = 0,
    onOpenArchived: () -> Unit = {},
    unreadCount: Int = 0,
    onMarkAllRead: () -> Unit = {},
    hasNotificationPermission: Boolean = true,
    onRequestNotificationPermission: () -> Unit = {},
    hasExactAlarmPermission: Boolean = true,
    onRequestExactAlarmPermission: () -> Unit = {},
    serverHeartbeats: List<ServerHeartbeatStatus> = emptyList(),
    heartbeatBaselineStale: Boolean = false,
    hasFirebaseConfig: Boolean = true,
    subscribedTopics: List<String> = listOf(TingPreferences.DEFAULT_TOPIC),
    failedTopics: List<String> = emptyList(),
    subscriptionState: TopicSubscriptionState = TopicSubscriptionState.SUBSCRIBED,
    onRetryTopicSubscription: () -> Unit = {},
    searchQuery: String = "",
    onSearchQueryChange: (String) -> Unit = {},
    unreadOnly: Boolean = false,
    onToggleUnreadOnly: () -> Unit = {},
    selectedPriorities: Set<AlertPriority> = emptySet(),
    onTogglePriority: (AlertPriority) -> Unit = {},
    onClearFilters: () -> Unit = { onSelectSource(null) },
    mutedSources: Set<String> = emptySet(),
    onMuteSource: (source: String, durationMs: Long?) -> Unit = { _, _ -> },
    onUnmuteSource: (String) -> Unit = {},
    onSnoozeAlert: (AlertEntity, SnoozePreset) -> Unit = { _, _ -> },
) {
    var showArchiveAllConfirm by remember { mutableStateOf(false) }
    var overflowExpanded by remember { mutableStateOf(false) }
    var selectedIds by remember { mutableStateOf<Set<Long>>(emptySet()) }
    val validSelectedIds =
        remember(selectedIds, alerts) {
            val liveIds = alerts.mapTo(mutableSetOf()) { it.id }
            selectedIds.intersect(liveIds)
        }
    val isMultiSelect = validSelectedIds.isNotEmpty()
    var searchExpanded by remember { mutableStateOf(false) }
    var muteDialogSource by remember { mutableStateOf<String?>(null) }
    var snoozeDialogAlert by remember { mutableStateOf<AlertEntity?>(null) }
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val listState = rememberLazyListState()
    var filterHeaderHeightPx by remember { mutableFloatStateOf(0f) }
    var filterHeaderOffsetPx by remember { mutableFloatStateOf(0f) }
    val filterHeaderNestedScrollConnection =
        remember {
            object : NestedScrollConnection {
                override fun onPreScroll(
                    available: Offset,
                    source: NestedScrollSource,
                ): Offset {
                    if (filterHeaderHeightPx <= 0f) {
                        filterHeaderOffsetPx = 0f
                        return Offset.Zero
                    }
                    val delta = available.y
                    if (delta != 0f) {
                        filterHeaderOffsetPx =
                            (filterHeaderOffsetPx + delta).coerceIn(-filterHeaderHeightPx, 0f)
                    }
                    return Offset.Zero
                }
            }
        }
    var knownAlertIds by remember(searchQuery, unreadOnly, selectedPriorities, selectedSource) {
        mutableStateOf(alerts.map { it.id }.toSet())
    }
    var showJumpToNewest by remember(searchQuery, unreadOnly, selectedPriorities, selectedSource) {
        mutableStateOf(false)
    }

    BackHandler(enabled = isMultiSelect) {
        selectedIds = emptySet()
    }

    LaunchedEffect(alerts) {
        if (alerts.isEmpty()) {
            filterHeaderOffsetPx = 0f
        }
        val currentIds = alerts.map { it.id }.toSet()
        val newestId = alerts.firstOrNull()?.id
        val isAtTop = listState.firstVisibleItemIndex == 0 && listState.firstVisibleItemScrollOffset == 0
        val hasNewAlert = newestId != null && knownAlertIds.isNotEmpty() && newestId !in knownAlertIds
        if (hasNewAlert && !isAtTop) {
            showJumpToNewest = true
        }
        knownAlertIds = if (isAtTop) currentIds else knownAlertIds + currentIds
    }

    LaunchedEffect(listState.firstVisibleItemIndex, listState.firstVisibleItemScrollOffset) {
        if (listState.firstVisibleItemIndex == 0 && listState.firstVisibleItemScrollOffset == 0) {
            showJumpToNewest = false
            filterHeaderOffsetPx = 0f
        }
    }

    // Skip the first composition so returning from Detail keeps the restored scroll position.
    var filtersInitialized by remember { mutableStateOf(false) }
    LaunchedEffect(searchQuery, unreadOnly, selectedPriorities, selectedSource) {
        if (filtersInitialized) {
            filterHeaderOffsetPx = 0f
            listState.scrollToItem(0)
        }
        filtersInitialized = true
    }

    val hasActiveFilters =
        searchQuery.isNotBlank() ||
            unreadOnly ||
            selectedPriorities.isNotEmpty() ||
            selectedSource != null

    InboxDialogs(
        muteDialogSource = muteDialogSource,
        onDismissMuteDialog = { muteDialogSource = null },
        onMuteSource = { sourceToMute, durationMs ->
            onMuteSource(sourceToMute, durationMs)
            muteDialogSource = null
        },
        snoozeDialogAlert = snoozeDialogAlert,
        onDismissSnoozeDialog = { snoozeDialogAlert = null },
        onSnoozeAlert = { alertToSnooze, preset ->
            onSnoozeAlert(alertToSnooze, preset)
            snoozeDialogAlert = null
        },
        showArchiveAllConfirm = showArchiveAllConfirm,
        hasActiveFilters = hasActiveFilters,
        onDismissArchiveAll = { showArchiveAllConfirm = false },
        onConfirmArchiveAll = {
            showArchiveAllConfirm = false
            onArchiveAll()
        },
    )

    val archiveWithUndo: (List<AlertEntity>) -> Unit = { deletedAlerts ->
        if (deletedAlerts.isNotEmpty()) {
            if (deletedAlerts.size == 1) {
                onDeleteAlert(deletedAlerts.first().id)
            } else {
                onDeleteAlerts(deletedAlerts.map { it.id })
            }
            scope.launch {
                snackbarHostState.currentSnackbarData?.dismiss()
                val message =
                    if (deletedAlerts.size == 1) {
                        "Alert archived"
                    } else {
                        "${deletedAlerts.size} alerts archived"
                    }
                val result =
                    snackbarHostState.showSnackbar(
                        message = message,
                        actionLabel = "Undo",
                        duration = SnackbarDuration.Short,
                    )
                if (result == SnackbarResult.ActionPerformed) {
                    if (deletedAlerts.size == 1) {
                        onRestoreAlert(deletedAlerts.first())
                    } else {
                        onRestoreAlerts(deletedAlerts)
                    }
                }
            }
        }
    }

    Scaffold(
        snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
        topBar = {
            if (isMultiSelect) {
                MultiSelectTopAppBar(
                    selectedCount = validSelectedIds.size,
                    onClose = { selectedIds = emptySet() },
                    onSelectAll = { selectedIds = alerts.map { it.id }.toSet() },
                    onMarkRead = {
                        val ids = validSelectedIds.toList()
                        selectedIds = emptySet()
                        onMarkAlertsRead(ids)
                    },
                    onMarkUnread = {
                        val ids = validSelectedIds.toList()
                        selectedIds = emptySet()
                        onMarkAlertsUnread(ids)
                    },
                    onDelete = {
                        val deletedAlerts = alerts.filter { it.id in validSelectedIds }
                        selectedIds = emptySet()
                        archiveWithUndo(deletedAlerts)
                    },
                )
            } else {
                TopAppBar(
                    title = {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Text(buildAnnotatedString { appendTingBrand() })
                            if (unreadCount > 0) {
                                Badge(
                                    modifier = Modifier.testTag("unread_count_pill"),
                                ) {
                                    Text(
                                        text = unreadCount.toString(),
                                        modifier = Modifier.padding(horizontal = 4.dp),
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
                            modifier = Modifier.testTag("inbox_search_button"),
                        ) {
                            Icon(
                                imageVector = Icons.Default.Search,
                                contentDescription = "Search alerts",
                            )
                        }
                        IconButton(
                            onClick = onOpenSettings,
                            modifier = Modifier.testTag("settings_button"),
                        ) {
                            Icon(
                                imageVector = Icons.Default.Settings,
                                contentDescription = "Settings",
                            )
                        }
                        if (alerts.isNotEmpty() || archivedCount > 0) {
                            Box {
                                IconButton(
                                    onClick = { overflowExpanded = true },
                                    modifier = Modifier.testTag("inbox_overflow_button"),
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.MoreVert,
                                        contentDescription = "More options",
                                    )
                                }
                                DropdownMenu(
                                    expanded = overflowExpanded,
                                    onDismissRequest = { overflowExpanded = false },
                                ) {
                                    if (unreadCount > 0) {
                                        DropdownMenuItem(
                                            text = { Text("Mark all read") },
                                            onClick = {
                                                overflowExpanded = false
                                                onMarkAllRead()
                                            },
                                            modifier = Modifier.testTag("mark_all_read_button"),
                                        )
                                    }
                                    DropdownMenuItem(
                                        text = {
                                            Text(
                                                if (archivedCount > 0) "Archived ($archivedCount)" else "Archived",
                                            )
                                        },
                                        onClick = {
                                            overflowExpanded = false
                                            onOpenArchived()
                                        },
                                        modifier = Modifier.testTag("archived_menu_item"),
                                    )
                                    DropdownMenuItem(
                                        text = { Text("Archive all") },
                                        onClick = {
                                            overflowExpanded = false
                                            showArchiveAllConfirm = true
                                        },
                                        modifier = Modifier.testTag("archive_all_button"),
                                    )
                                }
                            }
                        }
                    },
                )
            }
        },
    ) { innerPadding ->
        Column(
            modifier =
                Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
        ) {
            val schemaMismatches =
                serverHeartbeats.mapNotNull { server ->
                    server.schemaStatus?.let { mismatch -> server.serverId to mismatch }
                }
            if (schemaMismatches.isNotEmpty()) {
                val summary =
                    schemaMismatches.joinToString("; ") { (serverId, mismatch) ->
                        "$serverId: ${mismatch.updateInstruction()}"
                    }
                InboxWarningBanner(
                    message = "Schema mismatch — $summary",
                    actionLabel = "Open settings",
                    onAction = onOpenSettings,
                    testTag = "schema_warning_banner",
                    actionTestTag = "schema_warning_banner_action",
                )
            }
            if (!hasNotificationPermission) {
                InboxWarningBanner(
                    message = "Notifications are disabled. Grant permission to receive alert popups.",
                    actionLabel = "Grant permission",
                    onAction = onRequestNotificationPermission,
                    testTag = "permission_warning_banner",
                )
            }
            if (subscriptionState == TopicSubscriptionState.FAILED) {
                val topicSummary = failedTopics.joinToString(", ").ifEmpty { TingPreferences.DEFAULT_TOPIC }
                InboxWarningBanner(
                    message = "Failed to subscribe to '$topicSummary'. Check network and retry.",
                    actionLabel = "Retry subscription",
                    onAction = onRetryTopicSubscription,
                    testTag = "subscription_warning_banner",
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
                            modifier = Modifier.testTag("inbox_search_clear_button"),
                        ) {
                            Icon(
                                imageVector = Icons.Default.Close,
                                contentDescription = "Clear search",
                            )
                        }
                    },
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 4.dp)
                            .testTag("inbox_search_input"),
                )
            }

            InboxFilterHeader(
                unreadOnly = unreadOnly,
                onToggleUnreadOnly = onToggleUnreadOnly,
                selectedPriorities = selectedPriorities,
                onTogglePriority = onTogglePriority,
                sources = sources,
                selectedSource = selectedSource,
                onSelectSource = onSelectSource,
                mutedSources = mutedSources,
                onUnmuteSource = onUnmuteSource,
                onRequestMuteSource = { muteDialogSource = it },
                headerHeightPx = filterHeaderHeightPx,
                onHeaderHeightChange = { filterHeaderHeightPx = it },
                headerOffsetPx = filterHeaderOffsetPx,
                onHeaderOffsetChange = { filterHeaderOffsetPx = it },
            )

            if (alerts.isEmpty()) {
                val activeSource = selectedSource
                Box(
                    modifier =
                        Modifier
                            .fillMaxSize()
                            .padding(24.dp)
                            .testTag(if (hasActiveFilters) "empty_filtered_inbox" else "empty_inbox"),
                    contentAlignment = Alignment.Center,
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        val emptyTitle =
                            when {
                                !hasActiveFilters -> "No alerts yet"
                                activeSource != null &&
                                    !unreadOnly &&
                                    selectedPriorities.isEmpty() &&
                                    searchQuery.isBlank() ->
                                    "No alerts for $activeSource"
                                else -> "No matching alerts"
                            }
                        Text(
                            text = emptyTitle,
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        if (hasActiveFilters) {
                            TextButton(
                                onClick = {
                                    searchExpanded = false
                                    onClearFilters()
                                },
                                modifier = Modifier.testTag("empty_state_clear_filter_button"),
                            ) {
                                Text("Show all alerts")
                            }
                        } else {
                            Text(
                                text = "Send a test POST to your ting-server /notify endpoint to see alerts here.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                textAlign = TextAlign.Center,
                            )
                            SetupHealthChecklist(
                                hasFirebaseConfig = hasFirebaseConfig,
                                hasNotificationPermission = hasNotificationPermission,
                                subscriptionState = subscriptionState,
                                subscribedTopics = subscribedTopics,
                                failedTopics = failedTopics,
                                hasExactAlarmPermission = hasExactAlarmPermission,
                                serverHeartbeats = serverHeartbeats,
                                heartbeatBaselineStale = heartbeatBaselineStale,
                                onRequestNotificationPermission = onRequestNotificationPermission,
                                onRetryTopicSubscription = onRetryTopicSubscription,
                                onRequestExactAlarmPermission = onRequestExactAlarmPermission,
                                modifier = Modifier.padding(top = 12.dp),
                            )
                        }
                    }
                }
            } else {
                Box(
                    modifier =
                        Modifier
                            .fillMaxSize()
                            .nestedScroll(filterHeaderNestedScrollConnection),
                ) {
                    LazyColumn(
                        state = listState,
                        modifier =
                            Modifier
                                .fillMaxSize()
                                .testTag("alerts_list"),
                        contentPadding = PaddingValues(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        items(alerts, key = { it.id }) { alert ->
                            val isSelected = alert.id in validSelectedIds
                            AlertRow(
                                alert = alert,
                                isMultiSelect = isMultiSelect,
                                isSelected = isSelected,
                                onClick = {
                                    if (isMultiSelect) {
                                        selectedIds =
                                            if (isSelected) {
                                                validSelectedIds - alert.id
                                            } else {
                                                validSelectedIds + alert.id
                                            }
                                    } else {
                                        onOpenAlert(alert.id)
                                    }
                                },
                                onLongClick = {
                                    selectedIds = validSelectedIds + alert.id
                                },
                                onToggleRead = { onToggleRead(alert) },
                                onSnoozeClick = { snoozeDialogAlert = alert },
                                onDismiss = { archiveWithUndo(listOf(alert)) },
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
                            modifier =
                                Modifier
                                    .align(Alignment.TopCenter)
                                    .padding(top = 12.dp)
                                    .testTag("jump_to_newest_pill"),
                        ) {
                            Icon(
                                imageVector = Icons.Default.ArrowUpward,
                                contentDescription = null,
                                modifier =
                                    Modifier
                                        .padding(end = 6.dp)
                                        .size(16.dp),
                            )
                            Text("Jump to newest")
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun InboxDialogs(
    muteDialogSource: String?,
    onDismissMuteDialog: () -> Unit,
    onMuteSource: (source: String, durationMs: Long?) -> Unit,
    snoozeDialogAlert: AlertEntity?,
    onDismissSnoozeDialog: () -> Unit,
    onSnoozeAlert: (AlertEntity, SnoozePreset) -> Unit,
    showArchiveAllConfirm: Boolean,
    hasActiveFilters: Boolean,
    onDismissArchiveAll: () -> Unit,
    onConfirmArchiveAll: () -> Unit,
) {
    muteDialogSource?.let { sourceToMute ->
        MuteDurationDialog(
            source = sourceToMute,
            onDismiss = onDismissMuteDialog,
            onSelectDuration = { durationMs -> onMuteSource(sourceToMute, durationMs) },
        )
    }

    snoozeDialogAlert?.let { alertToSnooze ->
        SnoozeDurationDialog(
            onDismiss = onDismissSnoozeDialog,
            onSelectPreset = { preset -> onSnoozeAlert(alertToSnooze, preset) },
        )
    }

    if (showArchiveAllConfirm) {
        AlertDialog(
            onDismissRequest = onDismissArchiveAll,
            title = { Text(if (hasActiveFilters) "Archive filtered alerts?" else "Archive all alerts?") },
            text = {
                Text(
                    if (hasActiveFilters) {
                        "Only alerts matching the current filter will be moved to Archived."
                    } else {
                        "All saved alerts will be moved to Archived."
                    },
                )
            },
            confirmButton = {
                TextButton(
                    onClick = onConfirmArchiveAll,
                    modifier = Modifier.testTag("confirm_archive_all_button"),
                ) {
                    Text("Archive all")
                }
            },
            dismissButton = {
                TextButton(onClick = onDismissArchiveAll) {
                    Text("Cancel")
                }
            },
        )
    }
}

@Composable
private fun InboxFilterHeader(
    unreadOnly: Boolean,
    onToggleUnreadOnly: () -> Unit,
    selectedPriorities: Set<AlertPriority>,
    onTogglePriority: (AlertPriority) -> Unit,
    sources: List<String>,
    selectedSource: String?,
    onSelectSource: (String?) -> Unit,
    mutedSources: Set<String>,
    onUnmuteSource: (String) -> Unit,
    onRequestMuteSource: (String) -> Unit,
    headerHeightPx: Float,
    onHeaderHeightChange: (Float) -> Unit,
    headerOffsetPx: Float,
    onHeaderOffsetChange: (Float) -> Unit,
) {
    Column(
        modifier =
            Modifier
                .fillMaxWidth()
                .testTag("inbox_filter_header")
                .clipToBounds()
                .layout { measurable, constraints ->
                    val placeable = measurable.measure(constraints)
                    val fullHeight = placeable.height.toFloat()
                    if (headerHeightPx != fullHeight) {
                        onHeaderHeightChange(fullHeight)
                    }
                    val offsetPx = headerOffsetPx.coerceIn(-fullHeight, 0f)
                    if (headerOffsetPx != offsetPx) {
                        onHeaderOffsetChange(offsetPx)
                    }
                    val visibleHeight = (fullHeight + offsetPx).roundToInt().coerceAtLeast(0)
                    layout(placeable.width, visibleHeight) {
                        placeable.placeRelative(0, offsetPx.roundToInt())
                    }
                },
    ) {
        Row(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 2.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            FilterChip(
                selected = unreadOnly,
                onClick = onToggleUnreadOnly,
                label = { Text("Unread") },
                modifier = Modifier.testTag("filter_chip_unread"),
            )
            AlertPriority.entries.forEach { priority ->
                val label = priority.wireValue.replaceFirstChar { it.uppercase() }
                FilterChip(
                    selected = priority in selectedPriorities,
                    onClick = { onTogglePriority(priority) },
                    label = { Text(label) },
                    modifier = Modifier.testTag("filter_chip_priority_${priority.wireValue}"),
                )
            }
        }

        if (sources.isNotEmpty()) {
            Row(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(horizontal = 16.dp, vertical = 2.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                FilterChip(
                    selected = selectedSource == null,
                    onClick = { onSelectSource(null) },
                    label = { Text("All") },
                    modifier = Modifier.testTag("source_chip_all"),
                )
                sources.forEach { source ->
                    val isMuted = source in mutedSources
                    FilterChip(
                        selected = selectedSource == source,
                        onClick = {
                            onSelectSource(if (selectedSource == source) null else source)
                        },
                        label = {
                            MonospaceText(
                                text = source,
                                style = MaterialTheme.typography.labelMedium,
                            )
                        },
                        trailingIcon =
                            if (isMuted) {
                                {
                                    Icon(
                                        imageVector = Icons.Default.NotificationsOff,
                                        contentDescription = "Muted",
                                        modifier = Modifier.size(16.dp),
                                    )
                                }
                            } else {
                                null
                            },
                        modifier = Modifier.testTag("source_chip_$source"),
                    )
                }
            }
            val activeSource = selectedSource
            if (activeSource != null) {
                val isSelectedMuted = activeSource in mutedSources
                Row(
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.Start,
                ) {
                    if (isSelectedMuted) {
                        TextButton(
                            onClick = { onUnmuteSource(activeSource) },
                            modifier = Modifier.testTag("unmute_source_button"),
                        ) {
                            Text("Unmute $activeSource")
                        }
                    } else {
                        TextButton(
                            onClick = { onRequestMuteSource(activeSource) },
                            modifier = Modifier.testTag("mute_source_button"),
                        ) {
                            Text("Mute $activeSource")
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun MultiSelectTopAppBar(
    selectedCount: Int,
    onClose: () -> Unit,
    onSelectAll: () -> Unit,
    onMarkRead: () -> Unit,
    onMarkUnread: () -> Unit,
    onDelete: () -> Unit,
) {
    TopAppBar(
        modifier = Modifier.testTag("multi_select_top_bar"),
        navigationIcon = {
            IconButton(
                onClick = onClose,
                modifier = Modifier.testTag("multi_select_close_button"),
            ) {
                Icon(
                    imageVector = Icons.Default.Close,
                    contentDescription = "Exit selection",
                )
            }
        },
        title = {
            Text(
                text = "$selectedCount selected",
                modifier = Modifier.testTag("multi_select_count"),
            )
        },
        actions = {
            IconButton(
                onClick = onSelectAll,
                modifier = Modifier.testTag("multi_select_select_all_button"),
            ) {
                Icon(
                    imageVector = Icons.Default.SelectAll,
                    contentDescription = "Select all",
                )
            }
            IconButton(
                onClick = onMarkRead,
                modifier = Modifier.testTag("multi_select_mark_read_button"),
            ) {
                Icon(
                    imageVector = Icons.Default.MarkEmailRead,
                    contentDescription = "Mark read",
                )
            }
            IconButton(
                onClick = onMarkUnread,
                modifier = Modifier.testTag("multi_select_mark_unread_button"),
            ) {
                Icon(
                    imageVector = Icons.Default.MarkEmailUnread,
                    contentDescription = "Mark unread",
                )
            }
            IconButton(
                onClick = onDelete,
                modifier = Modifier.testTag("multi_select_delete_button"),
            ) {
                Icon(
                    imageVector = Icons.Default.Delete,
                    contentDescription = "Archive selected",
                )
            }
        },
    )
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
private fun AlertRow(
    alert: AlertEntity,
    isMultiSelect: Boolean,
    isSelected: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    onToggleRead: () -> Unit,
    onSnoozeClick: () -> Unit,
    onDismiss: () -> Unit,
) {
    val currentOnToggleRead by rememberUpdatedState(onToggleRead)
    val currentOnDismiss by rememberUpdatedState(onDismiss)
    val dismissState =
        rememberSwipeToDismissBoxState(
            confirmValueChange = { value ->
                when (value) {
                    SwipeToDismissBoxValue.EndToStart -> {
                        currentOnDismiss()
                        true
                    }
                    SwipeToDismissBoxValue.StartToEnd -> {
                        currentOnToggleRead()
                        false
                    }
                    SwipeToDismissBoxValue.Settled -> false
                }
            },
        )

    SwipeToDismissBox(
        state = dismissState,
        enableDismissFromStartToEnd = !isMultiSelect,
        enableDismissFromEndToStart = !isMultiSelect,
        backgroundContent = {
            val isStartToEnd = dismissState.dismissDirection == SwipeToDismissBoxValue.StartToEnd
            Box(
                modifier =
                    Modifier
                        .fillMaxSize()
                        .background(
                            color =
                                if (isStartToEnd) {
                                    MaterialTheme.colorScheme.primaryContainer
                                } else {
                                    MaterialTheme.colorScheme.errorContainer
                                },
                            shape = MaterialTheme.shapes.medium,
                        ).padding(horizontal = 20.dp),
                contentAlignment = if (isStartToEnd) Alignment.CenterStart else Alignment.CenterEnd,
            ) {
                if (isStartToEnd) {
                    Icon(
                        imageVector =
                            if (alert.isRead) {
                                Icons.Default.MarkEmailUnread
                            } else {
                                Icons.Default.MarkEmailRead
                            },
                        contentDescription = if (alert.isRead) "Mark unread" else "Mark read",
                        tint = MaterialTheme.colorScheme.onPrimaryContainer,
                    )
                } else {
                    Icon(
                        imageVector = Icons.Default.Delete,
                        contentDescription = "Archive alert",
                        tint = MaterialTheme.colorScheme.onErrorContainer,
                    )
                }
            }
        },
        modifier = Modifier.testTag("alert_item_${alert.id}"),
    ) {
        Card(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .combinedClickable(
                        onClick = onClick,
                        onLongClick = onLongClick,
                    ),
            colors =
                when {
                    isSelected ->
                        CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.secondaryContainer,
                        )
                    alert.isRead ->
                        CardDefaults.cardColors(
                            containerColor =
                                MaterialTheme.colorScheme.surfaceVariant
                                    .copy(alpha = 0.35f)
                                    .compositeOver(MaterialTheme.colorScheme.surface),
                        )
                    else -> CardDefaults.cardColors()
                },
            elevation =
                if (alert.isRead && !isSelected) {
                    CardDefaults.cardElevation(defaultElevation = 0.dp)
                } else {
                    CardDefaults.cardElevation()
                },
        ) {
            Column(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .alpha(if (alert.isRead && !isSelected) READ_ALERT_ALPHA else 1f)
                        .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (isMultiSelect) {
                        Icon(
                            imageVector =
                                if (isSelected) {
                                    Icons.Default.CheckCircle
                                } else {
                                    Icons.Default.RadioButtonUnchecked
                                },
                            contentDescription = if (isSelected) "Selected" else "Not selected",
                            tint =
                                if (isSelected) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                },
                            modifier =
                                Modifier
                                    .padding(end = 8.dp)
                                    .size(18.dp),
                        )
                    } else if (!alert.isRead) {
                        Box(
                            modifier =
                                Modifier
                                    .padding(end = 8.dp)
                                    .size(8.dp)
                                    .background(
                                        color = MaterialTheme.colorScheme.primary,
                                        shape = CircleShape,
                                    ).testTag("unread_dot_${alert.id}"),
                        )
                    }
                    Text(
                        text = alert.title,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = if (!alert.isRead) FontWeight.Bold else FontWeight.Normal,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    PriorityBadge(priority = alert.alertPriority)
                }

                if (alert.body.isNotBlank()) {
                    Text(
                        text = alert.body,
                        style = MaterialTheme.typography.bodyMedium,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    MonospaceText(
                        text = alert.source.ifBlank { "unknown" },
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.testTag("alert_source_${alert.id}"),
                    )
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        if (alert.isResolved) {
                            AlertStatusBadge(
                                text = "Resolved",
                                containerColor = MaterialTheme.colorScheme.surfaceVariant,
                                contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                testTag = "alert_resolved_badge_${alert.id}",
                            )
                        }
                        if (alert.updateCount > 0) {
                            AlertStatusBadge(
                                text = "Updated ${alert.updateCount}x",
                                containerColor = MaterialTheme.colorScheme.tertiaryContainer,
                                contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
                                testTag = "alert_updated_badge_${alert.id}",
                            )
                        }
                        if (alert.snoozedUntilEpochMs != null) {
                            AlertStatusBadge(
                                text = formatSnoozedUntil(alert.snoozedUntilEpochMs),
                                containerColor = MaterialTheme.colorScheme.secondaryContainer,
                                contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                                testTag = "alert_snoozed_badge_${alert.id}",
                            )
                        }
                        if (alert.url.isNotBlank()) {
                            Icon(
                                imageVector = Icons.Default.Link,
                                contentDescription = "Has link",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier =
                                    Modifier
                                        .size(14.dp)
                                        .testTag("alert_link_icon_${alert.id}"),
                            )
                        }
                        MonospaceText(
                            text = formatRelativeTimestamp(alert.receivedAtEpochMs),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.testTag("alert_timestamp_${alert.id}"),
                        )
                        if (!isMultiSelect) {
                            IconButton(
                                onClick = onSnoozeClick,
                                modifier =
                                    Modifier
                                        .size(24.dp)
                                        .testTag("snooze_alert_button_${alert.id}"),
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Snooze,
                                    contentDescription = "Snooze alert",
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(16.dp),
                                )
                            }
                        }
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
        contentColor = colors.onContainer,
    ) {
        Text(
            text = priority.wireValue.uppercase(),
            modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp),
        )
    }
}

@Composable
internal fun AlertStatusBadge(
    text: String,
    containerColor: androidx.compose.ui.graphics.Color,
    contentColor: androidx.compose.ui.graphics.Color,
    testTag: String,
    horizontalPadding: androidx.compose.ui.unit.Dp = 4.dp,
    verticalPadding: androidx.compose.ui.unit.Dp = 0.dp,
) {
    Badge(
        containerColor = containerColor,
        contentColor = contentColor,
        modifier = Modifier.testTag(testTag),
    ) {
        Text(
            text = text,
            modifier = Modifier.padding(horizontal = horizontalPadding, vertical = verticalPadding),
        )
    }
}

@Composable
private fun InboxWarningBanner(
    message: String,
    actionLabel: String,
    onAction: () -> Unit,
    testTag: String,
    actionTestTag: String? = null,
) {
    Card(
        colors =
            CardDefaults.cardColors(
                containerColor = MaterialTheme.colorScheme.errorContainer,
            ),
        modifier =
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 6.dp)
                .testTag(testTag),
    ) {
        Row(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = message,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onErrorContainer,
                modifier = Modifier.weight(1f),
            )
            TextButton(
                onClick = onAction,
                modifier = actionTestTag?.let { Modifier.testTag(it) } ?: Modifier,
            ) {
                Text(actionLabel)
            }
        }
    }
}
