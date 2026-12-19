package work.miron.ting.fcm

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import work.miron.ting.TingApplication

class NotificationActionReceiver : BroadcastReceiver() {
    override fun onReceive(
        context: Context,
        intent: Intent,
    ) {
        val target = resolveTarget(context, intent) ?: return
        val pendingResult = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                handleAction(
                    alertTransitions = target.app.alertTransitions,
                    snoozeCoordinator = target.app.snoozeCoordinator,
                    action = target.action,
                    alertId = target.alertId,
                )
            } finally {
                pendingResult.finish()
            }
        }
    }

    private fun resolveTarget(
        context: Context,
        intent: Intent,
    ): ActionTarget? {
        val alertId = intent.getLongExtra(EXTRA_ALERT_ID, -1L)
        val action = intent.action
        if (alertId <= 0L || (action != ACTION_MARK_READ && action != ACTION_SNOOZE)) return null
        val app = context.applicationContext as? TingApplication
        return app?.let { ActionTarget(it, action, alertId) }
    }

    private data class ActionTarget(
        val app: TingApplication,
        val action: String,
        val alertId: Long,
    )

    companion object {
        const val ACTION_MARK_READ = "work.miron.ting.ACTION_MARK_READ"
        const val ACTION_SNOOZE = "work.miron.ting.ACTION_SNOOZE"
        const val EXTRA_ALERT_ID = "extra_alert_id"
        val DEFAULT_SNOOZE_PRESET = SnoozePreset.HOURS_1

        internal suspend fun handleAction(
            alertTransitions: AlertTransitionsCoordinator,
            snoozeCoordinator: SnoozeCoordinator,
            action: String,
            alertId: Long,
        ) {
            when (action) {
                ACTION_MARK_READ -> alertTransitions.markRead(alertId)
                ACTION_SNOOZE -> snoozeCoordinator.snooze(alertId, DEFAULT_SNOOZE_PRESET)
            }
        }
    }
}
