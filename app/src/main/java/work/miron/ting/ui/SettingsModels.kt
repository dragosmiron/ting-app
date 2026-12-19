package work.miron.ting.ui

import work.miron.ting.config.QuietHoursConfig
import work.miron.ting.config.RetentionPreferences
import work.miron.ting.config.SettingsBackup
import work.miron.ting.config.TopicSubscriptionState
import work.miron.ting.data.AlertEntity
import work.miron.ting.data.MutedSourceEntity

data class SettingsPrivacyState(
    val redactLockScreen: Boolean = false,
    val onToggleRedactLockScreen: (Boolean) -> Unit = {},
    val insistentHighPriority: Boolean = false,
    val onToggleInsistentHighPriority: (Boolean) -> Unit = {},
)

data class SettingsHealthState(
    val hasNotificationPermission: Boolean = true,
    val onRequestNotificationPermission: () -> Unit = {},
    val hasExactAlarmPermission: Boolean = true,
    val onRequestExactAlarmPermission: () -> Unit = {},
    val subscriptionState: TopicSubscriptionState = TopicSubscriptionState.SUBSCRIBED,
    val topicSubscriptionStates: Map<String, TopicSubscriptionState> = emptyMap(),
    val onRetryTopicSubscription: () -> Unit = {},
    val onSendTestNotification: () -> Unit = {},
)

data class SettingsRetentionState(
    val preferences: RetentionPreferences = RetentionPreferences(),
    val onSave: (RetentionPreferences) -> Unit = {},
    val statusMessage: String? = null,
)

data class SettingsQuietHoursState(
    val config: QuietHoursConfig = QuietHoursConfig(),
    val onUpdate: (QuietHoursConfig) -> Unit = {},
    val mutedSources: List<MutedSourceEntity> = emptyList(),
    val onUnmuteSource: (String) -> Unit = {},
)

data class SettingsBackupState(
    val onLoadAllAlerts: suspend () -> List<AlertEntity> = { emptyList() },
    val onRestoreBackup: (SettingsBackup) -> Unit = {},
)
