package work.miron.ting.fcm

import android.Manifest
import android.app.Application
import android.app.Notification
import android.app.NotificationManager
import android.content.Context
import android.graphics.Bitmap
import androidx.core.app.NotificationCompat
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import work.miron.ting.data.AlertEntity

@RunWith(RobolectricTestRunner::class)
class NotificationPresenterTest {
    private lateinit var context: Context
    private lateinit var notificationManager: NotificationManager

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        Shadows.shadowOf(context as Application).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        notificationManager = context.getSystemService(NotificationManager::class.java)
    }

    @Test
    fun `renders BigPictureStyle when imageUrl loads`() {
        val sampleBitmap = Bitmap.createBitmap(16, 16, Bitmap.Config.ARGB_8888)
        val presenter =
            AndroidNotificationPresenter(
                context = context,
                imageLoader = { url ->
                    assertEquals("https://cam.example.com/snap.jpg", url)
                    sampleBitmap
                },
            )

        presenter.present(
            AlertEntity(
                id = 42L,
                title = "Motion",
                body = "Driveway camera",
                priority = "high",
                source = "frigate",
                url = "",
                receivedAtEpochMs = 1_700_000_000_000L,
                imageUrl = "https://cam.example.com/snap.jpg",
            ),
        )

        val shadowNm = Shadows.shadowOf(notificationManager)
        val posted = shadowNm.getNotification(42)
        assertNotNull(posted)
        assertEquals(
            Notification.BigPictureStyle::class.java.name,
            posted!!.extras.getString(NotificationCompat.EXTRA_TEMPLATE),
        )
    }

    @Test
    fun `falls back to BigTextStyle when imageUrl fails or throws`() {
        val failingPresenter =
            AndroidNotificationPresenter(
                context = context,
                imageLoader = { throw java.io.IOException("network timeout") },
            )

        failingPresenter.present(
            AlertEntity(
                id = 43L,
                title = "Motion",
                body = "Driveway camera",
                priority = "normal",
                source = "frigate",
                url = "",
                receivedAtEpochMs = 1_700_000_000_000L,
                imageUrl = "https://cam.example.com/timeout.jpg",
            ),
        )

        val shadowNm = Shadows.shadowOf(notificationManager)
        val posted = shadowNm.getNotification(43)
        assertNotNull(posted)
        assertEquals(
            Notification.BigTextStyle::class.java.name,
            posted!!.extras.getString(NotificationCompat.EXTRA_TEMPLATE),
        )
    }

    @Test
    fun `does not invoke imageLoader when imageUrl is blank`() {
        var called = false
        val presenter =
            AndroidNotificationPresenter(
                context = context,
                imageLoader = {
                    called = true
                    null
                },
            )

        presenter.present(
            AlertEntity(
                id = 44L,
                title = "Ping",
                body = "All good",
                priority = "low",
                source = "gatus",
                url = "",
                receivedAtEpochMs = 1_700_000_000_000L,
                imageUrl = "",
            ),
        )

        assertFalse(called)
        val shadowNm = Shadows.shadowOf(notificationManager)
        val posted = shadowNm.getNotification(44)
        assertNotNull(posted)
        assertEquals(
            Notification.BigTextStyle::class.java.name,
            posted!!.extras.getString(NotificationCompat.EXTRA_TEMPLATE),
        )
    }
}
