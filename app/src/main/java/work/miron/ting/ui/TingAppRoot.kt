package work.miron.ting.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import work.miron.ting.config.FirebaseConfig
import work.miron.ting.config.FirebaseConfigRepository
import work.miron.ting.config.FirebaseInitializer
import work.miron.ting.config.QuietHoursConfig
import work.miron.ting.config.QuietHoursRepository
import work.miron.ting.config.TopicSubscriptionState
import work.miron.ting.data.AlertDao
import work.miron.ting.data.AlertEntity
import work.miron.ting.data.MutedSourceDao
import work.miron.ting.data.MutedSourceEntity
import work.miron.ting.fcm.NoOpNotificationPresenter
import work.miron.ting.fcm.NotificationPresenter

@Composable
fun TingAppRoot(
    alertDao: AlertDao,
    configRepository: FirebaseConfigRepository,
    firebaseInitializer: FirebaseInitializer,
    notificationPresenter: NotificationPresenter = NoOpNotificationPresenter,
    deepLinkAlertId: Long? = null,
    onDeepLinkConsumed: () -> Unit = {},
    hasNotificationPermission: Boolean = true,
    onRequestNotificationPermission: () -> Unit = {},
    mutedSourceDao: MutedSourceDao? = null,
    quietHoursRepository: QuietHoursRepository? = null
) {
    val navController = rememberNavController()
    val scope = rememberCoroutineScope()
    var currentConfig by remember { mutableStateOf(configRepository.load()) }
    var selectedSource by remember { mutableStateOf<String?>(null) }

    val alertsFlow = remember(selectedSource) {
        val source = selectedSource
        if (source == null) {
            alertDao.observeAllNewestFirst()
        } else {
            alertDao.observeBySourceNewestFirst(source)
        }
    }
    val alerts by alertsFlow.collectAsStateWithLifecycle(initialValue = emptyList())
    val sources by alertDao.observeDistinctSources().collectAsStateWithLifecycle(initialValue = emptyList())
    val unreadCount by alertDao.observeUnreadCount().collectAsStateWithLifecycle(initialValue = 0)
    val subscriptionState by firebaseInitializer.subscriptionState.collectAsStateWithLifecycle()
    val allMutedSources by remember(mutedSourceDao) {
        mutedSourceDao?.observeAll() ?: flowOf(emptyList())
    }.collectAsStateWithLifecycle(initialValue = emptyList())
    val activeMutedSources = remember(allMutedSources) {
        val now = System.currentTimeMillis()
        allMutedSources.filter { it.isActiveAt(now) }
    }
    val mutedSourceNames = remember(activeMutedSources) {
        activeMutedSources.map { it.source }.toSet()
    }
    val quietHoursConfig by (quietHoursRepository?.config ?: remember {
        kotlinx.coroutines.flow.MutableStateFlow(QuietHoursConfig())
    }).collectAsStateWithLifecycle()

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
    val clearInbox: () -> Unit = {
        scope.launch {
            alertDao.deleteAll()
            notificationPresenter.cancelAll()
            selectedSource = null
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

    NavHost(
        navController = navController,
        startDestination = startDestination
    ) {
        composable(ROUTE_ONBOARDING) {
            OnboardingScreen(
                onConfigSaved = { config ->
                    configRepository.save(config)
                    firebaseInitializer.reinitialize(config)
                    currentConfig = config
                    onRequestNotificationPermission()
                    navController.navigate(ROUTE_INBOX) {
                        popUpTo(ROUTE_ONBOARDING) { inclusive = true }
                    }
                }
            )
        }

        composable(ROUTE_INBOX) {
            InboxScreen(
                alerts = alerts,
                sources = sources,
                selectedSource = selectedSource,
                unreadCount = unreadCount,
                onSelectSource = { selectedSource = it },
                onOpenAlert = { id -> navController.navigate("detail/$id") },
                onMarkAllRead = {
                    scope.launch {
                        alertDao.markAllRead()
                        notificationPresenter.cancelAll()
                    }
                },
                onDeleteAlert = { id ->
                    scope.launch {
                        alertDao.deleteById(id)
                        notificationPresenter.cancel(id)
                    }
                },
                onRestoreAlert = { alert ->
                    scope.launch {
                        alertDao.insert(alert)
                    }
                },
                onClearAll = clearInbox,
                onOpenSettings = { navController.navigate(ROUTE_SETTINGS) },
                hasNotificationPermission = hasNotificationPermission,
                onRequestNotificationPermission = onRequestNotificationPermission,
                subscriptionState = subscriptionState,
                onRetryTopicSubscription = { firebaseInitializer.retryTopicSubscription() },
                mutedSources = mutedSourceNames,
                onMuteSource = muteSource,
                onUnmuteSource = unmuteSource
            )
        }

        composable(
            route = ROUTE_DETAIL,
            arguments = listOf(navArgument("alertId") { type = NavType.LongType })
        ) { backStackEntry ->
            val alertId = backStackEntry.arguments?.getLong("alertId") ?: -1L
            var alert by remember(alertId) { mutableStateOf<AlertEntity?>(null) }
            var isDeleting by remember(alertId) { mutableStateOf(false) }
            LaunchedEffect(alertId) {
                val loaded = alertDao.getById(alertId)
                alert = loaded
                if (loaded != null) {
                    if (!loaded.isRead) {
                        alertDao.markRead(alertId)
                    }
                    notificationPresenter.cancel(alertId)
                } else if (!isDeleting) {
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
                onDelete = { id ->
                    if (!isDeleting) {
                        isDeleting = true
                        scope.launch {
                            alertDao.deleteById(id)
                            notificationPresenter.cancel(id)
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
                }
            )
        }

        composable(ROUTE_SETTINGS) {
            SettingsScreen(
                currentConfig = currentConfig,
                subscriptionState = subscriptionState,
                onRetryTopicSubscription = { firebaseInitializer.retryTopicSubscription() },
                onSwapConfig = { newConfig: FirebaseConfig ->
                    configRepository.save(newConfig)
                    firebaseInitializer.reinitialize(newConfig)
                    currentConfig = newConfig
                },
                onClearInbox = clearInbox,
                onBack = { navController.popBackStack() },
                mutedSources = activeMutedSources,
                onUnmuteSource = unmuteSource,
                quietHoursConfig = quietHoursConfig,
                onUpdateQuietHours = { updated ->
                    quietHoursRepository?.save(updated)
                }
            )
        }
    }
}

private const val ROUTE_ONBOARDING = "onboarding"
private const val ROUTE_INBOX = "inbox"
private const val ROUTE_DETAIL = "detail/{alertId}"
private const val ROUTE_SETTINGS = "settings"
