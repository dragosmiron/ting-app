package work.miron.ting.ui

import android.content.Context
import android.net.Uri
import androidx.activity.compose.LocalActivityResultRegistryOwner
import androidx.activity.result.ActivityResultRegistry
import androidx.activity.result.ActivityResultRegistryOwner
import androidx.activity.result.contract.ActivityResultContract
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.core.app.ActivityOptionsCompat
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File
import work.miron.ting.config.FirebaseConfig
import work.miron.ting.config.FirebaseConfigRepository
import work.miron.ting.config.FirebaseInitializer
import work.miron.ting.config.TopicSubscriptionState
import work.miron.ting.data.AlertEntity
import work.miron.ting.data.TingDatabase
import work.miron.ting.ui.theme.TingTheme

@RunWith(RobolectricTestRunner::class)
class TingAppUiTest {

    @get:Rule
    val composeRule = createComposeRule()

    private lateinit var db: TingDatabase
    private lateinit var configRepo: InMemoryConfigRepo
    private lateinit var initializer: FakeFirebaseInitializer

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(context, TingDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        configRepo = InMemoryConfigRepo(
            FirebaseConfig("proj-1", "1:1:android:1", "key-1", "1")
        )
        initializer = FakeFirebaseInitializer()

        runBlocking {
            db.alertDao().insert(
                AlertEntity(
                    title = "Gatus Down",
                    body = "Service unreachable",
                    priority = "high",
                    source = "gatus",
                    url = "https://gatus.miron.work",
                    receivedAtEpochMs = 2_000L
                )
            )
            db.alertDao().insert(
                AlertEntity(
                    title = "Cron Complete",
                    body = "Nightly sync ok",
                    priority = "low",
                    source = "cron",
                    url = "",
                    receivedAtEpochMs = 1_000L
                )
            )
        }
    }

    @After
    fun tearDown() {
        db.close()
    }

    @OptIn(ExperimentalTestApi::class)
    @Test
    fun `filters by source opens detail and clears all alerts`() {
        composeRule.setContent {
            TingTheme {
                TingAppRoot(
                    alertDao = db.alertDao(),
                    configRepository = configRepo,
                    firebaseInitializer = initializer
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
        composeRule.onNodeWithTag("settings_project_id").assertIsDisplayed()
        composeRule.onNodeWithTag("settings_topic").assertIsDisplayed()
        composeRule.onNodeWithTag("settings_back_button").performClick()

        // Clear all with confirmation
        composeRule.waitUntilExactlyOneExists(hasTestTag("clear_all_button"), timeoutMillis = 5_000)
        composeRule.onNodeWithTag("clear_all_button").performClick()
        composeRule.onNodeWithTag("confirm_clear_all_button").performClick()
        composeRule.waitUntilExactlyOneExists(hasTestTag("empty_inbox"), timeoutMillis = 5_000)
        composeRule.onNodeWithTag("empty_inbox").assertIsDisplayed()
        assertEquals(0, initializer.reinitCalls)
    }

    @OptIn(ExperimentalTestApi::class)
    @Test
    fun `shows subscription retry banner when topic subscription fails`() {
        initializer.state.value = TopicSubscriptionState.FAILED
        composeRule.setContent {
            TingTheme {
                TingAppRoot(
                    alertDao = db.alertDao(),
                    configRepository = configRepo,
                    firebaseInitializer = initializer
                )
            }
        }

        composeRule.waitUntilExactlyOneExists(hasTestTag("subscription_warning_banner"), timeoutMillis = 5_000)
        composeRule.onNodeWithText("Retry").performClick()
        assertEquals(1, initializer.retryCalls)
    }

    @Test
    fun `first launch without config opens onboarding with hint and actions`() {
        configRepo.clear()
        composeRule.setContent {
            TingTheme {
                TingAppRoot(
                    alertDao = db.alertDao(),
                    configRepository = configRepo,
                    firebaseInitializer = initializer
                )
            }
        }

        composeRule.onNodeWithText("Bring Your Own Firebase").assertIsDisplayed()
        composeRule.onNodeWithText("work.miron.ting", substring = true).assertIsDisplayed()
        composeRule.onNodeWithText("SHA-1", substring = true).assertIsDisplayed()
        composeRule.onNodeWithTag("import_google_services_button").assertIsDisplayed()
        composeRule.onNodeWithTag("toggle_manual_entry_button").assertIsDisplayed()
        composeRule.onNodeWithText("Enter manually").assertIsDisplayed()
    }

    @OptIn(ExperimentalTestApi::class)
    @Test
    fun `onboarding manual entry validates required fields and requests permission before inbox`() {
        configRepo.clear()
        var permissionRequested = false
        composeRule.setContent {
            TingTheme {
                TingAppRoot(
                    alertDao = db.alertDao(),
                    configRepository = configRepo,
                    firebaseInitializer = initializer,
                    hasNotificationPermission = false,
                    onRequestNotificationPermission = { permissionRequested = true }
                )
            }
        }

        composeRule.onNodeWithTag("toggle_manual_entry_button").performClick()
        composeRule.onNodeWithTag("save_manual_config_button").performClick()
        composeRule.onNodeWithTag("onboarding_error").assertIsDisplayed()
        composeRule.onNodeWithText("All Firebase fields are required.").assertIsDisplayed()

        composeRule.onNodeWithText("Project ID").performTextInput("homelab-proj")
        composeRule.onNodeWithText("Application ID (mobilesdk_app_id)").performTextInput("1:999:android:abc")
        composeRule.onNodeWithText("API Key (current_key)").performTextInput("AIzaSyValidKey")
        composeRule.onNodeWithText("GCM Sender ID (project_number)").performTextInput("999")
        composeRule.onNodeWithTag("save_manual_config_button").performClick()

        composeRule.waitUntilExactlyOneExists(hasText("Gatus Down"), timeoutMillis = 5_000)
        assertTrue(permissionRequested)
        assertEquals(1, initializer.reinitCalls)
        assertEquals("homelab-proj", configRepo.load()?.projectId)
    }

    @OptIn(ExperimentalTestApi::class)
    @Test
    fun `onboarding import validates package name and enters inbox on valid json`() {
        configRepo.clear()
        val context = ApplicationProvider.getApplicationContext<Context>()
        val tempFile = File.createTempFile("google-services", ".json", context.cacheDir)
        tempFile.deleteOnExit()
        tempFile.writeText(
            """
            {
              "project_info": { "project_number": "123", "project_id": "wrong-proj" },
              "client": [{
                "client_info": {
                  "mobilesdk_app_id": "1:123:android:wrong",
                  "android_client_info": { "package_name": "com.example.wrong" }
                },
                "api_key": [{ "current_key": "key" }]
              }]
            }
            """.trimIndent()
        )
        val registryOwner = object : ActivityResultRegistryOwner {
            override val activityResultRegistry = object : ActivityResultRegistry() {
                override fun <I, O> onLaunch(
                    requestCode: Int,
                    contract: ActivityResultContract<I, O>,
                    input: I,
                    options: ActivityOptionsCompat?
                ) {
                    dispatchResult(requestCode, Uri.fromFile(tempFile))
                }
            }
        }
        var permissionRequested = false

        composeRule.setContent {
            CompositionLocalProvider(LocalActivityResultRegistryOwner provides registryOwner) {
                TingTheme {
                    TingAppRoot(
                        alertDao = db.alertDao(),
                        configRepository = configRepo,
                        firebaseInitializer = initializer,
                        hasNotificationPermission = false,
                        onRequestNotificationPermission = { permissionRequested = true }
                    )
                }
            }
        }

        composeRule.onNodeWithTag("import_google_services_button").performClick()
        composeRule.onNodeWithTag("onboarding_error").assertIsDisplayed()
        composeRule.onNodeWithText("No client entry found for package 'work.miron.ting'", substring = true)
            .assertIsDisplayed()

        tempFile.writeText(
            """
            {
              "project_info": { "project_number": "123456", "project_id": "my-homelab-ting" },
              "client": [{
                "client_info": {
                  "mobilesdk_app_id": "1:123456:android:abcdef",
                  "android_client_info": { "package_name": "work.miron.ting" }
                },
                "api_key": [{ "current_key": "AIzaSyValid" }]
              }]
            }
            """.trimIndent()
        )

        composeRule.onNodeWithTag("import_google_services_button").performClick()
        composeRule.waitUntilExactlyOneExists(hasText("Gatus Down"), timeoutMillis = 5_000)
        assertTrue(permissionRequested)
        assertEquals(1, initializer.reinitCalls)
        assertEquals("my-homelab-ting", configRepo.load()?.projectId)
    }

    @OptIn(ExperimentalTestApi::class)
    @Test
    fun `denying permission and failing subscription still opens inbox with recovery banners`() {
        configRepo.clear()
        initializer.state.value = TopicSubscriptionState.FAILED
        var permissionRequestCount = 0

        composeRule.setContent {
            TingTheme {
                TingAppRoot(
                    alertDao = db.alertDao(),
                    configRepository = configRepo,
                    firebaseInitializer = initializer,
                    hasNotificationPermission = false,
                    onRequestNotificationPermission = { permissionRequestCount++ }
                )
            }
        }

        composeRule.onNodeWithTag("toggle_manual_entry_button").performClick()
        composeRule.onNodeWithText("Project ID").performTextInput("homelab-proj")
        composeRule.onNodeWithText("Application ID (mobilesdk_app_id)").performTextInput("1:999:android:abc")
        composeRule.onNodeWithText("API Key (current_key)").performTextInput("AIzaSyValidKey")
        composeRule.onNodeWithText("GCM Sender ID (project_number)").performTextInput("999")
        composeRule.onNodeWithTag("save_manual_config_button").performClick()

        composeRule.waitUntilExactlyOneExists(hasTestTag("permission_warning_banner"), timeoutMillis = 5_000)
        composeRule.onNodeWithTag("subscription_warning_banner").assertIsDisplayed()
        assertEquals(1, permissionRequestCount)

        composeRule.onNodeWithText("Grant").performClick()
        assertEquals(2, permissionRequestCount)

        composeRule.onNodeWithText("Retry").performClick()
        assertEquals(1, initializer.retryCalls)
    }

    private class InMemoryConfigRepo(private var config: FirebaseConfig?) : FirebaseConfigRepository {
        override fun load(): FirebaseConfig? = config
        override fun save(config: FirebaseConfig) {
            this.config = config
        }
        override fun clear() {
            config = null
        }
    }

    private class FakeFirebaseInitializer : FirebaseInitializer {
        val state = MutableStateFlow(TopicSubscriptionState.SUBSCRIBED)
        override val subscriptionState: StateFlow<TopicSubscriptionState> = state
        var reinitCalls = 0
        var retryCalls = 0
        override fun initialize(config: FirebaseConfig) {}
        override fun reinitialize(config: FirebaseConfig) {
            reinitCalls++
        }
        override fun retryTopicSubscription() {
            retryCalls++
        }
    }
}
