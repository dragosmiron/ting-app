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
    fun `renders BigPictureStyle when pre-fetched bitmap is provided`() {
        val sampleBitmap = Bitmap.createBitmap(16, 16, Bitmap.Config.ARGB_8888)
        val presenter = AndroidNotificationPresenter(context = context)
        val alert =
            AlertEntity(
                id = 42L,
                title = "Motion",
                body = "Driveway camera",
                priority = "high",
                source = "frigate",
                url = "",
                receivedAtEpochMs = 1_700_000_000_000L,
                imageUrl = "https://cam.example.com/snap.jpg",
            )

        presenter.present(
            alert = alert,
            decision = NotificationPolicy.decisionForPost(alert),
            image = sampleBitmap,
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
    fun `falls back to BigTextStyle when pre-fetched bitmap is null`() {
        val presenter = AndroidNotificationPresenter(context = context)
        val alert =
            AlertEntity(
                id = 43L,
                title = "Motion",
                body = "Driveway camera",
                priority = "normal",
                source = "frigate",
                url = "",
                receivedAtEpochMs = 1_700_000_000_000L,
                imageUrl = "https://cam.example.com/timeout.jpg",
            )

        presenter.present(
            alert = alert,
            decision = NotificationPolicy.decisionForPost(alert),
            image = null,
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
    fun `two-arg present renders BigTextStyle without loading images`() {
        val presenter = AndroidNotificationPresenter(context = context)

        presenter.present(
            AlertEntity(
                id = 44L,
                title = "Ping",
                body = "All good",
                priority = "low",
                source = "gatus",
                url = "",
                receivedAtEpochMs = 1_700_000_000_000L,
                imageUrl = "https://cam.example.com/should-not-fetch.jpg",
            ),
        )

        val shadowNm = Shadows.shadowOf(notificationManager)
        val posted = shadowNm.getNotification(44)
        assertNotNull(posted)
        assertEquals(
            Notification.BigTextStyle::class.java.name,
            posted!!.extras.getString(NotificationCompat.EXTRA_TEMPLATE),
        )
    }
}
