package work.miron.ting.fcm

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.net.Uri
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

    /**
     * Render an already-decided notification. [decision] carries the policy outcome (post/suppress
     * and the insistent flag); the adapter does not re-check suppression or priority rules.
     */
    fun present(
        alert: AlertEntity,
        decision: NotificationDecision,
    )

    /**
     * Render an already-decided notification with an optional pre-fetched [image].
     */
    fun present(
        alert: AlertEntity,
        decision: NotificationDecision,
        image: Bitmap?,
    ) = present(alert, decision)

    fun presentTestNotification()

    fun presentHeartbeatWarning(
        serverId: String,
        hoursSinceLast: Long,
    )

    /**
     * Local OS warning for an incompatible FCM `schema_version`; a real implementation lands in the
     * UI/notification ticket, so the default stays a no-op for existing fakes.
     */
    fun presentSchemaMismatch(
        serverId: String,
        mismatch: SchemaMismatch,
        observedVersionKey: String,
    ) = Unit

    fun cancel(alertId: Long)

    fun cancelAll()
}

object NoOpNotificationPresenter : NotificationPresenter {
    override fun ensureChannels() = Unit

    override fun present(
        alert: AlertEntity,
        decision: NotificationDecision,
    ) = Unit

    override fun presentTestNotification() = Unit

    override fun presentHeartbeatWarning(
        serverId: String,
        hoursSinceLast: Long,
    ) = Unit

    override fun cancel(alertId: Long) = Unit

    override fun cancelAll() = Unit
}

@Suppress("TooManyFunctions")
class AndroidNotificationPresenter(
    private val context: Context,
    private val redactLockScreenProvider: () -> Boolean = { false },
    private val notificationPolicyAccessProvider: () -> Boolean = {
        context.getSystemService(NotificationManager::class.java).isNotificationPolicyAccessGranted()
    },
    private val urgentDndBypassProvider: () -> Boolean = { true },
) : NotificationPresenter {
    private val notificationManager: NotificationManager?
        get() = context.getSystemService(NotificationManager::class.java)

    @Volatile
    private var channelsEnsuredForPolicyAccess: Boolean? = null

    override fun ensureChannels() {
        val manager = notificationManager ?: return
        val policyAccessGranted = notificationPolicyAccessProvider()
        val channels =
            buildList {
                add(
                    channel(
                        NotificationChannels.CHANNEL_LOW,
                        "Low priority alerts",
                        NotificationManager.IMPORTANCE_LOW,
                        "Quiet homelab alerts",
                    ),
                )
                add(
                    channel(
                        NotificationChannels.CHANNEL_NORMAL,
                        "Normal priority alerts",
                        NotificationManager.IMPORTANCE_DEFAULT,
                        "Standard homelab alerts",
                    ),
                )
                add(
                    channel(
                        NotificationChannels.CHANNEL_HIGH,
                        "High priority alerts",
                        NotificationManager.IMPORTANCE_HIGH,
                        "High priority homelab alerts",
                    ),
                )
                add(
                    channel(
                        CHANNEL_SYSTEM_HEALTH,
                        "System health",
                        NotificationManager.IMPORTANCE_HIGH,
                        "Warnings when server heartbeats stop arriving",
                    ),
                )
                add(
                    urgentChannel(
                        notificationPolicyAccessGranted = false,
                        channelId = NotificationChannels.CHANNEL_URGENT_NO_DND,
                        name = "Urgent priority alerts (respect DND)",
                    ),
                )
                if (policyAccessGranted) {
                    add(urgentChannel(notificationPolicyAccessGranted = true))
                }
            }
        manager.createNotificationChannels(channels)
        channelsEnsuredForPolicyAccess = policyAccessGranted
    }

    private fun channel(
        id: String,
        name: String,
        importance: Int,
        description: String,
    ): NotificationChannel = NotificationChannel(id, name, importance).apply { this.description = description }

    override fun present(
        alert: AlertEntity,
        decision: NotificationDecision,
    ) = present(alert, decision, image = null)

    override fun present(
        alert: AlertEntity,
        decision: NotificationDecision,
        image: Bitmap?,
    ) = presentInternal(alert, decision, image, openPendingIntent(alert))

    private fun presentInternal(
        alert: AlertEntity,
        decision: NotificationDecision,
        image: Bitmap?,
        pendingIntent: PendingIntent,
    ) {
        val currentPolicyAccess = notificationPolicyAccessProvider()
        if (channelsEnsuredForPolicyAccess != currentPolicyAccess) {
            ensureChannels()
        }
        if (!canPostNotifications()) return

        val baseChannelId = checkNotNull(decision.channelId) { "channelId is required when posting to shade" }
        val channelId =
            if (
                baseChannelId == NotificationChannels.CHANNEL_URGENT &&
                (!currentPolicyAccess || !urgentDndBypassProvider())
            ) {
                NotificationChannels.CHANNEL_URGENT_NO_DND
            } else {
                baseChannelId
            }
        val compatPriority =
            checkNotNull(decision.compatPriority) { "compatPriority is required when posting to shade" }
        val groupKey = groupKeyFor(alert.source)
        val redactLockScreen = redactLockScreenProvider()
        val builder =
            baseNotificationBuilder(
                alert = alert,
                channelId = channelId,
                compatPriority = compatPriority,
                pendingIntent = pendingIntent,
                groupKey = groupKey,
            ).setStyle(contentStyle(alert, alert.title.ifBlank { DEFAULT_ALERT_TITLE }, image))
        addOpenUrlAction(builder, alert)
        applyVisibility(builder, redactLockScreen, channelId)

        val notification =
            builder.build().apply {
                if (decision.insistent) {
                    flags = flags or Notification.FLAG_INSISTENT
                }
            }

        try {
            val compat = NotificationManagerCompat.from(context)
            compat.notify(
                summaryIdFor(groupKey),
                buildSummary(alert, channelId, compatPriority, groupKey, redactLockScreen),
            )
            compat.notify(alert.id.toInt(), notification)
        } catch (_: SecurityException) {
            // Permission revoked concurrently; ignore gracefully.
        }
    }

    private fun canPostNotifications(): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) ==
            PackageManager.PERMISSION_GRANTED

    private fun openPendingIntent(alert: AlertEntity): PendingIntent {
        val intent =
            Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
                putExtra(MainActivity.EXTRA_ALERT_ID, alert.id)
            }
        return PendingIntent.getActivity(
            context,
            requestCodeFor(alert.id, REQUEST_OFFSET_OPEN_CONTENT),
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    private fun settingsPendingIntent(notificationId: Long): PendingIntent {
        val intent =
            Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
                putExtra(MainActivity.EXTRA_OPEN_SETTINGS, true)
            }
        return PendingIntent.getActivity(
            context,
            requestCodeFor(notificationId, REQUEST_OFFSET_OPEN_CONTENT),
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    private fun contentStyle(
        alert: AlertEntity,
        title: String,
        picture: Bitmap?,
    ): NotificationCompat.Style =
        if (picture != null) {
            NotificationCompat
                .BigPictureStyle()
                .bigPicture(picture)
                .setBigContentTitle(title)
                .let { bigPicture ->
                    if (alert.body.isNotBlank()) bigPicture.setSummaryText(alert.body) else bigPicture
                }
        } else {
            NotificationCompat.BigTextStyle().bigText(alert.body)
        }

    private fun baseNotificationBuilder(
        alert: AlertEntity,
        channelId: String,
        compatPriority: Int,
        pendingIntent: PendingIntent,
        groupKey: String,
    ): NotificationCompat.Builder =
        NotificationCompat
            .Builder(context, channelId)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(alert.title.ifBlank { DEFAULT_ALERT_TITLE })
            .setContentText(alert.body)
            .setPriority(compatPriority)
            .setSubText(alert.source.takeIf { it.isNotBlank() })
            .setContentIntent(pendingIntent)
            .setGroup(groupKey)
            .setGroupAlertBehavior(NotificationCompat.GROUP_ALERT_CHILDREN)
            .setAutoCancel(true)
            .apply {
                if (alert.id > 0L) {
                    addAction(
                        0,
                        "Mark read",
                        actionBroadcastPendingIntent(
                            alertId = alert.id,
                            action = NotificationActionReceiver.ACTION_MARK_READ,
                            requestCodeOffset = REQUEST_OFFSET_MARK_READ,
                        ),
                    )
                    addAction(
                        0,
                        "Snooze 1h",
                        actionBroadcastPendingIntent(
                            alertId = alert.id,
                            action = NotificationActionReceiver.ACTION_SNOOZE,
                            requestCodeOffset = REQUEST_OFFSET_SNOOZE,
                        ),
                    )
                }
            }

    private fun addOpenUrlAction(
        builder: NotificationCompat.Builder,
        alert: AlertEntity,
    ) {
        if (!isSafeHttpUrl(alert.url)) return
        val openUrlIntent = Intent(Intent.ACTION_VIEW, Uri.parse(alert.url.trim()))
        val openUrlPendingIntent =
            PendingIntent.getActivity(
                context,
                requestCodeFor(alert.id, REQUEST_OFFSET_OPEN_URL),
                openUrlIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
        builder.addAction(0, "Open URL", openUrlPendingIntent)
    }

    private fun applyVisibility(
        builder: NotificationCompat.Builder,
        redactLockScreen: Boolean,
        channelId: String,
    ) {
        if (redactLockScreen) {
            builder
                .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
                .setPublicVersion(publicVersion(channelId))
        } else {
            builder.setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
        }
    }

    private fun publicVersion(channelId: String): Notification =
        NotificationCompat
            .Builder(context, channelId)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle("ting")
            .setContentText("New alert received")
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .build()

    private fun buildSummary(
        alert: AlertEntity,
        channelId: String,
        compatPriority: Int,
        groupKey: String,
        redactLockScreen: Boolean,
    ): Notification {
        val groupName = groupNameFor(alert.source)
        val title = alert.title.ifBlank { DEFAULT_ALERT_TITLE }
        val summaryBuilder =
            NotificationCompat
                .Builder(context, channelId)
                .setSmallIcon(R.drawable.ic_notification)
                .setContentTitle(groupName)
                .setContentText(title)
                .setStyle(NotificationCompat.InboxStyle().setSummaryText(groupName))
                .setGroup(groupKey)
                .setGroupSummary(true)
                .setGroupAlertBehavior(NotificationCompat.GROUP_ALERT_CHILDREN)
                .setPriority(compatPriority)
                .setAutoCancel(true)
        applyVisibility(summaryBuilder, redactLockScreen, channelId)
        return summaryBuilder.build()
    }

    override fun presentTestNotification() {
        val alert =
            AlertEntity(
                id = TEST_NOTIFICATION_ID,
                title = "ting test notification",
                body = "Local test notification. Tap to open ting.",
                priority = AlertPriority.HIGH.wireValue,
                source = "diagnostics",
                url = "",
                receivedAtEpochMs = System.currentTimeMillis(),
            )
        present(
            alert = alert,
            decision =
                NotificationDecision(
                    postsToShade = true,
                    channelId = NotificationChannels.CHANNEL_HIGH,
                    compatPriority = NotificationCompat.PRIORITY_HIGH,
                ),
        )
    }

    override fun presentHeartbeatWarning(
        serverId: String,
        hoursSinceLast: Long,
    ) {
        val alert =
            AlertEntity(
                id = heartbeatWarningIdFor(serverId),
                title = "No heartbeat received",
                body = "No heartbeat received from $serverId in ${hoursSinceLast}h. Check server or FCM.",
                priority = AlertPriority.HIGH.wireValue,
                source = "system/heartbeat",
                url = "",
                receivedAtEpochMs = System.currentTimeMillis(),
            )
        present(
            alert = alert,
            decision =
                NotificationDecision(
                    postsToShade = true,
                    channelId = CHANNEL_SYSTEM_HEALTH,
                    compatPriority = NotificationCompat.PRIORITY_HIGH,
                    insistent = false,
                ),
        )
    }

    override fun presentSchemaMismatch(
        serverId: String,
        mismatch: SchemaMismatch,
        observedVersionKey: String,
    ) {
        val alert =
            AlertEntity(
                id = schemaMismatchIdFor(serverId),
                title = schemaMismatchTitle(serverId, mismatch),
                body = schemaMismatchBody(serverId, mismatch, observedVersionKey),
                priority = AlertPriority.HIGH.wireValue,
                source = "system/schema",
                url = "",
                receivedAtEpochMs = System.currentTimeMillis(),
            )
        presentInternal(
            alert = alert,
            decision =
                NotificationDecision(
                    postsToShade = true,
                    channelId = CHANNEL_SYSTEM_HEALTH,
                    compatPriority = NotificationCompat.PRIORITY_HIGH,
                    insistent = false,
                ),
            image = null,
            pendingIntent = settingsPendingIntent(alert.id),
        )
    }

    override fun cancel(alertId: Long) {
        val compat = NotificationManagerCompat.from(context)
        val activeNotifications = notificationManager?.activeNotifications
        val cancelledGroup =
            activeNotifications
                ?.firstOrNull { it.id == alertId.toInt() }
                ?.notification
                ?.group
        compat.cancel(alertId.toInt())
        if (cancelledGroup != null) {
            val hasRemainingChildren =
                activeNotifications.any { sbn ->
                    sbn.id != alertId.toInt() &&
                        sbn.notification.group == cancelledGroup &&
                        (sbn.notification.flags and Notification.FLAG_GROUP_SUMMARY) == 0
                }
            if (!hasRemainingChildren) {
                compat.cancel(summaryIdFor(cancelledGroup))
            }
        }
    }

    override fun cancelAll() {
        NotificationManagerCompat.from(context).cancelAll()
    }

    private fun actionBroadcastPendingIntent(
        alertId: Long,
        action: String,
        requestCodeOffset: Int,
    ): PendingIntent {
        val intent =
            Intent(context, NotificationActionReceiver::class.java).apply {
                this.action = action
                putExtra(NotificationActionReceiver.EXTRA_ALERT_ID, alertId)
            }
        return PendingIntent.getBroadcast(
            context,
            requestCodeFor(alertId, requestCodeOffset),
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    companion object {
        const val CHANNEL_SYSTEM_HEALTH = "ting_system_health"
        private val URGENT_VIBRATION_PATTERN = longArrayOf(0, 500, 250, 500)
        const val TEST_NOTIFICATION_ID = -100L
        private const val HEARTBEAT_WARNING_ID_BASE = -20_000_000L
        private const val SCHEMA_MISMATCH_ID_BASE = -50_000_000L
        private const val HEARTBEAT_HASH_MASK = 0x00FFFFFF
        const val DEFAULT_GROUP_NAME = "Alerts"
        private const val DEFAULT_ALERT_TITLE = "ting alert"
        private const val GROUP_KEY_PREFIX = "ting_source_"
        private const val SUMMARY_ID_BASE = -1_000_000
        private const val REQUEST_OFFSET_OPEN_CONTENT = 0
        private const val REQUEST_OFFSET_MARK_READ = 1
        private const val REQUEST_OFFSET_SNOOZE = 2
        private const val REQUEST_OFFSET_OPEN_URL = 3

        private const val SUMMARY_HASH_MASK = 0x00FFFFFF
        private const val REQUEST_CODE_STRIDE = 4

        fun heartbeatWarningIdFor(serverId: String): Long {
            val hash = serverId.hashCode() and HEARTBEAT_HASH_MASK
            return HEARTBEAT_WARNING_ID_BASE - hash
        }

        fun schemaMismatchIdFor(serverId: String): Long {
            val hash = serverId.hashCode() and HEARTBEAT_HASH_MASK
            return SCHEMA_MISMATCH_ID_BASE - hash
        }

        private fun schemaMismatchTitle(
            serverId: String,
            mismatch: SchemaMismatch,
        ): String = "${mismatch.updateInstruction()} for $serverId"

        private fun schemaMismatchBody(
            serverId: String,
            mismatch: SchemaMismatch,
            observedVersionKey: String,
        ): String =
            when (mismatch) {
                SchemaMismatch.UPDATE_APP ->
                    "$serverId is running schema_version $observedVersionKey, newer than this app " +
                        "supports. ${mismatch.updateInstruction()}."
                SchemaMismatch.UPDATE_SERVER ->
                    "$serverId sent an unsupported schema_version ($observedVersionKey). " +
                        "${mismatch.updateInstruction()}."
            }

        fun isSafeHttpUrl(raw: String): Boolean {
            val trimmed = raw.trim()
            val uri = if (trimmed.isEmpty()) null else runCatching { Uri.parse(trimmed) }.getOrNull()
            val scheme = uri?.scheme?.lowercase()
            return uri != null &&
                (scheme == "http" || scheme == "https") &&
                !uri.host.isNullOrBlank()
        }

        fun groupNameFor(source: String): String = source.trim().ifBlank { DEFAULT_GROUP_NAME }

        fun groupKeyFor(source: String): String = "$GROUP_KEY_PREFIX${groupNameFor(source)}"

        fun summaryIdFor(groupKey: String): Int = SUMMARY_ID_BASE - (groupKey.hashCode() and SUMMARY_HASH_MASK)

        internal fun urgentChannel(
            notificationPolicyAccessGranted: Boolean,
            channelId: String = NotificationChannels.CHANNEL_URGENT,
            name: String = "Urgent priority alerts",
        ): NotificationChannel =
            NotificationChannel(
                channelId,
                name,
                NotificationManager.IMPORTANCE_HIGH,
            ).apply {
                description = "Time-sensitive urgent alerts"
                enableVibration(true)
                vibrationPattern = URGENT_VIBRATION_PATTERN
                if (notificationPolicyAccessGranted) {
                    setBypassDnd(true)
                }
            }

        private fun requestCodeFor(
            alertId: Long,
            offset: Int,
        ): Int = (alertId.toInt() * REQUEST_CODE_STRIDE) + offset
    }
}
