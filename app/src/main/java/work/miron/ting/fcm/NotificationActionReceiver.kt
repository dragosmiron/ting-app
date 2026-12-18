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
        val alertId = intent.getLongExtra(EXTRA_ALERT_ID, -1L)
        if (alertId <= 0L) return

        val action = intent.action ?: return
        if (action != ACTION_MARK_READ && action != ACTION_SNOOZE) return

        val app = context.applicationContext as? TingApplication ?: return
        val pendingResult = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                handleAction(app.snoozeCoordinator, action, alertId)
            } finally {
                pendingResult.finish()
            }
        }
    }

    companion object {
        const val ACTION_MARK_READ = "work.miron.ting.ACTION_MARK_READ"
        const val ACTION_SNOOZE = "work.miron.ting.ACTION_SNOOZE"
        const val EXTRA_ALERT_ID = "extra_alert_id"
        val DEFAULT_SNOOZE_PRESET = SnoozePreset.HOURS_1

        internal suspend fun handleAction(
            snoozeCoordinator: SnoozeCoordinator,
            action: String,
            alertId: Long,
        ) {
            when (action) {
                ACTION_MARK_READ -> snoozeCoordinator.onAlertMarkedRead(alertId)
                ACTION_SNOOZE -> snoozeCoordinator.snooze(alertId, DEFAULT_SNOOZE_PRESET)
            }
        }
    }
}
