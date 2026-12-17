package work.miron.ting.fcm

import android.app.Application
import android.app.Notification
import android.app.NotificationManager
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import work.miron.ting.data.AlertEntity

@RunWith(RobolectricTestRunner::class)
class AndroidNotificationPresenterTest {

    @Test
    fun `posts public notification when lock screen redaction is disabled`() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        Shadows.shadowOf(app).grantPermissions(android.Manifest.permission.POST_NOTIFICATIONS)
        val manager = app.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val shadowManager = Shadows.shadowOf(manager)

        val presenter = AndroidNotificationPresenter(app, redactLockScreenProvider = { false })
        presenter.present(
            AlertEntity(
                id = 42L,
                title = "Secret Host Down",
                body = "10.0.10.5 unreachable",
                priority = "high",
                source = "gatus",
                url = "",
                receivedAtEpochMs = 1_000L
            )
        )

        val posted = shadowManager.getNotification(42)
        assertNotNull(posted)
        assertEquals(Notification.VISIBILITY_PUBLIC, posted.visibility)
        assertNull(posted.publicVersion)
    }

    @Test
    fun `posts VISIBILITY_PRIVATE with generic public fallback when lock screen redaction is enabled`() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        Shadows.shadowOf(app).grantPermissions(android.Manifest.permission.POST_NOTIFICATIONS)
        val manager = app.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val shadowManager = Shadows.shadowOf(manager)

        val presenter = AndroidNotificationPresenter(app, redactLockScreenProvider = { true })
        presenter.present(
            AlertEntity(
                id = 43L,
                title = "Secret Host Down",
                body = "10.0.10.5 unreachable",
                priority = "high",
                source = "gatus",
                url = "",
                receivedAtEpochMs = 1_000L
            )
        )

        val posted = shadowManager.getNotification(43)
        assertNotNull(posted)
        assertEquals(Notification.VISIBILITY_PRIVATE, posted.visibility)
        val publicVersion = posted.publicVersion
        assertNotNull(publicVersion)
        assertEquals("Ting", publicVersion!!.extras.getString(Notification.EXTRA_TITLE))
        assertEquals("New alert received", publicVersion.extras.getString(Notification.EXTRA_TEXT))
    }

    @Test
    fun `presentTestNotification posts local notification without server call`() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        Shadows.shadowOf(app).grantPermissions(android.Manifest.permission.POST_NOTIFICATIONS)
        val manager = app.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val shadowManager = Shadows.shadowOf(manager)

        val presenter = AndroidNotificationPresenter(app, redactLockScreenProvider = { true })
        presenter.presentTestNotification()

        val all = shadowManager.allNotifications
        assertTrue(all.isNotEmpty())
        val posted = all.last()
        assertEquals(Notification.VISIBILITY_PRIVATE, posted.visibility)
        assertNotNull(posted.publicVersion)
    }
}
