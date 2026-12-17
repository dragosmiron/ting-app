package work.miron.ting.fcm

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import work.miron.ting.MainActivity
import work.miron.ting.R
import work.miron.ting.data.AlertEntity
import work.miron.ting.data.AlertPriority

interface NotificationPresenter {
    fun ensureChannels()
    fun present(alert: AlertEntity)
    fun presentTestNotification() {}
    fun cancel(alertId: Long)
    fun cancelAll()
}

object NoOpNotificationPresenter : NotificationPresenter {
    override fun ensureChannels() = Unit
    override fun present(alert: AlertEntity) = Unit
    override fun presentTestNotification() = Unit
    override fun cancel(alertId: Long) = Unit
    override fun cancelAll() = Unit
}

class AndroidNotificationPresenter(
    private val context: Context,
    private val redactLockScreenProvider: () -> Boolean = { false },
    private val imageLoader: (String) -> Bitmap? = ::loadAlertBitmap
) : NotificationPresenter {

    private val notificationManager: NotificationManager
        get() = context.getSystemService(NotificationManager::class.java)

    override fun ensureChannels() {
        val manager = notificationManager ?: return
        val channels = listOf(
            NotificationChannel(
                CHANNEL_LOW,
                "Low Priority Alerts",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Quiet homelab alerts"
            },
            NotificationChannel(
                CHANNEL_NORMAL,
                "Normal Priority Alerts",
                NotificationManager.IMPORTANCE_DEFAULT
            ).apply {
                description = "Standard homelab alerts"
            },
            NotificationChannel(
                CHANNEL_HIGH,
                "High Priority Alerts",
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "Urgent homelab alerts"
            }
        )
        manager.createNotificationChannels(channels)
    }

    override fun present(alert: AlertEntity) {
        ensureChannels()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) != PackageManager.PERMISSION_GRANTED
        ) {
            return
        }

        val channelId = channelIdFor(alert.alertPriority)
        val openIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(MainActivity.EXTRA_ALERT_ID, alert.id)
        }
        val pendingIntent = PendingIntent.getActivity(
            context,
            alert.id.toInt(),
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val title = alert.title.ifBlank { "Ting Alert" }
        val picture = alert.imageUrl
            .takeIf { it.isNotBlank() }
            ?.let { url -> runCatching { imageLoader(url) }.getOrNull() }
        val style: NotificationCompat.Style = if (picture != null) {
            NotificationCompat.BigPictureStyle()
                .bigPicture(picture)
                .setBigContentTitle(title)
                .let { bigPicture ->
                    if (alert.body.isNotBlank()) {
                        bigPicture.setSummaryText(alert.body)
                    } else {
                        bigPicture
                    }
                }
        } else {
            NotificationCompat.BigTextStyle().bigText(alert.body)
        }

        val builder = NotificationCompat.Builder(context, channelId)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(title)
            .setContentText(alert.body)
            .setStyle(style)
            .setPriority(compatPriorityFor(alert.alertPriority))
            .setSubText(alert.source.takeIf { it.isNotBlank() })
            .setContentIntent(pendingIntent)
            .setAutoCancel(true)

        if (redactLockScreenProvider()) {
            val publicVersion = NotificationCompat.Builder(context, channelId)
                .setSmallIcon(R.drawable.ic_notification)
                .setContentTitle("Ting")
                .setContentText("New alert received")
                .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
                .build()
            builder
                .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
                .setPublicVersion(publicVersion)
        } else {
            builder.setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
        }

        val notification = builder.build()

        try {
            NotificationManagerCompat.from(context).notify(alert.id.toInt(), notification)
        } catch (_: SecurityException) {
            // Permission revoked concurrently; ignore gracefully.
        }
    }

    override fun presentTestNotification() {
        present(
            AlertEntity(
                id = TEST_NOTIFICATION_ID,
                title = "Ting Test Notification",
                body = "Local test notification. Tap to open Ting.",
                priority = AlertPriority.HIGH.wireValue,
                source = "diagnostics",
                url = "",
                receivedAtEpochMs = System.currentTimeMillis()
            )
        )
    }

    override fun cancel(alertId: Long) {
        NotificationManagerCompat.from(context).cancel(alertId.toInt())
    }

    override fun cancelAll() {
        NotificationManagerCompat.from(context).cancelAll()
    }

    companion object {
        const val CHANNEL_LOW = "ting_alerts_low"
        const val CHANNEL_NORMAL = "ting_alerts_normal"
        const val CHANNEL_HIGH = "ting_alerts_high"
        const val TEST_NOTIFICATION_ID = -100L

        fun channelIdFor(priority: AlertPriority): String = when (priority) {
            AlertPriority.LOW -> CHANNEL_LOW
            AlertPriority.NORMAL -> CHANNEL_NORMAL
            AlertPriority.HIGH -> CHANNEL_HIGH
        }

        private fun compatPriorityFor(priority: AlertPriority): Int = when (priority) {
            AlertPriority.LOW -> NotificationCompat.PRIORITY_LOW
            AlertPriority.NORMAL -> NotificationCompat.PRIORITY_DEFAULT
            AlertPriority.HIGH -> NotificationCompat.PRIORITY_HIGH
        }
    }
}
