package work.miron.ting.ui

import android.app.Application
import android.content.ClipboardManager
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasParent
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performSemanticsAction
import androidx.core.content.IntentCompat
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import work.miron.ting.config.InMemoryTingPreferencesRepository
import work.miron.ting.data.AlertEntity
import work.miron.ting.fcm.AlertTransitionsCoordinator
import work.miron.ting.fcm.TrackingSnoozeScheduler
import work.miron.ting.fcm.fakeNotificationPolicy
import work.miron.ting.ui.theme.TingTheme

@RunWith(RobolectricTestRunner::class)
class DetailScreenFlowTest : TingAppUiTestBase() {
    @OptIn(ExperimentalTestApi::class)
    @Test
    fun `detail screen renders priority source timestamps and open url visibility`() {
        val fiveMinutesAgo = System.currentTimeMillis() - 5 * 60_000L
        val insertedId =
            runBlocking {
                db.alertDao().insert(
                    AlertEntity(
                        title = "Backup Disk Almost Full on Proxmox Node",
                        body = "Pool tank reached 91% capacity",
                        priority = "normal",
                        source = "proxmox",
                        url = "",
                        receivedAtEpochMs = fiveMinutesAgo,
                    ),
                )
            }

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

        composeRule.waitUntilExactlyOneExists(hasText("Backup Disk Almost Full on Proxmox Node"), timeoutMillis = 5_000)
        composeRule.onNodeWithTag("alert_item_$insertedId").performClick()

        composeRule.waitUntilExactlyOneExists(hasTestTag("detail_body"), timeoutMillis = 5_000)
        composeRule.onNodeWithTag("detail_title").assertIsDisplayed()
        composeRule.onNodeWithText("Backup Disk Almost Full on Proxmox Node").assertIsDisplayed()
        composeRule.onNodeWithTag("detail_priority_badge").assertIsDisplayed()
        composeRule.onNodeWithText("NORMAL").assertIsDisplayed()
        composeRule.onNodeWithTag("detail_source").assertMonospaceFont()
        composeRule.onNodeWithText("Source: proxmox").assertIsDisplayed()
        composeRule.onNodeWithTag("detail_timestamp").assertMonospaceFont()
        composeRule.onNodeWithTag("detail_relative_timestamp").assertMonospaceFont()
        composeRule.onNodeWithText("5m ago", substring = true).assertIsDisplayed()
        composeRule.onNodeWithText("Pool tank reached 91% capacity").assertIsDisplayed()
        composeRule.onNodeWithTag("detail_open_url_button").assertDoesNotExist()
    }

    @OptIn(ExperimentalTestApi::class)
    @Test
    fun `detail top bar copy share and delete actions work and delete returns to inbox`() {
        val context = ApplicationProvider.getApplicationContext<Application>()
        composeRule.setContent {
            TingTheme {
                TingAppRoot(
                    preferencesRepository = InMemoryTingPreferencesRepository(),
                    alertDao = db.alertDao(),
                    configRepository = configRepo,
                    firebaseInitializer = initializer,
                    notificationPresenter = presenter,
                )
            }
        }

        composeRule.waitUntilExactlyOneExists(hasText("Gatus Down"), timeoutMillis = 5_000)
        composeRule.onNodeWithText("Gatus Down").performClick()
        composeRule.waitUntilExactlyOneExists(hasTestTag("detail_copy_button"), timeoutMillis = 5_000)

        // Copy alert to clipboard
        composeRule.onNodeWithTag("detail_copy_button").performClick()
        val clipboard = context.getSystemService(ClipboardManager::class.java)
        val copied =
            clipboard.primaryClip
                ?.getItemAt(0)
                ?.text
                ?.toString()
                .orEmpty()
        assertTrue(copied.contains("Gatus Down"))
        assertTrue(copied.contains("Service unreachable"))
        assertTrue(copied.contains("https://gatus.miron.work"))

        // Share alert via ACTION_SEND chooser
        composeRule.onNodeWithTag("detail_share_button").performClick()
        val startedIntent = Shadows.shadowOf(context).nextStartedActivity
        assertEquals(Intent.ACTION_CHOOSER, startedIntent?.action)
        val shareIntent =
            startedIntent?.let {
                IntentCompat.getParcelableExtra(it, Intent.EXTRA_INTENT, Intent::class.java)
            }
        assertEquals(Intent.ACTION_SEND, shareIntent?.action)
        assertTrue(shareIntent?.getStringExtra(Intent.EXTRA_TEXT)?.contains("Gatus Down") == true)

        // Delete alert returns to Inbox
        composeRule.onNodeWithTag("detail_delete_button").performClick()
        composeRule.waitUntilExactlyOneExists(hasTestTag("alerts_list"), timeoutMillis = 5_000)
        composeRule.onNodeWithText("Gatus Down").assertDoesNotExist()
    }

    @OptIn(ExperimentalTestApi::class)
    @Test
    fun `deep link navigates directly to detail and back returns to inbox`() {
        var deepLinkId by mutableStateOf<Long?>(1L)
        composeRule.setContent {
            TingTheme {
                TingAppRoot(
                    preferencesRepository = InMemoryTingPreferencesRepository(),
                    alertDao = db.alertDao(),
                    configRepository = configRepo,
                    firebaseInitializer = initializer,
                    notificationPresenter = presenter,
                    deepLinkAlertId = deepLinkId,
                    onDeepLinkConsumed = { deepLinkId = null },
                )
            }
        }

        composeRule.waitUntilExactlyOneExists(hasTestTag("detail_body"), timeoutMillis = 5_000)
        composeRule.onNodeWithText("Gatus Down").assertIsDisplayed()
        composeRule.onNodeWithText("Service unreachable").assertIsDisplayed()
        composeRule.waitUntil(timeoutMillis = 5_000) { presenter.cancelledIds.contains(1L) }

        composeRule.onNodeWithTag("detail_back_button").performClick()
        composeRule.waitUntilExactlyOneExists(hasTestTag("alerts_list"), timeoutMillis = 5_000)
        composeRule.waitUntilDoesNotExist(hasTestTag("unread_dot_1"), timeoutMillis = 5_000)
    }

    @OptIn(ExperimentalTestApi::class)
    @Test
    fun `resuming with new deep link navigates to new detail and back returns to inbox`() {
        var deepLinkId by mutableStateOf<Long?>(1L)
        composeRule.setContent {
            TingTheme {
                TingAppRoot(
                    preferencesRepository = InMemoryTingPreferencesRepository(),
                    alertDao = db.alertDao(),
                    configRepository = configRepo,
                    firebaseInitializer = initializer,
                    notificationPresenter = presenter,
                    deepLinkAlertId = deepLinkId,
                    onDeepLinkConsumed = { deepLinkId = null },
                )
            }
        }

        composeRule.waitUntilExactlyOneExists(hasText("Gatus Down"), timeoutMillis = 5_000)

        // Simulate onNewIntent with another alert ID while Detail 1 is open
        composeRule.runOnIdle {
            deepLinkId = 2L
        }

        composeRule.waitUntilExactlyOneExists(hasText("Cron Complete"), timeoutMillis = 5_000)
        composeRule.onNodeWithText("Nightly sync ok").assertIsDisplayed()

        // Back should return directly to Inbox, not Detail 1
        composeRule.onNodeWithTag("detail_back_button").performClick()
        composeRule.waitUntilExactlyOneExists(hasTestTag("alerts_list"), timeoutMillis = 5_000)
        composeRule.onNodeWithText("Gatus Down").assertIsDisplayed()
    }

    @OptIn(ExperimentalTestApi::class)
    @Test
    fun `deep link to missing alert id falls back silently to inbox`() {
        var deepLinkId by mutableStateOf<Long?>(999L)
        composeRule.setContent {
            TingTheme {
                TingAppRoot(
                    preferencesRepository = InMemoryTingPreferencesRepository(),
                    alertDao = db.alertDao(),
                    configRepository = configRepo,
                    firebaseInitializer = initializer,
                    notificationPresenter = presenter,
                    deepLinkAlertId = deepLinkId,
                    onDeepLinkConsumed = { deepLinkId = null },
                )
            }
        }

        composeRule.waitUntilExactlyOneExists(hasTestTag("alerts_list"), timeoutMillis = 5_000)
        composeRule.onNodeWithText("Gatus Down").assertIsDisplayed()
        composeRule.onNodeWithTag("detail_body").assertDoesNotExist()
        composeRule.onNodeWithText("Alert not found").assertDoesNotExist()
    }

    @OptIn(ExperimentalTestApi::class)
    @Test
    fun `detail screen exposes mark unread for read alert and updates inbox badge`() {
        composeRule.setContent {
            TingTheme {
                TingAppRoot(
                    preferencesRepository = InMemoryTingPreferencesRepository(),
                    alertDao = db.alertDao(),
                    configRepository = configRepo,
                    firebaseInitializer = initializer,
                    notificationPresenter = presenter,
                )
            }
        }

        composeRule.waitUntilExactlyOneExists(hasText("Gatus Down"), timeoutMillis = 5_000)
        composeRule.onNodeWithText("Gatus Down").performClick()
        composeRule.waitUntilExactlyOneExists(hasTestTag("detail_mark_unread_button"), timeoutMillis = 5_000)

        composeRule.onNodeWithTag("detail_mark_unread_button").performClick()
        composeRule.waitUntilDoesNotExist(hasTestTag("detail_mark_unread_button"), timeoutMillis = 5_000)

        composeRule.onNodeWithTag("detail_back_button").performClick()
        composeRule.waitUntil(timeoutMillis = 5_000) {
            composeRule.onAllNodesWithTag("unread_dot_1", useUnmergedTree = true).fetchSemanticsNodes().size == 1
        }
        composeRule.onNodeWithText("2").assertIsDisplayed()
        assertEquals(false, runBlocking { db.alertDao().getById(1L)?.isRead })
    }

    @OptIn(ExperimentalTestApi::class)
    @Test
    fun `detail screen displays inline image preview when imageUrl loads`() {
        val insertedId =
            runBlocking {
                db.alertDao().insert(
                    AlertEntity(
                        title = "Front Door Motion",
                        body = "Person detected",
                        priority = "normal",
                        source = "frigate",
                        url = "",
                        receivedAtEpochMs = 5_000L,
                        imageUrl = "https://cam.example.com/snap.jpg",
                    ),
                )
            }
        val sampleBitmap = Bitmap.createBitmap(32, 32, Bitmap.Config.ARGB_8888).asImageBitmap()

        composeRule.setContent {
            TingTheme {
                CompositionLocalProvider(LocalAlertImageLoader provides { sampleBitmap }) {
                    TingAppRoot(
                        preferencesRepository = InMemoryTingPreferencesRepository(),
                        alertDao = db.alertDao(),
                        configRepository = configRepo,
                        firebaseInitializer = initializer,
                    )
                }
            }
        }

        composeRule.waitUntilExactlyOneExists(hasTestTag("alert_item_$insertedId"), timeoutMillis = 5_000)
        composeRule.onNodeWithTag("alert_item_$insertedId").performClick()

        composeRule.waitUntilExactlyOneExists(hasTestTag("detail_image_preview"), timeoutMillis = 5_000)
        composeRule.onNodeWithTag("detail_image_preview").assertIsDisplayed()
        composeRule.onNodeWithTag("detail_image_error").assertDoesNotExist()
    }

    @OptIn(ExperimentalTestApi::class)
    @Test
    fun `clicking embedded url in alert body opens browser from detail screen`() {
        val body = "Inspect logs at https://nas.miron.work/logs/42."
        runBlocking {
            db.alertDao().insert(
                AlertEntity(
                    title = "Backup Failed",
                    body = body,
                    priority = "high",
                    source = "cron",
                    url = "",
                    receivedAtEpochMs = 3_000L,
                ),
            )
        }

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

        composeRule.waitUntilExactlyOneExists(hasText("Backup Failed"), timeoutMillis = 5_000)
        composeRule.onNodeWithText("Backup Failed").performClick()
        composeRule.waitUntilExactlyOneExists(hasTestTag("detail_body"), timeoutMillis = 5_000)

        composeRule
            .onNode(
                hasParent(hasTestTag("detail_body")) and hasClickAction(),
                useUnmergedTree = true,
            ).performSemanticsAction(SemanticsActions.OnClick)

        val app = ApplicationProvider.getApplicationContext<Application>()
        val started = Shadows.shadowOf(app).nextStartedActivity
        assertNotNull(started)
        assertEquals(Intent.ACTION_VIEW, started.action)
        assertEquals(Uri.parse("https://nas.miron.work/logs/42"), started.data)
    }

    @OptIn(ExperimentalTestApi::class)
    @Test
    fun `detail screen shows graceful error fallback when imageUrl fails to load`() {
        val insertedId =
            runBlocking {
                db.alertDao().insert(
                    AlertEntity(
                        title = "Garage Motion",
                        body = "Snapshot unreachable",
                        priority = "low",
                        source = "frigate",
                        url = "",
                        receivedAtEpochMs = 5_000L,
                        imageUrl = "https://cam.example.com/broken.jpg",
                    ),
                )
            }

        composeRule.setContent {
            TingTheme {
                CompositionLocalProvider(LocalAlertImageLoader provides { error("network failure") }) {
                    TingAppRoot(
                        preferencesRepository = InMemoryTingPreferencesRepository(),
                        alertDao = db.alertDao(),
                        configRepository = configRepo,
                        firebaseInitializer = initializer,
                    )
                }
            }
        }

        composeRule.waitUntilExactlyOneExists(hasTestTag("alert_item_$insertedId"), timeoutMillis = 5_000)
        composeRule.onNodeWithTag("alert_item_$insertedId").performClick()

        composeRule.waitUntilExactlyOneExists(hasTestTag("detail_image_error"), timeoutMillis = 5_000)
        composeRule.onNodeWithText("Image preview unavailable").assertIsDisplayed()
        composeRule.onNodeWithTag("detail_image_preview").assertDoesNotExist()
    }

    @OptIn(ExperimentalTestApi::class)
    @Test
    fun `snoozes alert from detail screen and cancels snooze`() {
        val scheduler = TrackingSnoozeScheduler()
        composeRule.setContent {
            TingTheme {
                TingAppRoot(
                    preferencesRepository = InMemoryTingPreferencesRepository(),
                    alertDao = db.alertDao(),
                    configRepository = configRepo,
                    firebaseInitializer = initializer,
                    notificationPresenter = presenter,
                    alertTransitions =
                        AlertTransitionsCoordinator(
                            db.alertDao(),
                            presenter,
                            scheduler,
                            notificationPolicy = fakeNotificationPolicy(),
                        ),
                )
            }
        }

        composeRule.waitUntilExactlyOneExists(hasTestTag("alert_item_1"), timeoutMillis = 5_000)
        composeRule.onNodeWithTag("alert_item_1").performClick()

        composeRule.waitUntilExactlyOneExists(hasTestTag("detail_snooze_button"), timeoutMillis = 5_000)
        composeRule.onNodeWithTag("detail_snooze_button").performClick()

        composeRule.waitUntilExactlyOneExists(hasTestTag("snooze_duration_1h"), timeoutMillis = 5_000)
        composeRule.onNodeWithTag("snooze_duration_1h").performClick()

        composeRule.waitUntilExactlyOneExists(hasTestTag("detail_snoozed_badge"), timeoutMillis = 5_000)
        composeRule.waitUntil(timeoutMillis = 5_000) {
            presenter.cancelledIds.contains(1L) && scheduler.scheduled.size == 1
        }
        assertTrue(presenter.cancelledIds.contains(1L))
        assertEquals(1, scheduler.scheduled.size)

        composeRule.onNodeWithTag("detail_cancel_snooze_button").performClick()
        composeRule.waitUntilDoesNotExist(hasTestTag("detail_snoozed_badge"), timeoutMillis = 5_000)
        composeRule.waitUntil(timeoutMillis = 5_000) { scheduler.cancelled.contains(1L) }
        assertTrue(scheduler.cancelled.contains(1L))
    }

    @OptIn(ExperimentalTestApi::class)
    @Test
    fun `back from detail keeps inbox scroll position`() {
        val idsByTitle = mutableMapOf<String, Long>()
        runBlocking {
            db.alertDao().deleteAll()
            for (i in 1..25) {
                val id =
                    db.alertDao().insert(
                        AlertEntity(
                            title = "Alert $i",
                            body = "Body $i",
                            priority = "normal",
                            source = "gatus",
                            url = "",
                            receivedAtEpochMs = i * 1_000L,
                        ),
                    )
                idsByTitle["Alert $i"] = id
            }
        }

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

        composeRule.waitUntilExactlyOneExists(hasText("Alert 25"), timeoutMillis = 5_000)
        composeRule.onNodeWithTag("alerts_list").performScrollToIndex(15)
        composeRule.waitUntilDoesNotExist(hasText("Alert 25"), timeoutMillis = 5_000)

        composeRule.onNodeWithTag("alert_item_${idsByTitle.getValue("Alert 10")}").performClick()
        composeRule.waitUntilExactlyOneExists(hasTestTag("detail_body"), timeoutMillis = 5_000)
        composeRule.onNodeWithTag("detail_back_button").performClick()

        composeRule.waitUntilExactlyOneExists(hasTestTag("alerts_list"), timeoutMillis = 5_000)
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Alert 10").assertIsDisplayed()
        composeRule.onNodeWithText("Alert 25").assertDoesNotExist()
    }

    @OptIn(ExperimentalTestApi::class)
    @Test
    fun `mark all read then open detail and mark unread sticks on first tap`() {
        val alertId =
            runBlocking {
                db.alertDao().insert(
                    AlertEntity(
                        title = "Router Down",
                        body = "Lost ping",
                        priority = "high",
                        source = "gatus",
                        url = "",
                        receivedAtEpochMs = 5_000L,
                        isRead = false,
                    ),
                )
            }

        composeRule.setContent {
            TingTheme {
                TingAppRoot(
                    alertDao = db.alertDao(),
                    configRepository = configRepo,
                    firebaseInitializer = initializer,
                    preferencesRepository = InMemoryTingPreferencesRepository(),
                )
            }
        }

        composeRule.waitUntilExactlyOneExists(hasText("Router Down"), timeoutMillis = 5_000)
        composeRule.onNodeWithTag("inbox_overflow_button").performClick()
        composeRule.onNodeWithTag("mark_all_read_button").performClick()
        composeRule.waitUntil(timeoutMillis = 5_000) {
            runBlocking { db.alertDao().getById(alertId)?.isRead == true }
        }

        composeRule.onNodeWithTag("alert_item_$alertId").performClick()
        composeRule.waitUntilExactlyOneExists(hasText("Lost ping"), timeoutMillis = 5_000)

        composeRule.onNodeWithTag("detail_mark_unread_button").performClick()
        composeRule.waitUntil(timeoutMillis = 5_000) {
            runBlocking { db.alertDao().getById(alertId)?.isRead == false }
        }
        composeRule.waitForIdle()
        runBlocking {
            assertFalse(db.alertDao().getById(alertId)!!.isRead)
        }
        // Still on DetailScreen
        composeRule.onNodeWithText("Lost ping").assertIsDisplayed()
    }

    @OptIn(ExperimentalTestApi::class)
    @Test
    fun `detail keeps alert unread after state restoration`() {
        val alertId =
            runBlocking {
                db.alertDao().insert(
                    AlertEntity(
                        title = "Disk Alert",
                        body = "95% full",
                        priority = "high",
                        source = "nas",
                        url = "",
                        receivedAtEpochMs = 5_000L,
                        isRead = false,
                    ),
                )
            }
        val restorationTester = StateRestorationTester(composeRule)
        var pendingDeepLink: Long? = alertId

        restorationTester.setContent {
            TingTheme {
                TingAppRoot(
                    alertDao = db.alertDao(),
                    configRepository = configRepo,
                    firebaseInitializer = initializer,
                    preferencesRepository = InMemoryTingPreferencesRepository(),
                    deepLinkAlertId = pendingDeepLink,
                    onDeepLinkConsumed = { pendingDeepLink = null },
                )
            }
        }

        composeRule.waitUntilExactlyOneExists(hasText("Disk Alert"), timeoutMillis = 5_000)
        composeRule.waitUntil(timeoutMillis = 5_000) {
            runBlocking {
                db
                    .alertDao()
                    .observeById(alertId)
                    .first()
                    ?.isRead == true
            }
        }
        composeRule.onNodeWithTag("detail_mark_unread_button").performClick()
        composeRule.waitUntil(timeoutMillis = 5_000) {
            runBlocking {
                db
                    .alertDao()
                    .observeById(alertId)
                    .first()
                    ?.isRead == false
            }
        }

        restorationTester.emulateSavedInstanceStateRestore()
        composeRule.waitForIdle()
        runBlocking {
            assertFalse(
                db
                    .alertDao()
                    .observeById(alertId)
                    .first()!!
                    .isRead,
            )
        }
    }
}
