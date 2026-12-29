package work.miron.ting.ui

import android.app.NotificationManager
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import work.miron.ting.config.FirebaseConfig
import work.miron.ting.config.QuietHoursConfig
import work.miron.ting.config.RetentionPreferences
import work.miron.ting.config.SettingsBackup
import work.miron.ting.data.AlertPriority
import work.miron.ting.data.MutedSourceEntity
import work.miron.ting.fcm.ServerHeartbeatStatus

@Composable
fun TingAppRoot(
    deps: TingAppDependencies,
    deepLinkAlertId: Long? = null,
    onDeepLinkConsumed: () -> Unit = {},
    openSettingsRequest: Boolean = false,
    onOpenSettingsConsumed: () -> Unit = {},
    hasNotificationPermission: Boolean = true,
    onRequestNotificationPermission: () -> Unit = {},
    hasExactAlarmPermission: Boolean = true,
    onRequestExactAlarmPermission: () -> Unit = {},
    serverHeartbeats: List<ServerHeartbeatStatus> = emptyList(),
    heartbeatBaselineStale: Boolean = false,
    onForgetHeartbeatServer: ((String) -> Unit)? = null,
    onOnboardingComplete: () -> Unit = {},
) {
    val alertDao = deps.alertDao
    val configRepository = deps.configRepository
    val firebaseInitializer = deps.firebaseInitializer
    val notificationPresenter = deps.notificationPresenter
    val preferencesRepository = deps.preferencesRepository
    val topicsManager = deps.topicsManager
    val retentionPreferencesRepository = deps.retentionPreferencesRepository
    val mutedSourceDao = deps.mutedSourceDao
    val quietHoursRepository = deps.quietHoursRepository
    val alertTransitions = deps.alertTransitions
    val autoPruner = deps.autoPruner
    val navController = rememberNavController()
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    var hasNotificationPolicyAccess by remember {
        mutableStateOf(
            context.getSystemService(NotificationManager::class.java).isNotificationPolicyAccessGranted(),
        )
    }
    DisposableEffect(lifecycleOwner) {
        val observer =
            LifecycleEventObserver { _, event ->
                if (event == Lifecycle.Event.ON_RESUME) {
                    hasNotificationPolicyAccess =
                        context.getSystemService(NotificationManager::class.java).isNotificationPolicyAccessGranted()
                }
            }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    var currentConfig by remember { mutableStateOf(configRepository.load()) }
    var retentionPrefs by remember(retentionPreferencesRepository) {
        mutableStateOf(retentionPreferencesRepository?.load() ?: RetentionPreferences())
    }
    var retentionStatusMessage by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(autoPruner) {
        autoPruner?.prune()
    }
    var searchQuery by rememberSaveable { mutableStateOf("") }
    var unreadOnly by rememberSaveable { mutableStateOf(false) }
    var selectedPriorityWires by rememberSaveable { mutableStateOf("") }
    val selectedPriorities =
        remember(selectedPriorityWires) {
            selectedPriorityWires
                .split(',')
                .filter { it.isNotEmpty() }
                .map(AlertPriority::fromWire)
                .toSet()
        }
    val priorityWireList = remember(selectedPriorities) { selectedPriorities.map { it.wireValue } }
    var selectedSource by rememberSaveable { mutableStateOf<String?>(null) }
    val preferences by preferencesRepository.preferences.collectAsStateWithLifecycle()

    val alertsFlow =
        remember(searchQuery, unreadOnly, priorityWireList, selectedSource) {
            alertDao.observeFilteredNewestFirst(
                query = searchQuery.trim(),
                unreadOnly = unreadOnly,
                priorities = priorityWireList,
                source = selectedSource,
                filterByPriority = priorityWireList.isNotEmpty(),
            )
        }
    val alerts by alertsFlow.collectAsStateWithLifecycle(initialValue = emptyList())
    val sources by alertDao.observeDistinctSources().collectAsStateWithLifecycle(initialValue = emptyList())
    val unreadCount by alertDao.observeUnreadCount().collectAsStateWithLifecycle(initialValue = 0)
    val archivedCount by alertDao.observeArchivedCount().collectAsStateWithLifecycle(initialValue = 0)
    val topicsState by topicsManager.state.collectAsStateWithLifecycle()
    val allMutedSources by remember(mutedSourceDao) {
        mutedSourceDao?.observeAll() ?: flowOf(emptyList())
    }.collectAsStateWithLifecycle(initialValue = emptyList())
    var muteExpiryTick by remember { mutableIntStateOf(0) }
    LaunchedEffect(allMutedSources, muteExpiryTick) {
        val now = System.currentTimeMillis()
        val nextExpiry =
            allMutedSources
                .mapNotNull { it.mutedUntilEpochMs }
                .filter { it > now }
                .minOrNull()
        if (nextExpiry != null) {
            delay((nextExpiry - now).coerceAtLeast(1L))
            muteExpiryTick++
        }
    }
    val activeMutedSources =
        remember(allMutedSources, muteExpiryTick) {
            val now = System.currentTimeMillis()
            allMutedSources.filter { it.isActiveAt(now) }
        }
    val mutedSourceNames =
        remember(activeMutedSources) {
            activeMutedSources.map { it.source }.toSet()
        }
    val quietHoursConfig by (
        quietHoursRepository?.config ?: remember {
            kotlinx.coroutines.flow.MutableStateFlow(QuietHoursConfig())
        }
    ).collectAsStateWithLifecycle()

    val muteSource: (String, Long?) -> Unit = { source, durationMs ->
        if (mutedSourceDao != null && source.isNotBlank()) {
            scope.launch {
                val until = durationMs?.let { System.currentTimeMillis() + it }
                mutedSourceDao.upsert(MutedSourceEntity(source = source, mutedUntilEpochMs = until))
            }
        }
    }
    val unmuteSource: (String) -> Unit = { source ->
        if (mutedSourceDao != null && source.isNotBlank()) {
            scope.launch {
                mutedSourceDao.deleteBySource(source)
            }
        }
    }

    val startDestination = if (currentConfig == null) ROUTE_ONBOARDING else ROUTE_INBOX
    val resetFilters: () -> Unit = {
        searchQuery = ""
        unreadOnly = false
        selectedPriorityWires = ""
        selectedSource = null
    }
    val togglePriority: (AlertPriority) -> Unit = { priority ->
        val updated =
            if (priority in selectedPriorities) {
                selectedPriorities - priority
            } else {
                selectedPriorities + priority
            }
        selectedPriorityWires = updated.joinToString(",") { it.wireValue }
    }
    val clearInbox: () -> Unit = {
        scope.launch {
            alertTransitions.archiveAll()
            resetFilters()
        }
    }
    val hasActiveFilters =
        searchQuery.isNotBlank() || unreadOnly || selectedPriorities.isNotEmpty() || selectedSource != null
    val archiveFilteredAlerts: () -> Unit = {
        scope.launch {
            if (hasActiveFilters) {
                alertTransitions.archive(alerts.map { it.id })
            } else {
                alertTransitions.archiveAll()
            }
            resetFilters()
        }
    }

    LaunchedEffect(deepLinkAlertId, currentConfig) {
        val targetId = deepLinkAlertId
        if (targetId != null && currentConfig != null) {
            val existing = alertDao.getById(targetId)
            withContext(Dispatchers.Main) {
                if (existing != null) {
                    navController.navigate("detail/$targetId") {
                        popUpTo(ROUTE_INBOX) { inclusive = false }
                        launchSingleTop = true
                    }
                } else {
                    navController.popBackStack(ROUTE_INBOX, inclusive = false)
                }
            }
            onDeepLinkConsumed()
        }
    }

    LaunchedEffect(openSettingsRequest, currentConfig) {
        if (openSettingsRequest && currentConfig != null) {
            navController.navigate(ROUTE_SETTINGS) { launchSingleTop = true }
            onOpenSettingsConsumed()
        }
    }

    val completeOnboarding: () -> Unit = {
        onOnboardingComplete()
        onRequestNotificationPermission()
        navController.navigate(ROUTE_INBOX) {
            popUpTo(ROUTE_ONBOARDING) { inclusive = true }
        }
    }
    val restoreSettingsBackup: suspend (SettingsBackup) -> Unit = { backup ->
        val restoredConfig = backup.firebaseConfig
        if (restoredConfig != null) {
            configRepository.save(restoredConfig)
            firebaseInitializer.reinitialize(restoredConfig)
            currentConfig = restoredConfig
        }
        topicsManager.replaceAll(backup.preferences.subscribedTopics)
        preferencesRepository.setRedactLockScreen(backup.preferences.redactLockScreen)
        preferencesRepository.setInsistentUrgent(backup.preferences.insistentUrgent)
        preferencesRepository.setUrgentBypassesDnd(backup.preferences.urgentBypassesDnd)
        retentionPreferencesRepository?.save(backup.retention)
        retentionPrefs = backup.retention
        quietHoursRepository?.save(backup.quietHours)
        mutedSourceDao?.replaceAll(backup.mutedSources)
    }

    NavHost(
        navController = navController,
        startDestination = startDestination,
    ) {
        composable(ROUTE_ONBOARDING) {
            OnboardingScreen(
                onConfigSaved = { config ->
                    configRepository.save(config)
                    firebaseInitializer.reinitialize(config)
                    currentConfig = config
                    completeOnboarding()
                },
                onRestoreBackup = { backup ->
                    restoreSettingsBackup(backup)
                    if (backup.firebaseConfig != null) {
                        completeOnboarding()
                    }
                },
            )
        }

        composable(ROUTE_INBOX) {
            InboxScreen(
                alerts = alerts,
                sources = sources,
                selectedSource = selectedSource,
                onSelectSource = { selectedSource = it },
                searchQuery = searchQuery,
                onSearchQueryChange = { searchQuery = it },
                unreadOnly = unreadOnly,
                onToggleUnreadOnly = { unreadOnly = !unreadOnly },
                selectedPriorities = selectedPriorities,
                onTogglePriority = togglePriority,
                onClearFilters = resetFilters,
                onOpenAlert = { id -> navController.navigate("detail/$id") },
                onToggleRead = { alert ->
                    scope.launch {
                        if (alert.isRead) {
                            alertTransitions.markUnread(alert.id)
                        } else {
                            alertTransitions.markRead(alert.id)
                        }
                    }
                },
                unreadCount = unreadCount,
                onMarkAllRead = {
                    scope.launch {
                        alertTransitions.markAllRead()
                    }
                },
                onMarkAlertsRead = { ids ->
                    scope.launch {
                        alertTransitions.markRead(ids)
                    }
                },
                onMarkAlertsUnread = { ids ->
                    scope.launch {
                        alertTransitions.markUnread(ids)
                    }
                },
                onDeleteAlert = { id ->
                    scope.launch {
                        alertTransitions.archive(listOf(id))
                    }
                },
                onDeleteAlerts = { ids ->
                    scope.launch {
                        alertTransitions.archive(ids)
                    }
                },
                onRestoreAlert = { alert ->
                    scope.launch {
                        alertTransitions.restoreAlerts(listOf(alert))
                    }
                },
                onRestoreAlerts = { restored ->
                    scope.launch {
                        alertTransitions.restoreAlerts(restored)
                    }
                },
                onArchiveAll = archiveFilteredAlerts,
                onOpenSettings = { navController.navigate(ROUTE_SETTINGS) },
                archivedCount = archivedCount,
                onOpenArchived = { navController.navigate(ROUTE_ARCHIVED) },
                hasNotificationPermission = hasNotificationPermission,
                onRequestNotificationPermission = onRequestNotificationPermission,
                hasExactAlarmPermission = hasExactAlarmPermission,
                onRequestExactAlarmPermission = onRequestExactAlarmPermission,
                serverHeartbeats = serverHeartbeats,
                heartbeatBaselineStale = heartbeatBaselineStale,
                hasFirebaseConfig = currentConfig != null,
                subscribedTopics = topicsState.subscribedTopics,
                failedTopics = topicsState.failedTopics,
                subscriptionState = topicsState.overallState,
                onRetryTopicSubscription = { firebaseInitializer.retryTopicSubscription() },
                mutedSources = mutedSourceNames,
                onMuteSource = muteSource,
                onUnmuteSource = unmuteSource,
                onSnoozeAlert = { alert, preset ->
                    scope.launch {
                        alertTransitions.snooze(alert.id, preset)
                    }
                },
            )
        }

        composable(
            route = ROUTE_DETAIL,
            arguments = listOf(navArgument("alertId") { type = NavType.LongType }),
        ) { backStackEntry ->
            val alertId = backStackEntry.arguments?.getLong("alertId") ?: -1L
            val alert by remember(alertId) {
                alertDao.observeById(alertId)
            }.collectAsStateWithLifecycle(initialValue = null)
            var isDeleting by remember(alertId) { mutableStateOf(false) }
            var hasMarkedRead by rememberSaveable(alertId) { mutableStateOf(false) }
            LaunchedEffect(alertId, alert) {
                val loaded = alert
                if (loaded != null) {
                    if (!hasMarkedRead) {
                        hasMarkedRead = true
                        if (!loaded.isRead) {
                            alertTransitions.markRead(alertId)
                        }
                    }
                } else if (!isDeleting && alertDao.getById(alertId) == null) {
                    withContext(Dispatchers.Main) {
                        if (navController.currentBackStackEntry?.destination?.route == ROUTE_DETAIL) {
                            navController.popBackStack(ROUTE_INBOX, inclusive = false)
                        }
                    }
                }
            }
            DetailScreen(
                alert = alert,
                onBack = { navController.popBackStack() },
                onMarkUnread = { id ->
                    scope.launch {
                        alertTransitions.markUnread(id)
                    }
                },
                onDelete = { id ->
                    if (!isDeleting) {
                        isDeleting = true
                        scope.launch {
                            alertTransitions.archive(listOf(id))
                            withContext(Dispatchers.Main) {
                                if (navController.currentBackStackEntry?.destination?.route == ROUTE_DETAIL) {
                                    navController.popBackStack()
                                }
                            }
                        }
                    }
                },
                isSourceMuted = alert?.source?.let { it in mutedSourceNames } == true,
                onMuteSource = { durationMs ->
                    alert?.source?.let { muteSource(it, durationMs) }
                },
                onUnmuteSource = {
                    alert?.source?.let { unmuteSource(it) }
                },
                onSnooze = { preset ->
                    val targetId = alert?.id ?: return@DetailScreen
                    scope.launch {
                        alertTransitions.snooze(targetId, preset)
                    }
                },
                onCancelSnooze = {
                    val targetId = alert?.id ?: return@DetailScreen
                    scope.launch {
                        alertTransitions.cancelSnooze(targetId)
                    }
                },
            )
        }

        composable(ROUTE_ARCHIVED) {
            val archivedAlerts by alertDao
                .observeArchivedNewestFirst()
                .collectAsStateWithLifecycle(initialValue = emptyList())
            ArchivedScreen(
                archivedAlerts = archivedAlerts,
                onBack = { navController.popBackStack() },
                onRestore = { ids -> scope.launch { alertTransitions.restoreArchived(ids) } },
                onDeletePermanently = { ids -> scope.launch { alertTransitions.deleteArchived(ids) } },
                onDeleteAllPermanently = { scope.launch { alertTransitions.deleteAllArchived() } },
            )
        }

        composable(ROUTE_SETTINGS) {
            SettingsScreen(
                currentConfig = currentConfig,
                subscribedTopics = topicsState.subscribedTopics,
                onAddTopic = { newTopic -> topicsManager.add(newTopic) },
                onRemoveTopic = { topic -> topicsManager.remove(topic) },
                onSwapConfig = { newConfig: FirebaseConfig ->
                    configRepository.save(newConfig)
                    firebaseInitializer.reinitialize(newConfig)
                    currentConfig = newConfig
                },
                onClearInbox = clearInbox,
                privacy =
                    SettingsPrivacyState(
                        redactLockScreen = preferences.redactLockScreen,
                        onToggleRedactLockScreen = { redact ->
                            preferencesRepository.setRedactLockScreen(redact)
                        },
                        insistentUrgent = preferences.insistentUrgent,
                        onToggleInsistentUrgent = { enabled ->
                            preferencesRepository.setInsistentUrgent(enabled)
                        },
                        urgentBypassesDnd = preferences.urgentBypassesDnd,
                        onToggleUrgentBypassesDnd = { enabled ->
                            preferencesRepository.setUrgentBypassesDnd(enabled)
                        },
                        hasNotificationPolicyAccess = hasNotificationPolicyAccess,
                    ),
                health =
                    SettingsHealthState(
                        hasNotificationPermission = hasNotificationPermission,
                        onRequestNotificationPermission = onRequestNotificationPermission,
                        hasExactAlarmPermission = hasExactAlarmPermission,
                        onRequestExactAlarmPermission = onRequestExactAlarmPermission,
                        serverHeartbeats = serverHeartbeats,
                        heartbeatBaselineStale = heartbeatBaselineStale,
                        onForgetHeartbeatServer = onForgetHeartbeatServer,
                        topicsState = topicsState,
                        onRetryTopicSubscription = { firebaseInitializer.retryTopicSubscription() },
                        onSendTestNotification = { notificationPresenter.presentTestNotification() },
                    ),
                retention =
                    SettingsRetentionState(
                        preferences = retentionPrefs,
                        onSave = { updated ->
                            retentionPreferencesRepository?.save(updated)
                            retentionPrefs = updated
                            scope.launch {
                                val pruned = autoPruner?.prune() ?: 0
                                retentionStatusMessage =
                                    when {
                                        updated.enabled -> "Retention saved. Updated ${pluralizeAlerts(pruned)}."
                                        pruned > 0 ->
                                            "Auto-prune disabled. Deleted ${pluralizeAlerts(pruned)} from Archived."
                                        else -> "Auto-prune disabled."
                                    }
                            }
                        },
                        statusMessage = retentionStatusMessage,
                    ),
                quietHours =
                    SettingsQuietHoursState(
                        config = quietHoursConfig,
                        onUpdate = { updated -> quietHoursRepository?.save(updated) },
                        mutedSources = activeMutedSources,
                        onUnmuteSource = unmuteSource,
                    ),
                backup =
                    SettingsBackupState(
                        onLoadAllAlerts = { alertDao.getAllIncludingArchivedNewestFirst() },
                        onRestoreBackup = restoreSettingsBackup,
                    ),
                onBack = { navController.popBackStack() },
            )
        }
    }
}

private const val ROUTE_ONBOARDING = "onboarding"
private const val ROUTE_INBOX = "inbox"
private const val ROUTE_DETAIL = "detail/{alertId}"
private const val ROUTE_ARCHIVED = "archived"
private const val ROUTE_SETTINGS = "settings"
