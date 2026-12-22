package work.miron.ting.ui

import android.content.Context
import android.net.Uri
import androidx.activity.compose.LocalActivityResultRegistryOwner
import androidx.activity.result.ActivityResultRegistry
import androidx.activity.result.ActivityResultRegistryOwner
import androidx.activity.result.contract.ActivityResultContract
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.core.app.ActivityOptionsCompat
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import work.miron.ting.config.InMemoryTingPreferencesRepository
import work.miron.ting.config.TopicSubscriptionState
import work.miron.ting.ui.theme.TingTheme
import java.io.File

@RunWith(RobolectricTestRunner::class)
class OnboardingScreenTest : TingAppUiTestBase() {
    @Test
    fun `first launch without config opens onboarding with hint and actions`() {
        configRepo.clear()
        composeRule.setContent {
            TingTheme {
                TingAppRoot(
                    preferencesRepository = InMemoryTingPreferencesRepository(),
                    alertDao = db.alertDao(),
                    configRepository = configRepo,
                    firebaseInitializer = initializer,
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
                    preferencesRepository = InMemoryTingPreferencesRepository(),
                    alertDao = db.alertDao(),
                    configRepository = configRepo,
                    firebaseInitializer = initializer,
                    hasNotificationPermission = false,
                    onRequestNotificationPermission = { permissionRequested = true },
                )
            }
        }

        composeRule.onNodeWithTag("toggle_manual_entry_button").performScrollTo().performClick()
        composeRule.onNodeWithTag("save_manual_config_button").performScrollTo().performClick()
        composeRule.onNodeWithTag("onboarding_error").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("All Firebase fields are required.").performScrollTo().assertIsDisplayed()

        composeRule.onNodeWithText("Project ID").performScrollTo().performTextInput("homelab-proj")
        composeRule
            .onNodeWithText("Application ID (mobilesdk_app_id)")
            .performScrollTo()
            .performTextInput("1:999:android:abc")
        composeRule.onNodeWithText("API key (current_key)").performScrollTo().performTextInput("AIzaSyValidKey")
        composeRule.onNodeWithText("GCM Sender ID (project_number)").performScrollTo().performTextInput("999")
        composeRule.onNodeWithTag("save_manual_config_button").performScrollTo().performClick()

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
            """.trimIndent(),
        )
        val registryOwner =
            object : ActivityResultRegistryOwner {
                override val activityResultRegistry =
                    object : ActivityResultRegistry() {
                        override fun <I, O> onLaunch(
                            requestCode: Int,
                            contract: ActivityResultContract<I, O>,
                            input: I,
                            options: ActivityOptionsCompat?,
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
                        preferencesRepository = InMemoryTingPreferencesRepository(),
                        alertDao = db.alertDao(),
                        configRepository = configRepo,
                        firebaseInitializer = initializer,
                        hasNotificationPermission = false,
                        onRequestNotificationPermission = { permissionRequested = true },
                    )
                }
            }
        }

        composeRule.onNodeWithTag("import_google_services_button").performClick()
        composeRule.waitUntilExactlyOneExists(hasTestTag("onboarding_error"), timeoutMillis = 5_000)
        composeRule.onNodeWithTag("onboarding_error").assertIsDisplayed()
        composeRule
            .onNodeWithText("No client entry found for package 'work.miron.ting'", substring = true)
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
            """.trimIndent(),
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
        val topicsManager = FakeTopicsManager(initialOverallState = TopicSubscriptionState.FAILED)
        var permissionRequestCount = 0

        composeRule.setContent {
            TingTheme {
                TingAppRoot(
                    preferencesRepository = InMemoryTingPreferencesRepository(),
                    topicsManager = topicsManager,
                    alertDao = db.alertDao(),
                    configRepository = configRepo,
                    firebaseInitializer = initializer,
                    hasNotificationPermission = false,
                    onRequestNotificationPermission = { permissionRequestCount++ },
                )
            }
        }

        composeRule.onNodeWithTag("toggle_manual_entry_button").performScrollTo().performClick()
        composeRule.onNodeWithText("Project ID").performScrollTo().performTextInput("homelab-proj")
        composeRule
            .onNodeWithText("Application ID (mobilesdk_app_id)")
            .performScrollTo()
            .performTextInput("1:999:android:abc")
        composeRule.onNodeWithText("API key (current_key)").performScrollTo().performTextInput("AIzaSyValidKey")
        composeRule.onNodeWithText("GCM Sender ID (project_number)").performScrollTo().performTextInput("999")
        composeRule.onNodeWithTag("save_manual_config_button").performScrollTo().performClick()

        composeRule.waitUntilExactlyOneExists(hasTestTag("permission_warning_banner"), timeoutMillis = 5_000)
        composeRule.onNodeWithTag("subscription_warning_banner").assertIsDisplayed()
        assertEquals(1, permissionRequestCount)

        composeRule.onNodeWithText("Grant permission").performClick()
        assertEquals(2, permissionRequestCount)

        composeRule.onNodeWithText("Retry subscription").performClick()
        assertEquals(1, initializer.retryCalls)
    }

    @OptIn(ExperimentalTestApi::class)
    @Test
    fun `onboarding completion invokes heartbeat callback`() {
        configRepo.clear()
        var completed = false

        composeRule.setContent {
            TingTheme {
                TingAppRoot(
                    alertDao = db.alertDao(),
                    configRepository = configRepo,
                    firebaseInitializer = initializer,
                    preferencesRepository = InMemoryTingPreferencesRepository(),
                    onOnboardingComplete = { completed = true },
                )
            }
        }

        composeRule.onNodeWithTag("toggle_manual_entry_button").performScrollTo().performClick()
        composeRule.onNodeWithText("Project ID").performScrollTo().performTextInput("proj")
        composeRule
            .onNodeWithText("Application ID (mobilesdk_app_id)")
            .performScrollTo()
            .performTextInput("1:1:android:1")
        composeRule.onNodeWithText("API key (current_key)").performScrollTo().performTextInput("key")
        composeRule.onNodeWithText("GCM Sender ID (project_number)").performScrollTo().performTextInput("1")
        composeRule.onNodeWithTag("save_manual_config_button").performScrollTo().performClick()
        composeRule.waitUntilExactlyOneExists(hasTestTag("alerts_list"), timeoutMillis = 5_000)
        assertTrue(completed)
    }
}
