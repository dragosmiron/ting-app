package work.miron.ting.ui

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.rules.ExternalResource
import org.junit.rules.RuleChain
import work.miron.ting.config.DefaultTopicsManager
import work.miron.ting.config.FirebaseConfig
import work.miron.ting.config.FirebaseConfigRepository
import work.miron.ting.config.FirebaseInitializer
import work.miron.ting.config.InMemoryTingPreferencesRepository
import work.miron.ting.config.QuietHoursConfig
import work.miron.ting.config.QuietHoursRepository
import work.miron.ting.config.RetentionPreferencesRepository
import work.miron.ting.config.TingPreferences
import work.miron.ting.config.TingPreferencesRepository
import work.miron.ting.config.TopicSubscriptionClient
import work.miron.ting.config.TopicSubscriptionState
import work.miron.ting.config.TopicsManager
import work.miron.ting.config.TopicsState
import work.miron.ting.data.AlertDao
import work.miron.ting.data.AlertEntity
import work.miron.ting.data.AutoPruner
import work.miron.ting.data.MutedSourceDao
import work.miron.ting.data.TingDatabase
import work.miron.ting.fcm.AlertTransitionsCoordinator
import work.miron.ting.fcm.NoOpNotificationPresenter
import work.miron.ting.fcm.NoOpSnoozeScheduler
import work.miron.ting.fcm.NotificationPolicy
import work.miron.ting.fcm.NotificationPresenter
import work.miron.ting.fcm.ServerHeartbeatStatus
import work.miron.ting.fcm.SnoozeScheduler
import work.miron.ting.ui.theme.TingTheme

abstract class TingAppUiTestBase {
    protected val composeRule = createComposeRule()

    @get:Rule
    val ruleChain: RuleChain =
        RuleChain
            .outerRule(
                object : ExternalResource() {
                    override fun after() {
                        if (::db.isInitialized) {
                            db.close()
                        }
                    }
                },
            ).around(composeRule)

    protected lateinit var db: TingDatabase
    protected lateinit var configRepo: InMemoryConfigRepo
    protected lateinit var initializer: FakeFirebaseInitializer
    protected lateinit var presenter: FakeNotificationPresenter

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        db =
            Room
                .inMemoryDatabaseBuilder(context, TingDatabase::class.java)
                .allowMainThreadQueries()
                .build()
        configRepo =
            InMemoryConfigRepo(
                FirebaseConfig("proj-1", "1:1:android:1", "key-1", "1"),
            )
        initializer = FakeFirebaseInitializer()
        presenter = FakeNotificationPresenter()

        runBlocking {
            db.alertDao().insert(
                AlertEntity(
                    title = "Gatus Down",
                    body = "Service unreachable",
                    priority = "high",
                    source = "gatus",
                    url = "https://gatus.miron.work",
                    receivedAtEpochMs = 2_000L,
                ),
            )
            db.alertDao().insert(
                AlertEntity(
                    title = "Cron Complete",
                    body = "Nightly sync ok",
                    priority = "low",
                    source = "cron",
                    url = "",
                    receivedAtEpochMs = 1_000L,
                ),
            )
        }
    }

    @After
    fun tearDown() {
        composeRule.waitForIdle()
    }

    @OptIn(ExperimentalTestApi::class)
    protected fun verifyInboxDetailSettingsFlow(darkTheme: Boolean) {
        composeRule.setContent {
            TingTheme(darkTheme = darkTheme, dynamicColor = false) {
                TingAppRoot(
                    preferencesRepository = InMemoryTingPreferencesRepository(),
                    alertDao = db.alertDao(),
                    configRepository = configRepo,
                    firebaseInitializer = initializer,
                )
            }
        }

        composeRule.waitUntilExactlyOneExists(hasText("Gatus Down"), timeoutMillis = 5_000)
        composeRule.onNodeWithText("Gatus Down").assertIsDisplayed()
        composeRule.onNodeWithText("Cron Complete").assertIsDisplayed()

        // Filter to gatus
        composeRule.onNodeWithTag("source_chip_gatus").performClick()
        composeRule.waitUntilDoesNotExist(hasText("Cron Complete"), timeoutMillis = 5_000)
        composeRule.onNodeWithText("Gatus Down").assertIsDisplayed()

        // Reset filter to All
        composeRule.onNodeWithTag("source_chip_all").performClick()
        composeRule.waitUntilExactlyOneExists(hasText("Cron Complete"), timeoutMillis = 5_000)
        composeRule.onNodeWithText("Cron Complete").assertIsDisplayed()

        // Open detail for Gatus Down
        composeRule.onNodeWithText("Gatus Down").performClick()
        composeRule.waitUntilExactlyOneExists(hasTestTag("detail_body"), timeoutMillis = 5_000)
        composeRule.onNodeWithTag("detail_body").assertIsDisplayed()
        composeRule.onNodeWithTag("detail_open_url_button").assertIsDisplayed()
        composeRule.onNodeWithTag("detail_back_button").performClick()

        // Open Settings and verify project ID and topic
        composeRule.waitUntilExactlyOneExists(hasTestTag("settings_button"), timeoutMillis = 5_000)
        composeRule.onNodeWithTag("settings_button").performClick()
        composeRule.waitUntilExactlyOneExists(hasTestTag("settings_project_id"), timeoutMillis = 5_000)
        composeRule.onNodeWithTag("settings_project_id").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("settings_topic_item_alerts").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("settings_back_button").performClick()

        // Archive all via overflow menu with confirmation
        composeRule.waitUntilExactlyOneExists(hasTestTag("inbox_overflow_button"), timeoutMillis = 5_000)
        composeRule.onNodeWithTag("inbox_overflow_button").performClick()
        composeRule.onNodeWithTag("archive_all_button").performClick()
        composeRule.onNodeWithTag("confirm_archive_all_button").performClick()
        composeRule.waitUntilExactlyOneExists(hasTestTag("empty_inbox"), timeoutMillis = 5_000)
        composeRule.onNodeWithTag("empty_inbox").assertIsDisplayed()
        assertEquals(0, initializer.reinitCalls)
    }

    protected fun SemanticsNodeInteraction.firstTextStyle(): TextStyle {
        val results = mutableListOf<TextLayoutResult>()
        val action = fetchSemanticsNode().config[SemanticsActions.GetTextLayoutResult].action
        requireNotNull(action) { "Node does not expose GetTextLayoutResult" }
        action.invoke(results)
        return results.first().layoutInput.style
    }

    protected fun SemanticsNodeInteraction.assertMonospaceFont() {
        assertEquals(FontFamily.Monospace, firstTextStyle().fontFamily)
    }

    protected fun SemanticsNodeInteraction.assertFontWeight(expected: FontWeight) {
        assertEquals(expected, firstTextStyle().fontWeight)
    }
}

class InMemoryRetentionRepo(
    private var prefs: work.miron.ting.config.RetentionPreferences =
        work.miron.ting.config
            .RetentionPreferences(),
) : work.miron.ting.config.RetentionPreferencesRepository {
    override fun load() = prefs

    override fun save(preferences: work.miron.ting.config.RetentionPreferences) {
        prefs = preferences
    }
}

class InMemoryQuietHoursRepository(
    initial: QuietHoursConfig = QuietHoursConfig(),
) : QuietHoursRepository {
    private val state = MutableStateFlow(initial)
    override val config: StateFlow<QuietHoursConfig> = state

    override fun load(): QuietHoursConfig = state.value

    override fun save(config: QuietHoursConfig) {
        state.value = config
    }
}

class FakeSnoozeScheduler : SnoozeScheduler {
    val scheduled = mutableListOf<Pair<Long, Long>>()
    val cancelled = mutableListOf<Long>()

    override fun schedule(
        alertId: Long,
        triggerAtEpochMs: Long,
    ) {
        scheduled.add(alertId to triggerAtEpochMs)
    }

    override fun cancel(alertId: Long) {
        cancelled.add(alertId)
    }
}

class InMemoryConfigRepo(
    private var config: FirebaseConfig?,
) : FirebaseConfigRepository {
    override fun load(): FirebaseConfig? = config

    override fun save(config: FirebaseConfig) {
        this.config = config
    }

    override fun clear() {
        config = null
    }
}

class FakeFirebaseInitializer : FirebaseInitializer {
    var reinitCalls = 0
    var retryCalls = 0

    override fun initialize(config: FirebaseConfig) = Unit

    override fun reinitialize(config: FirebaseConfig) {
        reinitCalls++
    }

    override fun retryTopicSubscription() {
        retryCalls++
    }

    override fun retryFailedTopicSubscription() = Unit
}

class FakeTopicsManager(
    initialTopics: List<String> = listOf(TingPreferences.DEFAULT_TOPIC),
    initialOverallState: TopicSubscriptionState = TopicSubscriptionState.SUBSCRIBED,
    initialTopicStates: Map<String, TopicSubscriptionState> = emptyMap(),
) : TopicsManager {
    val stateFlow =
        MutableStateFlow(
            TopicsState(
                subscribedTopics = initialTopics,
                overallState = initialOverallState,
                topicStates = initialTopicStates,
            ),
        )
    override val state: StateFlow<TopicsState> = stateFlow
    val addedTopics = mutableListOf<String>()
    val removedTopics = mutableListOf<String>()
    val replacedTopics = mutableListOf<List<String>>()

    override fun add(topic: String) {
        addedTopics.add(topic)
        val trimmed = topic.trim()
        val current = stateFlow.value
        if (trimmed !in current.subscribedTopics) {
            stateFlow.value = current.copy(subscribedTopics = current.subscribedTopics + trimmed)
        }
    }

    override fun remove(topic: String) {
        removedTopics.add(topic)
        val trimmed = topic.trim()
        val current = stateFlow.value
        stateFlow.value =
            current.copy(
                subscribedTopics = current.subscribedTopics.filterNot { it == trimmed },
                topicStates = current.topicStates - trimmed,
            )
    }

    override fun replaceAll(topics: List<String>) {
        replacedTopics.add(topics)
        stateFlow.value = stateFlow.value.copy(subscribedTopics = topics.distinct())
    }
}

class FakeNotificationPresenter : NotificationPresenter {
    val cancelledIds = mutableListOf<Long>()
    var cancelAllCalls = 0
    var testNotificationCalls = 0

    override fun ensureChannels() = Unit

    override fun present(
        alert: AlertEntity,
        decision: work.miron.ting.fcm.NotificationDecision,
    ) = Unit

    override fun presentTestNotification() {
        testNotificationCalls++
    }

    override fun cancel(alertId: Long) {
        cancelledIds.add(alertId)
    }

    override fun cancelAll() {
        cancelAllCalls++
    }
}

@Composable
internal fun TingAppRoot(
    alertDao: AlertDao,
    configRepository: FirebaseConfigRepository,
    firebaseInitializer: FirebaseInitializer,
    notificationPresenter: NotificationPresenter = NoOpNotificationPresenter,
    preferencesRepository: TingPreferencesRepository,
    topicsManager: TopicsManager =
        remember(preferencesRepository) {
            DefaultTopicsManager(
                preferencesRepository = preferencesRepository,
                client = NoOpTopicSubscriptionClient,
            )
        },
    deepLinkAlertId: Long? = null,
    onDeepLinkConsumed: () -> Unit = {},
    hasNotificationPermission: Boolean = true,
    onRequestNotificationPermission: () -> Unit = {},
    retentionPreferencesRepository: RetentionPreferencesRepository? = null,
    hasExactAlarmPermission: Boolean = true,
    onRequestExactAlarmPermission: () -> Unit = {},
    serverHeartbeats: List<ServerHeartbeatStatus> = emptyList(),
    heartbeatBaselineStale: Boolean = false,
    onForgetHeartbeatServer: ((String) -> Unit)? = null,
    onOnboardingComplete: () -> Unit = {},
    mutedSourceDao: MutedSourceDao? = null,
    quietHoursRepository: QuietHoursRepository? = null,
    alertTransitions: AlertTransitionsCoordinator =
        remember(alertDao, notificationPresenter) {
            AlertTransitionsCoordinator(
                alertDao = alertDao,
                notificationPresenter = notificationPresenter,
                snoozeScheduler = NoOpSnoozeScheduler,
                notificationPolicy = NotificationPolicy(),
            )
        },
    autoPruner: AutoPruner? =
        remember(alertDao, retentionPreferencesRepository, alertTransitions) {
            retentionPreferencesRepository?.let {
                AutoPruner(
                    alertDao = alertDao,
                    preferencesRepository = it,
                    alertTransitions = alertTransitions,
                )
            }
        },
) {
    val deps =
        remember(
            alertDao,
            configRepository,
            firebaseInitializer,
            notificationPresenter,
            preferencesRepository,
            topicsManager,
            retentionPreferencesRepository,
            mutedSourceDao,
            quietHoursRepository,
            alertTransitions,
            autoPruner,
        ) {
            TingAppDependencies(
                alertDao = alertDao,
                configRepository = configRepository,
                firebaseInitializer = firebaseInitializer,
                notificationPresenter = notificationPresenter,
                preferencesRepository = preferencesRepository,
                topicsManager = topicsManager,
                retentionPreferencesRepository = retentionPreferencesRepository,
                mutedSourceDao = mutedSourceDao,
                quietHoursRepository = quietHoursRepository,
                alertTransitions = alertTransitions,
                autoPruner = autoPruner,
            )
        }
    TingAppRoot(
        deps = deps,
        deepLinkAlertId = deepLinkAlertId,
        onDeepLinkConsumed = onDeepLinkConsumed,
        hasNotificationPermission = hasNotificationPermission,
        onRequestNotificationPermission = onRequestNotificationPermission,
        hasExactAlarmPermission = hasExactAlarmPermission,
        onRequestExactAlarmPermission = onRequestExactAlarmPermission,
        serverHeartbeats = serverHeartbeats,
        heartbeatBaselineStale = heartbeatBaselineStale,
        onForgetHeartbeatServer = onForgetHeartbeatServer,
        onOnboardingComplete = onOnboardingComplete,
    )
}

private object NoOpTopicSubscriptionClient : TopicSubscriptionClient {
    override fun isFirebaseInitialized(): Boolean = false

    override fun initializeApp(config: FirebaseConfig) = Unit

    override fun deleteApps() = Unit

    override fun subscribeToTopic(
        topic: String,
        onSuccess: () -> Unit,
        onFailure: (Exception) -> Unit,
    ) = Unit

    override fun unsubscribeFromTopic(
        topic: String,
        onSuccess: () -> Unit,
        onFailure: (Exception) -> Unit,
    ) = Unit
}
